package com.kernixdev.conest.server.store

import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.ApiJson
import kotlinx.serialization.Serializable
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.OffsetDateTime
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** 一份已登记的文件（`files.json`）。二进制本体在 `<dataDir>/files/<id>.bin`。 */
@Serializable
data class StoredFile(
    val id: String,
    val ownerEmail: String,
    val name: String = "",
    val mime: String = "application/octet-stream",
    /** 上传时声明的字节数（真正落盘时以实际字节为准再校验一次）。 */
    val sizeBytes: Long = 0L,
    /** `avatar` / `pay_qr` / `expense_attachment`。 */
    val purpose: String = "",
    val createdAt: String = "",
    /** 票已开出但还没 PUT 上来（此时拿不到字节）。 */
    val uploaded: Boolean = false,
)

@Serializable
data class FileDb(
    val files: List<StoredFile> = emptyList(),
)

/**
 * 文件仓库：票据 → PUT 原始字节 → 用签名 URL 读回。
 *
 * 为什么不走 multipart：JDK HttpServer 不自带解析器，手写 multipart 既容易出错又没必要；
 * 客户端只要 `POST 票据` 再 `PUT` 一段 `application/octet-stream` 就行（Retrofit 里是一个 `@Body RequestBody`）。
 *
 * **读回用签名 URL**（`?sig=<HMAC>`）：`<img src>` 与 Coil 都没法带 `Authorization` 头，
 * 而签名只发给已登录用户、且绑定了文件 id，等于「谁拿到链接谁能看」，对头像/收款码/凭据够用。
 */
class FileStore(
    dataDir: File,
    private val secret: ByteArray,
) {

    private val dir = File(dataDir, FILES_DIR)

    private val indexFile = File(dataDir, "files.json")

    private var db: FileDb = load()

    // ------------------------------------------------------------------ 票据 / 上传

    /** 开票：登记一条待上传记录，返回它的 id。 */
    @Synchronized
    fun issueTicket(ownerEmail: String, name: String, mime: String, sizeBytes: Long, purpose: String): StoredFile {
        val owner = ownerEmail.trim().lowercase()
        val cleanName = name.trim().take(NAME_MAX).ifBlank { "文件" }
        val cleanMime = normalizeMime(mime, cleanName)
        if (sizeBytes <= 0L) throw ApiException(ApiCodes.UPLOAD_TICKET_INVALID, "读取不到文件大小，请重新选择")
        if (sizeBytes > MAX_BYTES) {
            throw ApiException(ApiCodes.UPLOAD_TICKET_INVALID, "文件不能超过 5 MB（当前 ${formatMb(sizeBytes)}）")
        }
        val record = StoredFile(
            id = "file_" + randomHex(8),
            ownerEmail = owner,
            name = cleanName,
            mime = cleanMime,
            sizeBytes = sizeBytes,
            purpose = purpose.trim().lowercase().take(32),
            createdAt = OffsetDateTime.now().toString(),
            uploaded = false,
        )
        db = db.copy(files = db.files + record)
        persist()
        return record
    }

    /** `PUT` 上来的原始字节：校验归属、大小、幂等（重复 PUT 覆盖同一 id）。 */
    @Synchronized
    fun putBytes(id: String, ownerEmail: String, bytes: ByteArray): StoredFile {
        val record = find(id) ?: throw ApiException(ApiCodes.NOT_FOUND, "文件不存在或票据已过期", status = 404)
        if (!record.ownerEmail.equals(ownerEmail.trim(), ignoreCase = true)) {
            throw ApiException(ApiCodes.FORBIDDEN, "这个上传票据不属于你", status = 403)
        }
        if (bytes.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "文件内容为空")
        if (bytes.size > MAX_BYTES) {
            throw ApiException(ApiCodes.BAD_PARAM, "文件不能超过 5 MB（当前 ${formatMb(bytes.size.toLong())}）")
        }
        dir.mkdirs()
        StoreFiles.writeBytesAtomically(File(dir, "$id.bin"), bytes)
        val updated = record.copy(sizeBytes = bytes.size.toLong(), uploaded = true)
        db = db.copy(files = db.files.map { if (it.id == id) updated else it })
        persist()
        return updated
    }

    // ------------------------------------------------------------------ 读取

    @Synchronized
    fun find(id: String): StoredFile? = db.files.firstOrNull { it.id == id }

    /** 文件字节（未上传返回 null）。 */
    fun bytesOf(id: String): ByteArray? {
        val record = find(id) ?: return null
        if (!record.uploaded) return null
        val file = File(dir, "$id.bin")
        if (!file.isFile) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    /** 删掉元数据与本体（账单解除附件 / 换头像时用）。 */
    @Synchronized
    fun delete(id: String) {
        if (db.files.none { it.id == id }) return
        db = db.copy(files = db.files.filterNot { it.id == id })
        persist()
        runCatching { File(dir, "$id.bin").delete() }
    }

    /** 统计（后台「系统状态」用）。 */
    @Synchronized
    fun count(): Int = db.files.size

    @Synchronized
    fun totalBytes(): Long = db.files.sumOf { it.sizeBytes }

    // ------------------------------------------------------------------ 签名 URL

    /**
     * 可直接塞进 `<img src>` / Coil 的**相对路径**：`/api/v1/files/<id>?sig=<hmac>`。
     *
     * 客户端存的是相对路径（数据库里也一样），显示时再拼自己的 `apiBaseUrl`，
     * 这样换域名/换端口都不用改历史数据。
     */
    fun publicPath(id: String): String {
        val sig = sign(id)
        val name = find(id)?.name?.take(40)?.let { URLEncoder.encode(it, "UTF-8") } ?: ""
        val suffix = if (name.isBlank()) "" else "&name=$name"
        return "/api/v1/files/$id?sig=$sig$suffix"
    }

    /** 校验查询串里的签名（常量时间比较）。 */
    fun verifySignature(id: String, sig: String?): Boolean {
        if (sig.isNullOrBlank()) return false
        val expected = sign(id)
        return MessageDigest.isEqual(expected.toByteArray(), sig.toByteArray())
    }

    fun verifyEncodedSignature(id: String, sig: String?): Boolean =
        verifySignature(id, sig?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) })

    private fun sign(id: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        val raw = mac.doFinal(id.toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw).take(32)
    }

    // ------------------------------------------------------------------ 内部

    private fun load(): FileDb {
        val text = StoreFiles.read(indexFile) ?: return FileDb()
        return runCatching { ApiJson.json.decodeFromString(FileDb.serializer(), text) }.getOrNull()
            ?: FileDb()
    }

    /** P18.1：清空全部上传文件（元数据 + `data/files/` 里的字节）。 */
    @Synchronized
    fun reset() {
        db = FileDb()
        persist()
        runCatching {
            dir.listFiles()?.forEach { it.deleteRecursively() }
        }
    }

    private fun persist() {
        StoreFiles.writeAtomically(indexFile, ApiJson.json.encodeToString(FileDb.serializer(), db))
    }

    private fun normalizeMime(mime: String, name: String): String {
        val clean = mime.trim().lowercase()
        if (clean.startsWith("image/") || clean == "application/pdf" || clean.startsWith("text/")) return clean
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "heic" -> "image/heic"
            "gif" -> "image/gif"
            "pdf" -> "application/pdf"
            else -> "application/octet-stream"
        }
    }

    private fun randomHex(bytes: Int): String {
        val buffer = ByteArray(bytes)
        java.security.SecureRandom().nextBytes(buffer)
        return buffer.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private fun formatMb(bytes: Long): String = "%.1f MB".format(bytes / 1024.0 / 1024.0)

    companion object {
        /** 单个文件硬上限：5 MB（用户明确要求）。 */
        const val MAX_BYTES: Long = 5L * 1024L * 1024L

        /** 文件名保留长度（只用于展示）。 */
        const val NAME_MAX = 80

        private const val FILES_DIR = "files"

        /** 图片 MIME（决定客户端要不要画缩略图）。 */
        fun isImage(mime: String): Boolean = mime.startsWith("image/")
    }
}
