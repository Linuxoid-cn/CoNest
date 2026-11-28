package com.kernixdev.conest.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 应用主题：Miuix 组件体系 + CoNest 自有配色（见 [LightColors] / [DarkColors]）。
 *
 * - 深浅色**只跟随系统**，不做应用内开关（既定约束）；
 * - 配色不再用 Miuix 默认的「纯白 / 纯黑」，而是云灰底 + 纯白卡、夜幕底 + 微亮卡，
 *   这样卡片与页面之间有层次，不会看起来像一张白纸；
 * - 文字样式仍用 Miuix 默认那一套（字号 / 字重已经调好），只换颜色。
 */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = remember(dark) { if (dark) DarkColors else LightColors }
    MiuixTheme(colors = colors, content = content)
}
