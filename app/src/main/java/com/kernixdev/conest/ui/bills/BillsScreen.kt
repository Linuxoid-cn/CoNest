package com.kernixdev.conest.ui.bills

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kernixdev.conest.R
import com.kernixdev.conest.core.net.dto.ExpenseDto
import com.kernixdev.conest.core.validation.ExpenseValidation
import com.kernixdev.conest.data.model.SummaryPeriod
import com.kernixdev.conest.ui.common.AvatarBadge
import com.kernixdev.conest.ui.dorm.DormUiState
import com.kernixdev.conest.ui.theme.ErrorRed
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 账单页（P5 + P6）：统计卡 + 倒序列表 + 分页 + 新增入口。
 *
 * 三种前置态都分开处理，避免用「错误」表达「还没准备好」：
 * - 宿舍还没读出来 → 加载态；宿舍不存在 → 引导去创建/加入（记账的前提是宿舍）；
 * - 有宿舍但一条账都没有 → 空态引导记第一笔；
 * - 请求失败 → 错误态 + 重试。
 *
 * 统计（P6）跟着列表刷新：`term` 没配置时服务端回落到「本月」并给 `fallback`，
 * 这里提示用户去宿舍页设置学期。
 */
@Composable
fun BillsScreen(
    state: BillsUiState,
    dormState: DormUiState,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onAddExpense: () -> Unit,
    onOpenDorm: () -> Unit,
    onSelectPeriod: (SummaryPeriod) -> Unit,
    onOpenExpense: (String) -> Unit,
    onSetupTerm: () -> Unit,
) {
    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = stringResource(R.string.bills_title),
                actions = {
                    if (dormState.hasDorm) {
                        IconButton(onClick = onAddExpense) {
                            Icon(
                                imageVector = MiuixIcons.Add,
                                contentDescription = stringResource(R.string.bills_add),
                            )
                        }
                    }
                },
            )
        },
        content = { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = paddingValues.calculateTopPadding())
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    dormState.loading && !dormState.hasDorm -> {
                        HintCard(text = stringResource(R.string.dorm_loading))
                    }

                    !dormState.hasDorm -> {
                        NoDormCard(onOpenDorm = onOpenDorm)
                    }

                    else -> {
                        SummaryCard(
                            summary = state.summary,
                            onSelectPeriod = onSelectPeriod,
                            onSetupTerm = onSetupTerm,
                        )

                        when {
                            state.loading && state.items.isEmpty() -> {
                                HintCard(text = stringResource(R.string.bills_loading))
                            }

                            state.error != null && state.items.isEmpty() -> {
                                ErrorCard(message = state.error, onRetry = onRefresh)
                            }

                            state.items.isEmpty() -> {
                                EmptyCard(onAddExpense = onAddExpense)
                            }

                            else -> {
                                ExpenseListCard(items = state.items, onOpenExpense = onOpenExpense)

                                state.error?.let { message ->
                                    Text(
                                        text = stringResource(R.string.bills_load_failed, message),
                                        color = ErrorRed,
                                    )
                                }

                                if (state.hasMore) {
                                    LoadMoreRow(
                                        loading = state.loadingMore,
                                        onLoadMore = onLoadMore,
                                    )
                                }
                            }
                        }
                    }
                }

                // 给悬浮的玻璃导航栏留出空间
                Spacer(modifier = Modifier.height(96.dp))
            }
        },
    )
}

/** 统计卡：周期切换 + 分币种合计（不做跨币种换算）。 */
@Composable
private fun SummaryCard(
    summary: SummaryUiState,
    onSelectPeriod: (SummaryPeriod) -> Unit,
    onSetupTerm: () -> Unit,
) {
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.summary_title))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SummaryPeriod.entries.forEach { period ->
                    PeriodChip(
                        period = period,
                        selected = period == summary.period,
                        onClick = { onSelectPeriod(period) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            val data = summary.summary
            when {
                summary.loading && data == null -> Text(stringResource(R.string.summary_loading))

                summary.error != null && data == null -> Text(
                    text = stringResource(R.string.summary_error, summary.error),
                    color = ErrorRed,
                )

                data == null -> Unit

                else -> {
                    Text(
                        text = stringResource(R.string.summary_range, data.start, data.end),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    if (data.totals.isEmpty()) {
                        Text(stringResource(R.string.summary_empty))
                    } else {
                        data.totals.forEach { total ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(total.currency)
                                Text(
                                    text = stringResource(
                                        R.string.summary_total,
                                        ExpenseValidation.formatAmount(total.totalMinor, total.currency),
                                        total.count,
                                    ),
                                )
                            }
                        }
                    }
                    if (data.fallback) {
                        Text(
                            text = stringResource(R.string.summary_term_fallback),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        TextButton(
                            text = stringResource(R.string.summary_setup_term),
                            onClick = onSetupTerm,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodChip(
    period: SummaryPeriod,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MiuixTheme.colorScheme.primary
        } else {
            MiuixTheme.colorScheme.surfaceContainer
        },
        contentColor = if (selected) {
            MiuixTheme.colorScheme.onPrimary
        } else {
            MiuixTheme.colorScheme.onSurface
        },
        border = if (selected) null else BorderStroke(1.dp, MiuixTheme.colorScheme.outline),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(period.labelRes()))
        }
    }
}

private fun SummaryPeriod.labelRes(): Int = when (this) {
    SummaryPeriod.Day -> R.string.summary_period_day
    SummaryPeriod.Week -> R.string.summary_period_week
    SummaryPeriod.Month -> R.string.summary_period_month
    SummaryPeriod.Year -> R.string.summary_period_year
    SummaryPeriod.Term -> R.string.summary_period_term
}

/** 账单列表：一张卡里逐行排，行间用分隔线，避免每笔账一个卡片的视觉噪音。 */
@Composable
private fun ExpenseListCard(items: List<ExpenseDto>, onOpenExpense: (String) -> Unit) {
    Card {
        Column(modifier = Modifier.fillMaxWidth()) {
            items.forEachIndexed { index, expense ->
                if (index > 0) {
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                }
                ExpenseRow(expense = expense, onClick = { onOpenExpense(expense.id) })
            }
        }
    }
}

@Composable
private fun ExpenseRow(expense: ExpenseDto, onClick: () -> Unit) {
    val emptyNote = stringResource(R.string.bills_note_empty)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 列表不额外请求头像：先用付款人首字母，详情页再展开
        AvatarBadge(nickname = expense.payerName, avatarUrl = null, size = 38.dp)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(text = expense.note.ifBlank { emptyNote })
            Text(
                text = stringResource(
                    R.string.bills_row_meta,
                    expense.payerName,
                    formatOccurredAt(expense.occurredAt),
                ),
            )
        }
        Text(
            text = ExpenseValidation.formatAmount(expense.amountMinor, expense.currency),
            style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
        )
    }
}

@Composable
private fun HintCard(text: String) {
    Card {
        Text(
            text = text,
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
        )
    }
}

@Composable
private fun NoDormCard(onOpenDorm: () -> Unit) {
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.bills_no_dorm_title))
            Text(stringResource(R.string.bills_no_dorm_body))
            Button(
                onClick = onOpenDorm,
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            ) {
                Text(stringResource(R.string.bills_open_dorm))
            }
        }
    }
}

@Composable
private fun EmptyCard(onAddExpense: () -> Unit) {
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.bills_empty_title))
            Text(stringResource(R.string.bills_empty_body))
            Button(
                onClick = onAddExpense,
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            ) {
                Text(stringResource(R.string.bills_add))
            }
        }
    }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit) {
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.bills_load_failed, message),
                color = ErrorRed,
            )
            TextButton(
                text = stringResource(R.string.action_retry),
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun LoadMoreRow(loading: Boolean, onLoadMore: () -> Unit) {
    TextButton(
        text = if (loading) {
            stringResource(R.string.bills_loading_more)
        } else {
            stringResource(R.string.bills_load_more)
        },
        onClick = onLoadMore,
        enabled = !loading,
        modifier = Modifier.fillMaxWidth(),
    )
}
