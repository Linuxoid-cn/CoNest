package com.kernixdev.conest.server.store

import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.ApiJson
import kotlinx.serialization.Serializable
import java.io.File
import java.time.OffsetDateTime
import java.util.Base64

/** 后台自己上传的一张「默认头像」（`avatars.json` 的一项）。 */
@Serializable
data class StoredAvatarItem(
    val id: String,
    val name: String = "",
    val file: String = "",
    val mime: String = "image/png",
    val sizeBytes: Long = 0L,
    val enabled: Boolean = true,
    val order: Int = 0,
    val createdAt: String = "",
)

@Serializable
data class AvatarLibraryDb(
    /** 每次「下发」+1：客户端可据此判断要不要重新拉列表（现在客户端每次打开都拉，所以只是展示用）。 */
    val version: Int = 1,
    val items: List<StoredAvatarItem> = emptyList(),
)

/**
 * 后台「默认头像」库（P16）：管理员在控制台上传图片 → 点「下发」→ 客户端
 * `GET /avatars/presets` 里就能看到（和内置 8 张排在一起）。
 *
 * - 图片本体：`<dataDir>/avatars/av_<id>.<ext>`；
 * - 元数据：`<dataDir>/avatars.json`（名称 / 启用 / 排序 / 版本）；
 * - 单张上限 2 MB（头像不需要更大；base64 走 JSON，比 5 MB 附件更适合后台表单）。
 */
class AvatarLibraryStore(dataDir: File) {

    private val dir = File(dataDir, AVATAR_DIR)

    private val indexFile = File(dataDir, "avatars.json")

    private var db: AvatarLibraryDb = load()

    fun version(): Int = db.version

    @Synchronized
    fun all(): List<StoredAvatarItem> = db.items.sortedWith(compareBy({ it.order }, { it.createdAt }))

    /** 客户端可见的：启用中的，按 order。 */
    @Synchronized
    fun enabled(): List<StoredAvatarItem> = all().filter { it.enabled }

    @Synchronized
    fun byId(id: String): StoredAvatarItem? = db.items.firstOrNull { it.id == id }

    /** 上传一张（名字可空，自动按序号命名）。 */
    @Synchronized
    fun add(name: String, bytes: ByteArray, mime: String): StoredAvatarItem {
        if (bytes.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "图片是空的")
        if (bytes.size > MAX_BYTES) {
            throw ApiException(ApiCodes.FILE_TOO_LARGE, "头像不能超过 2 MB", status = 413)
        }
        dir.mkdirs()
        val id = "av_" + randomHex(6)
        val ext = when {
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            mime.contains("webp") -> "webp"
            mime.contains("gif") -> "gif"
            else -> "png"
        }
        val file = File(dir, "$id.$ext")
        StoreFiles.writeBytesAtomically(file, bytes)
        val item = StoredAvatarItem(
            id = id,
            name = name.trim().take(40).ifBlank { "自定义头像" },
            file = file.name,
            mime = mime.ifBlank { "image/png" },
            sizeBytes = bytes.size.toLong(),
            enabled = true,
            order = (db.items.maxOfOrNull { it.order } ?: 0) + 1,
            createdAt = OffsetDateTime.now().toString(),
        )
        db = db.copy(items = db.items + item)
        persist()
        return item
    }

    @Synchronized
    fun update(id: String, name: String? = null, enabled: Boolean? = null, order: Int? = null): StoredAvatarItem? {
        val current = byId(id) ?: return null
        val updated = current.copy(
            name = name?.trim()?.takeIf { it.isNotEmpty() } ?: current.name,
            enabled = enabled ?: current.enabled,
            order = order ?: current.order,
        )
        db = db.copy(items = db.items.map { if (it.id == id) updated else it })
        persist()
        return updated
    }

    @Synchronized
    fun delete(id: String): Boolean {
        val item = byId(id) ?: return false
        db = db.copy(items = db.items.filterNot { it.id == id })
        persist()
        runCatching { File(dir, item.file).delete() }
        return true
    }

    /** 「下发」：版本 +1（客户端下次拉列表就能看到最新的一套）。 */
    @Synchronized
    fun publish(): Int {
        db = db.copy(version = db.version + 1)
        persist()
        return db.version
    }

    /** 图片字节（公开读，给客户端 Coil 用）。 */
    fun bytesOf(id: String): ByteArray? {
        val item = byId(id) ?: return null
        val file = File(dir, item.file)
        if (!file.isFile) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    /** 后台表单里的相对路径。 */
    fun publicPath(item: StoredAvatarItem): String = "/api/v1/avatars/library/${item.id}.png"

    /** base64（可带 `data:image/png;base64,` 前缀）。 */
    fun decodeBase64(raw: String): ByteArray {
        val payload = raw.substringAfter("base64,", raw).trim()
        return runCatching { Base64.getDecoder().decode(payload) }.getOrNull()
            ?: throw ApiException(ApiCodes.BAD_PARAM, "图片数据不是合法的 base64")
    }

    // ------------------------------------------------------------------ 内部

    /** P18.1：清空后台上传的默认头像（内置 8 张不受影响；后台「清空所有数据」用）。 */
    @Synchronized
    fun reset() {
        db = AvatarLibraryDb()
        persist()
        runCatching { dir.listFiles()?.forEach { it.deleteRecursively() } }
    }

    private fun load(): AvatarLibraryDb {
        val text = StoreFiles.read(indexFile) ?: return AvatarLibraryDb()
        return runCatching { ApiJson.json.decodeFromString(AvatarLibraryDb.serializer(), text) }
            .getOrNull() ?: AvatarLibraryDb()
    }

    private fun persist() {
        StoreFiles.writeAtomically(indexFile, ApiJson.json.encodeToString(AvatarLibraryDb.serializer(), db))
    }

    private fun randomHex(bytes: Int): String {
        val buffer = ByteArray(bytes)
        java.security.SecureRandom().nextBytes(buffer)
        return buffer.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private companion object {
        const val AVATAR_DIR = "avatars"

        /** 单张上限 2 MB（客户端头像是缩略图大小，再大没意义）。 */
        const val MAX_BYTES = 2L * 1024L * 1024L
    }
}
