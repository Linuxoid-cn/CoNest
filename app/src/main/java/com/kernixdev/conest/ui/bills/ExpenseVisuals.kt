package com.kernixdev.conest.ui.bills

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kernixdev.conest.R
import com.kernixdev.conest.data.model.ExpenseCategory
import com.kernixdev.conest.ui.theme.AppShapes
import com.kernixdev.conest.ui.theme.ErrorRed
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 账单的视觉小件（P9）：类别色点、类别胶囊、「改/作废」徽标。
 *
 * 类别色只用于一眼区分（水电费蓝、房租紫、日用品绿、吃饭橙、其他灰），
 * 深浅色模式共用同一组低饱和强调色，靠 `alpha = 0.14` 的容器色把文字压回主题色系。
 */
fun ExpenseCategory?.accentColor(): Color = when (this) {
    ExpenseCategory.WaterElectricity -> Color(0xFF2E86DE)
    ExpenseCategory.Rent -> Color(0xFF8C6BD8)
    ExpenseCategory.Daily -> Color(0xFF2FA36B)
    ExpenseCategory.Meal -> Color(0xFFE0663F)
    ExpenseCategory.Other -> Color(0xFF6B7280)
    null -> Color(0xFF9AA0A6)
}

/**
 * 「改」徽标的紫色（P11）。
 *
 * 之前「改」是灰底灰字，容易被当成禁用态；现在改成**紫色容器 + 紫字**，
 * 与「作废」的红底红字同一档次（深浅色模式共用：容器 `alpha = 0.16` 的紫，
 * 文字用纯紫，在深色底上对比度仍然够）。
 */
val EditPurple: Color = Color(0xFF7C5CD6)

/** 「创建」徽标的蓝（变更记录里用）。 */
val CreateBlue: Color = Color(0xFF2E86DE)

/** 「恢复」徽标的蓝紫（与创建区分，但仍属「正向」色系）。 */
val RestoreIndigo: Color = Color(0xFF5B6BDE)

/** P15：「已还」徽标的绿。 */
val SettledGreen: Color = Color(0xFF1F9D55)

/** P15：「待确认」徽标的琥珀（有人点了「我已转账」，等付款人确认）。 */
val PendingAmber: Color = Color(0xFFB25E00)

/** 徽标容器：纯色压到 16% 透明度当底，深浅色模式下都不会糊住文字。 */
fun badgeContainerOf(color: Color): Color = color.copy(alpha = 0.16f)

/**
 * 一版动作的语义分类：界面只认这四类，不认 op 字面量。
 *
 * 服务端会给「管理后台远程操作」写 `admin_edit` / `admin_revoke` / `admin_restore`，
 * 早期客户端按字面量 `when` 匹配，导致后台作废被兜底显示成「改」。
 * 这里统一按**动作后缀**归类：`admin_revoke` → [Revoke]、`admin_edit` → [Edit]，
 * 以后再加 `ops_revoke` 之类的新名字也不会再掉进兜底分支。
 */
enum class ExpenseOpKind(val labelRes: Int, val accent: Color) {
    Create(R.string.expense_op_create, CreateBlue),
    Edit(R.string.expense_op_edit, EditPurple),
    Revoke(R.string.expense_op_revoke, ErrorRed),
    Restore(R.string.expense_op_restore, RestoreIndigo),
    ;

    companion object {
        fun of(op: String): ExpenseOpKind {
            val normalized = op.trim().lowercase()
            return when {
                normalized.endsWith("revoke") -> Revoke
                normalized.endsWith("restore") -> Restore
                normalized.endsWith("create") -> Create
                else -> Edit
            }
        }
    }
}

/** 变更记录里每一版动作的强调色：编辑=紫、创建=蓝、作废=红、恢复=蓝紫。 */
fun opAccentColor(op: String): Color = ExpenseOpKind.of(op).accent

/**
 * 类别胶囊：小圆角 + 色点 + 中文类别名；空类别不渲染（返回 `Unit` 占位，不影响排版）。
 */
@Composable
fun CategoryPill(apiValue: String, modifier: Modifier = Modifier) {
    val category = ExpenseCategory.fromApiValue(apiValue) ?: return
    val accent = category.accentColor()
    Surface(
        modifier = modifier,
        shape = AppShapes.badge,
        color = accent.copy(alpha = 0.14f),
        contentColor = accent,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(accent, CircleShape),
            )
            Text(
                text = stringResource(category.labelRes),
                style = MiuixTheme.textStyles.footnote2,
                color = accent,
            )
        }
    }
}

/**
 * 状态徽标：列表右侧的「改」/「作废」，以及详情页的「已作废」。
 *
 * 用比 [com.kernixdev.conest.ui.common.Pill] 更窄的圆角和更小的字，
 * 保证它贴在金额右边时不会把金额挤走。
 */
@Composable
fun StateBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = AppShapes.badge,
        color = containerColor,
        contentColor = contentColor,
        shadowElevation = 0.dp,
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote2,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
