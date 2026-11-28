package com.kernixdev.conest.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 页面底色：一层竖向渐变 + 两团柔光，而不是一块纯色。
 *
 * 为什么用「柔光」而不是更花的渐变：这是一个记账工具，底子要安静；
 * 只在**顶部偏冷**、**右下偏暖**各加一点点带颜色的雾，让人一眼看出界面有层次，
 * 又不会跟卡片里的数字抢注意力。深色模式下把两团光压到很低的透明度。
 *
 * 用法：放在内容层最底下（`Box` 的第一个子节点），上层页面用
 * `Scaffold(containerColor = Color.Transparent)` 透出来。
 */
@Composable
fun AmbientBackdrop(modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    val base = MiuixTheme.colorScheme.background
    val cool = if (dark) Color(0xFF1B2A55) else Color(0xFFDCE6FF)
    val warm = if (dark) Color(0xFF2A2140) else Color(0xFFFFE7F1)
    val coolAlpha = if (dark) 0.55f else 0.85f
    val warmAlpha = if (dark) 0.45f else 0.7f

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(base, base))),
        )
        // 左上冷光：靛蓝雾
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(360.dp)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(cool.copy(alpha = coolAlpha), Color.Transparent),
                    ),
                    shape = CircleShape,
                ),
        )
        // 右下暖光：一点粉橘，和冷光形成冷暖对比
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(420.dp)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(warm.copy(alpha = warmAlpha), Color.Transparent),
                    ),
                    shape = CircleShape,
                ),
        )
    }
}
