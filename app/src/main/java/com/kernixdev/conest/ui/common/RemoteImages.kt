package com.kernixdev.conest.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.kernixdev.conest.core.config.AppConfig
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 远程图片的小件（P15）：凭据缩略图 / 收款码 / 任何服务端下发的图片。
 *
 * 与服务端约定一致：URL 可以是**相对路径**（`/api/v1/files/x?sig=...`），
 * 这里用 `AppConfig.absoluteUrl()` 补成绝对地址后交给 Coil；
 * 加载失败不报错，只留一块底色（凭据图挂了不影响看账单本身）。
 */
@Composable
fun RemoteImage(
    url: String?,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    corner: Dp = 12.dp,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val resolved = remember(url) { AppConfig.absoluteUrl(url) }
    var failed by remember(resolved) { mutableStateOf(false) }
    val shape = RoundedCornerShape(corner)

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (resolved == null || failed) {
            Text(
                text = "🖼",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        } else {
            AsyncImage(
                model = resolved,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = { failed = true },
            )
        }
    }
}

/** 半透明遮罩：图片上叠一层，用来压住底部文字（收款码弹窗用）。 */
val ScrimDark: Color = Color(0x66000000)
