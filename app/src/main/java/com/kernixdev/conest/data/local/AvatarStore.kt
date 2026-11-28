package com.kernixdev.conest.data.local

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 本地头像缓存。
 *
 * 相册返回的 `content://` URI 只有临时读权限，重启后可能失效，
 * 所以选图后立刻复制到 `filesDir/avatars/`，`avatarUrl` 记这份本地 URI。
 *
 * - Mock 阶段：`avatarUrl` 是本地 `file://` URI，界面上按路径解码显示；
 * - 真实后端接入后：直传 OpenList 拿到 https 地址再回填，届时这里只做本地预览缓存。
 */
class AvatarStore(private val context: Context) {

    private val dir: File get() = File(context.filesDir, "avatars").apply { mkdirs() }

    /** 复制相册图片到私有目录，返回新的本地 `file://` URI；失败返回 null。 */
    suspend fun importFrom(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val target = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: return@runCatching null

            // 只保留最新一张，避免私有目录无限增长
            dir.listFiles()
                ?.filter { it != target && it.name.startsWith("avatar_") }
                ?.forEach { it.delete() }

            Uri.fromFile(target).toString()
        }.getOrNull()
    }

    /** `avatarUrl` → 本地文件路径；不是本地 URI（例如后端下发的 https 地址）时返回 null。 */
    fun localPathOf(avatarUrl: String?): String? {
        if (avatarUrl.isNullOrBlank()) return null
        if (!avatarUrl.startsWith("file://")) return null
        val path = Uri.parse(avatarUrl).path ?: return null
        return path.takeIf { File(it).isFile }
    }

    fun sizeBytesOf(avatarUrl: String?): Long {
        val path = localPathOf(avatarUrl) ?: return 0L
        return File(path).length()
    }

    /**
     * 直接把相册选中的图片读成字节（P15：头像 / 收款码走真实直传，不再存本地 `file://`）。
     *
     * 只读一次、不落盘：服务端 `PUT /files/{id}` 收原始字节，回来的是带签名的 URL，
     * 换手机、换设备都能看到同一张头像。
     */
    suspend fun readBytes(uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
    }

    /** 相册文件的显示名（`content://` 的最后一截 / 兜底 `avatar.jpg`）。 */
    fun displayNameOf(uri: Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "avatar.jpg"
}
