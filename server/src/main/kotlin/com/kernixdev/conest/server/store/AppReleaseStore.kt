package com.kernixdev.conest.server.store

import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.ApiJson
import kotlinx.serialization.Serializable
import java.io.File
import java.security.MessageDigest
import java.time.OffsetDateTime

/** 一个客户端版本（`app_releases.json` 的一项）。 */
@Serializable
data class StoredAppRelease(
    val id: String,
    val versionName: String,
    val versionCode: Int,
    /** `stable` / `beta`：客户端在设置页里选通道。 */
    val channel: String = "stable",
    val notesZh: String = "",
    val notesEn: String = "",
    /** 外部下载地址（GitHub Release / CDN）。留空 = 用本服务端上传的 APK。 */
    val downloadUrl: String = "",
    /** 上传到服务端的 APK 文件名（`data/apks/<id>.apk`）。 */
    val apkFile: String = "",
    val apkBytes: Long = 0L,
    val sha256: String = "",
    /** 勾了就是强制更新（客户端不给「稍后」）。 */
    val forceUpdate: Boolean = false,
    /** 未发布的版本只有后台能看到，客户端拉不到。 */
    val published: Boolean = true,
    val createdAt: String = "",
    val publishedAt: String = "",
) {
    /** 有没有可用的安装包（外部链接或本机 APK，二者其一）。 */
    val hasPackage: Boolean get() = downloadUrl.isNotBlank() || apkFile.isNotBlank()
}

/** 客户端更新模块的持久化结构（`data/app_releases.json`）。 */
@Serializable
data class AppReleaseDb(
    /** 总开关：关掉后客户端 `GET /app/update` 返回 `enabled=false`，不再提示更新。 */
    val enabled: Boolean = true,
    /**
     * 下载入口前缀：留空 = 用本服务端（`/api/v1/app/download/<id>.apk`）。
     * 填了就把 `/api/v1/app/...` 的相对地址换成它（例如套了 CDN 的域名）。
     */
    val endpointUrl: String = "",
    /** 低于这个 versionCode 的客户端一律强制更新（0 = 不按版本限制）。 */
    val minSupportedVersionCode: Int = 0,
    /** 最近一次「GitHub 构建」触发记录（给后台页面显示）。 */
    val lastBuildAt: String = "",
    val lastBuildRef: String = "",
    val items: List<StoredAppRelease> = emptyList(),
)

/**
 * 客户端更新管理（P18）。
 *
 * - 元数据落 `data/app_releases.json`；APK 本体落 `data/apks/<id>.apk`；
 * - 一个通道里「最新」= 已发布 + versionCode 最大的那一条；
 * - 上传 APK 走原始字节（`PUT`），单文件上限 200 MB —— 比 JSON base64 稳，也不吃内存放大。
 */
class AppReleaseStore(dataDir: File) {

    private val dir = File(dataDir, APK_DIR)

    private val indexFile = File(dataDir, "app_releases.json")

    private var db: AppReleaseDb = load()

    @Synchronized
    fun settings(): AppReleaseDb = db.copy(items = emptyList())

    @Synchronized
    fun all(): List<StoredAppRelease> = db.items.sortedByDescending { it.versionCode }

    @Synchronized
    fun byId(id: String): StoredAppRelease? = db.items.firstOrNull { it.id == id }

    /** 某通道里已发布的最新版本（客户端检查更新用）。 */
    @Synchronized
    fun latestFor(channel: String): StoredAppRelease? = db.items
        .filter { it.published && it.channel == normalizeChannel(channel) && it.hasPackage }
        .maxByOrNull { it.versionCode }

    /** 最近一次成功上传/创建的版本（后台「当前发布」卡片用）。 */
    @Synchronized
    fun latestOverall(): StoredAppRelease? = all().firstOrNull { it.published && it.hasPackage }

    @Synchronized
    fun add(
        versionName: String,
        versionCode: Int,
        channel: String,
        notesZh: String,
        notesEn: String,
        downloadUrl: String,
        forceUpdate: Boolean,
        published: Boolean,
    ): StoredAppRelease {
        val name = versionName.trim()
        if (name.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "版本名不能为空（例如 1.1.0）")
        if (versionCode <= 0) throw ApiException(ApiCodes.BAD_PARAM, "versionCode 必须是正整数")
        if (db.items.any { it.versionCode == versionCode }) {
            throw ApiException(ApiCodes.BAD_PARAM, "versionCode $versionCode 已经存在，换一个（同一个版本号不能有两条）")
        }
        val release = StoredAppRelease(
            id = "rel_" + randomHex(4),
            versionName = name.take(32),
            versionCode = versionCode,
            channel = normalizeChannel(channel),
            notesZh = notesZh.trim(),
            notesEn = notesEn.trim(),
            downloadUrl = downloadUrl.trim(),
            forceUpdate = forceUpdate,
            published = published,
            createdAt = OffsetDateTime.now().toString(),
            publishedAt = if (published) OffsetDateTime.now().toString() else "",
        )
        db = db.copy(items = db.items + release)
        persist()
        return release
    }

    @Synchronized
    fun update(
        id: String,
        versionName: String? = null,
        versionCode: Int? = null,
        channel: String? = null,
        notesZh: String? = null,
        notesEn: String? = null,
        downloadUrl: String? = null,
        forceUpdate: Boolean? = null,
        published: Boolean? = null,
    ): StoredAppRelease? {
        val current = byId(id) ?: return null
        val nextCode = versionCode ?: current.versionCode
        if (nextCode != current.versionCode && db.items.any { it.versionCode == nextCode }) {
            throw ApiException(ApiCodes.BAD_PARAM, "versionCode $nextCode 已经存在")
        }
        val nextPublished = published ?: current.published
        val updated = current.copy(
            versionName = versionName?.trim()?.takeIf { it.isNotEmpty() }?.take(32) ?: current.versionName,
            versionCode = nextCode,
            channel = channel?.let(::normalizeChannel) ?: current.channel,
            notesZh = notesZh?.let { it.trim() } ?: current.notesZh,
            notesEn = notesEn?.let { it.trim() } ?: current.notesEn,
            downloadUrl = downloadUrl?.let { it.trim() } ?: current.downloadUrl,
            forceUpdate = forceUpdate ?: current.forceUpdate,
            published = nextPublished,
            // 第一次发布时补上发布时间
            publishedAt = if (nextPublished && current.publishedAt.isBlank()) {
                OffsetDateTime.now().toString()
            } else {
                current.publishedAt
            },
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
        runCatching { File(dir, item.apkFile.ifBlank { "$id.apk" }).delete() }
        return true
    }

    /** 写 APK 本体并记录大小 / sha256。 */
    @Synchronized
    fun putApk(id: String, bytes: ByteArray): StoredAppRelease {
        if (bytes.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "APK 是空的")
        if (bytes.size > MAX_APK_BYTES) {
            throw ApiException(ApiCodes.FILE_TOO_LARGE, "APK 不能超过 200 MB", status = 413)
        }
        val current = byId(id) ?: throw ApiException(ApiCodes.NOT_FOUND, "版本不存在", status = 404)
        dir.mkdirs()
        val fileName = "$id.apk"
        StoreFiles.writeBytesAtomically(File(dir, fileName), bytes)
        val updated = current.copy(
            apkFile = fileName,
            apkBytes = bytes.size.toLong(),
            sha256 = sha256Of(bytes),
        )
        db = db.copy(items = db.items.map { if (it.id == id) updated else it })
        persist()
        return updated
    }

    /** 读 APK 本体（公开下载用）。 */
    fun apkBytes(id: String): ByteArray? {
        val item = byId(id) ?: return null
        if (item.apkFile.isBlank()) return null
        val file = File(dir, item.apkFile)
        if (!file.isFile) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    @Synchronized
    fun saveSettings(enabled: Boolean?, endpointUrl: String?, minSupportedVersionCode: Int?): AppReleaseDb {
        db = db.copy(
            enabled = enabled ?: db.enabled,
            endpointUrl = endpointUrl?.trim() ?: db.endpointUrl,
            minSupportedVersionCode = (minSupportedVersionCode ?: db.minSupportedVersionCode).coerceAtLeast(0),
        )
        persist()
        return settings()
    }

    @Synchronized
    fun recordBuild(ref: String) {
        db = db.copy(lastBuildAt = OffsetDateTime.now().toString(), lastBuildRef = ref)
        persist()
    }

    /** P18.1：清空客户端更新版本与 APK（后台「清空所有数据」里勾选才做，避免误删更新通道）。 */
    @Synchronized
    fun reset() {
        db = AppReleaseDb()
        persist()
        runCatching { dir.listFiles()?.forEach { it.deleteRecursively() } }
    }

    // ------------------------------------------------------------------ 内部

    private fun load(): AppReleaseDb {
        val text = StoreFiles.read(indexFile) ?: return AppReleaseDb()
        return runCatching { ApiJson.json.decodeFromString(AppReleaseDb.serializer(), text) }
            .getOrNull() ?: AppReleaseDb()
    }

    private fun persist() {
        StoreFiles.writeAtomically(indexFile, ApiJson.json.encodeToString(AppReleaseDb.serializer(), db))
    }

    private fun sha256Of(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun randomHex(bytes: Int): String {
        val buffer = ByteArray(bytes)
        java.security.SecureRandom().nextBytes(buffer)
        return buffer.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private fun normalizeChannel(raw: String): String =
        if (raw.trim().equals(CHANNEL_BETA, ignoreCase = true)) CHANNEL_BETA else CHANNEL_STABLE

    companion object {
        const val CHANNEL_STABLE = "stable"
        const val CHANNEL_BETA = "beta"

        /** APK 目录（`data/apks/`）。 */
        const val APK_DIR = "apks"

        /** 单包上限 200 MB：够放一个带 Compose + Coil 的正式包，又不至于把内存打爆。 */
        const val MAX_APK_BYTES = 200L * 1024L * 1024L

        fun normalizeChannelName(raw: String?): String =
            if (raw?.trim().equals(CHANNEL_BETA, ignoreCase = true)) CHANNEL_BETA else CHANNEL_STABLE
    }
}
