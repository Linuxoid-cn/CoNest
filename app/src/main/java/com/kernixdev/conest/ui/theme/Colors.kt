package com.kernixdev.conest.ui.theme

import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/**
 * CoNest 配色（2026-11 视觉改版）。
 *
 * 设计目标：**不再是一张白纸**。
 * - 页面底色从纯白换成带一点冷调的「云灰」(`#F4F6FB`)，卡片保持纯白 → 卡片自然浮起来；
 * - 主色从系统蓝换成更克制的靛蓝 (`#4C6FFF`)，只用在主操作、选中态与强调数字；
 * - 面与面之间靠 `outline / dividerLine` 的极浅描边分层，不靠重阴影；
 * - 深色模式整体压到 `#12141A` 一档，卡片 `#191C23`，避免纯黑 + 纯白的高对比刺眼。
 *
 * 所有颜色都从 Miuix 的 `lightColorScheme() / darkColorScheme()` 派生，
 * 只覆盖我们要动的字段，其余沿用 Miuix 默认值 —— 这样组件升级不会崩。
 */

/** 主色（浅色）：靛蓝。 */
val BrandIndigo: Color = Color(0xFF4C6FFF)

/** 错误提示色（Miuix 的 Colors 里 error 偏亮，页面里要一个更沉的红）。 */
val ErrorRed: Color = Color(0xFFD7263D)

/** 主色（深色）：同色相提亮，保证深底上的对比度。 */
val BrandIndigoDark: Color = Color(0xFF7C93FF)

/** 页面底色（浅色）：云灰。 */
val CanvasCloud: Color = Color(0xFFF4F6FB)

/** 页面底色（深色）：夜幕。 */
val CanvasNight: Color = Color(0xFF12141A)

/** 卡片底色（深色）。 */
val SurfaceNight: Color = Color(0xFF191C23)

/** 浅色主题。 */
val LightColors: Colors = lightColorScheme(
    primary = BrandIndigo,
    primaryVariant = BrandIndigo,
    onPrimaryVariant = Color(0xFFEAF0FF),
    primaryContainer = Color(0xFFDCE5FF),
    onPrimaryContainer = Color(0xFF243B8F),
    disabledPrimary = Color(0xFFC3CFF5),
    disabledPrimaryButton = Color(0xFFC3CFF5),
    disabledPrimarySlider = Color(0xFFB9C6EF),
    tertiaryContainer = Color(0xFFE9F1FF),
    onTertiaryContainer = BrandIndigo,
    tertiaryContainerVariant = Color(0xFFE9F1FF),
    background = CanvasCloud,
    onBackground = Color(0xFF15171C),
    onBackgroundVariant = Color(0xFF7C8296),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF15171C),
    surfaceVariant = Color(0xFFFBFCFE),
    onSurfaceSecondary = Color(0xE615171C),
    onSurfaceVariantSummary = Color(0xFF71778A),
    onSurfaceVariantActions = Color(0x8A15171C),
    surfaceContainer = Color(0xFFFFFFFF),
    onSurfaceContainer = Color(0xFF15171C),
    onSurfaceContainerVariant = Color(0xFF8A90A3),
    surfaceContainerHigh = Color(0xFFEDF1F9),
    onSurfaceContainerHigh = Color(0xFF8A90A3),
    surfaceContainerHighest = Color(0xFFE9EEF8),
    onSurfaceContainerHighest = Color(0xFF15171C),
    secondary = Color(0xFFEDEFF5),
    secondaryVariant = Color(0xFFF4F6FB),
    onSecondaryVariant = Color(0xFF30343D),
    secondaryContainer = Color(0xFFEFF2F9),
    onSecondaryContainer = Color(0xFF6C7284),
    secondaryContainerVariant = Color(0xFFEFF2F9),
    onSecondaryContainerVariant = Color(0xFF6C7284),
    error = Color(0xFFE04A3F),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFDECEA),
    onErrorContainer = Color(0xFF8C1D16),
    outline = Color(0xFFE4E9F2),
    dividerLine = Color(0xFFEEF1F7),
    sliderBackground = Color(0x0F15171C),
)

/** 深色主题。 */
val DarkColors: Colors = darkColorScheme(
    primary = BrandIndigoDark,
    primaryVariant = Color(0xFF93A6FF),
    onPrimaryVariant = Color(0xFF1B2450),
    primaryContainer = Color(0xFF2B3566),
    onPrimaryContainer = Color(0xFFD5DDFF),
    disabledPrimary = Color(0xFF33406E),
    disabledPrimaryButton = Color(0xFF33406E),
    disabledPrimarySlider = Color(0xFF3B4775),
    tertiaryContainer = Color(0xFF232B45),
    onTertiaryContainer = Color(0xFF9DB0FF),
    tertiaryContainerVariant = Color(0xFF262F4A),
    background = CanvasNight,
    onBackground = Color(0xE8F1F3F9),
    onBackgroundVariant = Color(0xFF8B93AB),
    surface = SurfaceNight,
    onSurface = Color(0xFFF0F2F7),
    surfaceVariant = Color(0xFF1E222B),
    onSurfaceSecondary = Color(0xD9FFFFFF),
    onSurfaceVariantSummary = Color(0x99FFFFFF),
    onSurfaceVariantActions = Color(0x66FFFFFF),
    surfaceContainer = Color(0xFF1B1F27),
    onSurfaceContainer = Color(0xE8F1F3F9),
    onSurfaceContainerVariant = Color(0xFF8B93AB),
    surfaceContainerHigh = Color(0xFF232833),
    onSurfaceContainerHigh = Color(0xFF7E8698),
    surfaceContainerHighest = Color(0xFF282E3A),
    onSurfaceContainerHighest = Color(0xFFE4E8F1),
    secondary = Color(0xFF2A303B),
    secondaryVariant = Color(0xFF232833),
    onSecondaryVariant = Color(0xFFD6DBE6),
    secondaryContainer = Color(0xFF242A34),
    onSecondaryContainer = Color(0xFF9AA2B4),
    secondaryContainerVariant = Color(0xFF262C37),
    onSecondaryContainerVariant = Color(0xFF9AA2B4),
    error = Color(0xFFFF6B60),
    onError = Color(0xFF2B0906),
    errorContainer = Color(0xFF3A1512),
    onErrorContainer = Color(0xFFFFC9C4),
    outline = Color(0xFF2C323D),
    dividerLine = Color(0xFF262B35),
    windowDimming = Color.Black.copy(alpha = 0.6F),
    sliderBackground = Color(0x26FFFFFF),
)
