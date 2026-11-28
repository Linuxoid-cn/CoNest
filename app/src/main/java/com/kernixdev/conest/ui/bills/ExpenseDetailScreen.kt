package com.kernixdev.conest.ui.bills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import com.kernixdev.conest.core.net.dto.ExpenseCommitDto
import com.kernixdev.conest.core.validation.ExpenseValidation
import com.kernixdev.conest.ui.common.KeyValueRow
import com.kernixdev.conest.ui.common.Pill
import com.kernixdev.conest.ui.common.SectionLabel
import com.kernixdev.conest.ui.common.StatusErrorCard
import com.kernixdev.conest.ui.common.StatusHintCard
import com.kernixdev.conest.ui.theme.ErrorRed
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 账单详情（P6，P8 视觉重整）：金额主视觉 + 元信息 + 只读版本历史 + 本地链校验结果。
 *
 * 校验只是提示：不一致时标出第一个断点版本，但**不阻断**查看
 * （`docs/expense-versions.md` §5.2）。
 */
@Composable
fun ExpenseDetailScreen(
    state: ExpenseDetailUiState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onRefresh: () -> Unit,
) {
    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = stringResource(R.string.expense_detail_title),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = MiuixIcons.Back,
                            contentDescription = stringResource(R.string.action_back),
                        )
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
                val expense = state.expense
                when {
                    state.loading && expense == null -> {
                        StatusHintCard(text = stringResource(R.string.expense_detail_loading))
                    }

                    state.error != null && expense == null -> {
                        StatusErrorCard(
                            message = stringResource(R.string.expense_detail_error, state.error),
                            onRetry = onRefresh,
                        )
                    }

                    expense != null -> {
                        ExpenseHeroCard(state = state, onEdit = onEdit)
                        SectionLabel(
                            text = stringResource(R.string.expense_history_title),
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        HistoryCard(state = state)
                        TextButton(
                            text = stringResource(R.string.expense_detail_refresh),
                            onClick = onRefresh,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
    )
}

/** 金额卡：币种 + 大字金额 + 说明 + 元信息 + 编辑入口。 */
@Composable
private fun ExpenseHeroCard(state: ExpenseDetailUiState, onEdit: () -> Unit) {
    val expense = state.expense ?: return
    val emptyNote = stringResource(R.string.bills_note_empty)
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(text = expense.currency)
                if (expense.version > 1) {
                    Pill(
                        text = stringResource(R.string.expense_detail_version_pill, expense.version),
                        containerColor = MiuixTheme.colorScheme.primaryContainer,
                        contentColor = MiuixTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Text(
                text = ExpenseValidation.formatAmount(expense.amountMinor, expense.currency),
                style = TextStyle(fontSize = 38.sp, fontWeight = FontWeight.SemiBold),
            )
            Text(
                text = expense.note.ifBlank { emptyNote },
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            KeyValueRow(
                label = stringResource(R.string.expense_detail_payer_label),
                value = expense.payerName,
            )
            KeyValueRow(
                label = stringResource(R.string.expense_detail_time_label),
                value = formatOccurredAt(expense.occurredAt),
            )
            KeyValueRow(
                label = stringResource(R.string.expense_detail_history_label),
                value = stringResource(R.string.expense_detail_history_value, expense.historyCount),
            )
            expense.headHash?.let { hash ->
                Text(
                    text = stringResource(R.string.expense_detail_head_hash, hash.take(24) + "…"),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }

            Button(
                onClick = onEdit,
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            ) {
                Text(stringResource(R.string.expense_detail_edit))
            }
        }
    }
}

/** 版本历史卡：链校验结论 + 每版一行（最新在前）。 */
@Composable
private fun HistoryCard(state: ExpenseDetailUiState) {
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ChainBadge(state)

            when {
                state.historyLoading && state.history.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.expense_history_loading),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }

                state.historyError != null && state.history.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.expense_history_error, state.historyError),
                        style = MiuixTheme.textStyles.body2,
                        color = ErrorRed,
                    )
                }

                state.history.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.expense_history_empty),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }

                else -> {
                    state.history.reversed().forEachIndexed { index, commit ->
                        if (index > 0) {
                            HorizontalDivider()
                        }
                        HistoryRow(commit = commit)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChainBadge(state: ExpenseDetailUiState) {
    val chain = state.chain
    when {
        state.chainChecking -> Pill(
            text = stringResource(R.string.expense_chain_checking_short),
            containerColor = MiuixTheme.colorScheme.surfaceContainer,
            contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )

        chain == null -> Unit

        chain.valid -> Pill(
            text = stringResource(R.string.expense_chain_ok, chain.checkedVersions),
            containerColor = MiuixTheme.colorScheme.primaryContainer,
            contentColor = MiuixTheme.colorScheme.onPrimaryContainer,
        )

        else -> Pill(
            text = stringResource(R.string.expense_chain_broken, chain.brokenAtVersion ?: 0),
            containerColor = MiuixTheme.colorScheme.errorContainer,
            contentColor = MiuixTheme.colorScheme.onErrorContainer,
        )
    }
}

@Composable
private fun HistoryRow(commit: ExpenseCommitDto) {
    val opLabel = if (commit.change.op == "create") {
        stringResource(R.string.expense_op_create)
    } else {
        stringResource(R.string.expense_op_edit)
    }
    Column(
        modifier = Modifier.padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Pill(text = stringResource(R.string.expense_version_badge, commit.version))
            Text(
                text = stringResource(R.string.expense_history_who, opLabel, commit.authorName),
                style = MiuixTheme.textStyles.body2,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = formatOccurredAt(commit.createdAt),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = ExpenseValidation.formatAmount(
                    commit.snapshot.amountMinor,
                    commit.snapshot.currency,
                ),
                style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
            )
        }
        if (commit.change.fields.isNotEmpty()) {
            Text(
                text = stringResource(
                    R.string.expense_history_fields,
                    commit.change.fields.joinToString(", "),
                ),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}
