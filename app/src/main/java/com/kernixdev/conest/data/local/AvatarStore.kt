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
}
