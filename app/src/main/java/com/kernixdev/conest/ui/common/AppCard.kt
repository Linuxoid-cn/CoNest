package com.kernixdev.conest.ui.common

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kernixdev.conest.ui.theme.AppShapes
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.CardDefaults

/**
 * 统一卡片：比 Miuix 默认更圆（22dp），其余行为不变。
 *
 * 页面上所有「一张卡」的地方都用它，改圆角只改 [AppShapes.CARD_RADIUS_DP]。
 */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    colors: CardColors = CardDefaults.defaultColors(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier,
        cornerRadius = AppShapes.CARD_RADIUS_DP.dp,
        colors = colors,
        content = content,
    )
}
