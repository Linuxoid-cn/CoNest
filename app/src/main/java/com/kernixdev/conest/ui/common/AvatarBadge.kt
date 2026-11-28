package com.kernixdev.conest.ui.common

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.kernixdev.conest.core.config.AppConfig
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 圆形头像：网络图（Coil 3）→ 本地图（`file://`）→ 昵称首字母。
 *
 * - `http` / `https`：用 Coil 的 [AsyncImage] 加载（圆形裁剪 + 首字母占位）。
 *   加载中与失败都回退首字母，所以断网 / 挂掉的图床不会留下一个空白圈。
 * - `file://` 与本地路径：沿用 [BitmapFactory] 直接解码（相册选的图还没上传时的本地预览）。
 * - 其余情况（含 `null`）：只显示首字母。
 */
@Composable
fun AvatarBadge(
    nickname: String,
    avatarUrl: String? = null,
    size: Dp = 56.dp,
    uploading: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    // 服务端返回的头像是相对路径（换域名不用改数据），显示前在这里补成绝对地址
    val resolved = remember(avatarUrl) { AppConfig.absoluteUrl(avatarUrl) }
    val bitmap: ImageBitmap? = remember(resolved) { decodeLocalAvatar(resolved) }
    val remoteUrl = remember(resolved) { resolved?.takeIf { it.isRemoteUrl() } }
    val letter = nickname.trim().take(1).uppercase().ifBlank { "?" }

    /** 网络图是否已加载成功：成功后盖住首字母，失败/加载中露出首字母。 */
    var remoteLoaded by remember(remoteUrl) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MiuixTheme.colorScheme.primary)
            .then(if (onClick != null && !uploading) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        when {
            bitmap != null -> Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )

            remoteUrl == null -> LetterText(letter = letter, size = size)
        }

        if (remoteUrl != null) {
            if (!remoteLoaded) LetterText(letter = letter, size = size)
            AsyncImage(
                model = remoteUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { remoteLoaded = true },
                onError = { remoteLoaded = false },
            )
        }

        if (uploading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000)),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "…", style = TextStyle(color = Color.White, fontSize = 20.sp))
            }
        }
    }
}

/** 首字母占位：字号跟着头像尺寸走，圆里居中。 */
@Composable
private fun LetterText(letter: String, size: Dp) {
    Text(
        text = letter,
        style = TextStyle(
            color = Color.White,
            fontSize = (size.value / 2.4f).sp,
            fontWeight = FontWeight.SemiBold,
        ),
    )
}

/** 只有 http(s) 才交给 Coil；`content://` / `file://` / 裸路径走本地解码。 */
private fun String.isRemoteUrl(): Boolean =
    startsWith("http://", ignoreCase = true) || startsWith("https://", ignoreCase = true)

private fun decodeLocalAvatar(avatarUrl: String?): ImageBitmap? {
    if (avatarUrl.isNullOrBlank() || avatarUrl.isRemoteUrl()) return null
    val path = when {
        avatarUrl.startsWith("file://") -> Uri.parse(avatarUrl).path
        // 本地绝对路径（Mock 阶段可能直接存路径）
        else -> avatarUrl
    } ?: return null
    return runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
}
