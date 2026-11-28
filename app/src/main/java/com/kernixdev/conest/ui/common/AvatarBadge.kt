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
import androidx.compose.runtime.remember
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
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 圆形头像：有本地图片就显示图，否则用昵称首字母。
 *
 * 只解析 `file://`（Mock 阶段本地头像）；`https://` 头像需要图片库，等接入时再补，
 * 现在会自然退回字母头像。
 */
@Composable
fun AvatarBadge(
    nickname: String,
    avatarUrl: String? = null,
    size: Dp = 56.dp,
    uploading: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val bitmap: ImageBitmap? = remember(avatarUrl) { decodeLocalAvatar(avatarUrl) }
    val letter = nickname.trim().take(1).uppercase().ifBlank { "?" }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MiuixTheme.colorScheme.primary)
            .then(if (onClick != null && !uploading) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = letter,
                style = TextStyle(
                    color = Color.White,
                    fontSize = (size.value / 2.4f).sp,
                    fontWeight = FontWeight.SemiBold,
                ),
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

private fun decodeLocalAvatar(avatarUrl: String?): ImageBitmap? {
    if (avatarUrl.isNullOrBlank() || !avatarUrl.startsWith("file://")) return null
    val path = Uri.parse(avatarUrl).path ?: return null
    return runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
}
