package com.kernixdev.conest.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * 圆角与尺寸的统一口径（2026-11 视觉改版：整体「更圆」）。
 *
 * 之前卡片 12dp、控件 8–10dp，看起来偏硬；现在：
 * - 卡片 22dp（大卡片、列表容器）
 * - 控件 14dp（胶囊按钮、分段选择、输入框）
 * - 徽标 10dp（「改 / 作废 / 后台作废」这类小标签）
 * - 全胶囊 999dp（邀请码、币种、分页胶囊）
 *
 * 只在这里定义数值，页面引用 [AppShapes]，避免每个文件各写一个 dp 值。
 */
object AppShapes {

    /** 卡片圆角：列表卡、统计卡、表单卡。 */
    const val CARD_RADIUS_DP = 22

    /** 控件圆角：按钮 / 分段选择 / 输入框。 */
    const val CONTROL_RADIUS_DP = 14

    /** 小徽标圆角：改 / 作废 / 类别胶囊。 */
    const val BADGE_RADIUS_DP = 10

    val card = RoundedCornerShape(CARD_RADIUS_DP.dp)
    val control = RoundedCornerShape(CONTROL_RADIUS_DP.dp)
    val badge = RoundedCornerShape(BADGE_RADIUS_DP.dp)

    /** 全胶囊（邀请码、币种、状态胶囊）。 */
    val pill = RoundedCornerShape(999.dp)

    /** 对话框 / 底部弹层。 */
    val sheet = RoundedCornerShape(28.dp)
}
