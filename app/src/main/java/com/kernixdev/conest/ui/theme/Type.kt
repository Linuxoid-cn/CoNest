package com.kernixdev.conest.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.kernixdev.conest.R

/**
 * MiSans（小米官方免费字体，已子集化到 GB2312 常用字 + ASCII，单字重约 1.6 MB）。
 *
 * Miuix 主题自带排版体系，这里保留字体族供需要自定义排版的文本使用；
 * 字体许可见 README「字体」小节。
 */
val AppFontFamily = FontFamily(
    Font(R.font.mi_sans_regular, weight = FontWeight.Normal),
    Font(R.font.mi_sans_semibold, weight = FontWeight.Medium),
    Font(R.font.mi_sans_semibold, weight = FontWeight.SemiBold),
)
