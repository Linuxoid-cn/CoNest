package com.kernixdev.conest.ui.bills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
 * 账单详情（P6）：金额 / 说明 / 付款人 / 时间 / 链头 + 只读版本历史 + 本地链校验结果。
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
                        HintCard(text = stringResource(R.string.expense_detail_loading))
                    }

                    state.error != null && expense == null -> {
                        Card {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.expense_detail_error, state.error),
                                    color = ErrorRed,
                                )
                                TextButton(
                                    text = stringResource(R.string.action_retry),
                                    onClick = onRefresh,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    expense != null -> {
                        ExpenseSummaryCard(state = state, onEdit = onEdit)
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

/** 金额卡：大字金额 + 说明 + 付款人/时间 + 版本与链头。 */
@Composable
private fun ExpenseSummaryCard(state: ExpenseDetailUiState, onEdit: () -> Unit) {
    val expense = state.expense ?: return
    val emptyNote = stringResource(R.string.bills_note_empty)
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = ExpenseValidation.formatAmount(expense.amountMinor, expense.currency),
                style = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.SemiBold),
            )
            Text(text = expense.note.ifBlank { emptyNote })
            Text(text = stringResource(R.string.expense_detail_payer, expense.payerName))
            Text(text = stringResource(R.string.expense_detail_time, formatOccurredAt(expense.occurredAt)))
            Text(
                text = stringResource(
                    R.string.expense_detail_version,
                    expense.version,
                    expense.historyCount,
                ),
            )
            expense.headHash?.let { hash ->
                Text(
                    text = stringResource(R.string.expense_detail_head_hash, hash.take(20) + "…"),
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

/** 版本历史卡：本地链校验结论 + 每版一行（最新在前）。 */
@Composable
private fun HistoryCard(state: ExpenseDetailUiState) {
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.expense_history_title))

            ChainBadge(state)

            when {
                state.historyLoading && state.history.isEmpty() -> {
                    Text(stringResource(R.string.expense_history_loading))
                }

                state.historyError != null && state.history.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.expense_history_error, state.historyError),
                        color = ErrorRed,
                    )
                }

                state.history.isEmpty() -> {
                    Text(stringResource(R.string.expense_history_empty))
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
        state.chainChecking -> Text(stringResource(R.string.expense_chain_checking))
        chain == null -> Unit
        chain.valid -> Text(
            text = stringResource(R.string.expense_chain_ok, chain.checkedVersions),
            color = MiuixTheme.colorScheme.primary,
        )

        else -> Text(
            text = stringResource(R.string.expense_chain_broken, chain.brokenAtVersion ?: 0),
            color = ErrorRed,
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
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(
                    R.string.expense_history_row,
                    commit.version,
                    opLabel,
                    commit.authorName,
                ),
            )
            Text(
                text = formatOccurredAt(commit.createdAt),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        Text(
            text = ExpenseValidation.formatAmount(
                commit.snapshot.amountMinor,
                commit.snapshot.currency,
            ),
        )
        if (commit.change.fields.isNotEmpty()) {
            Text(
                text = stringResource(
                    R.string.expense_history_fields,
                    commit.change.fields.joinToString(", "),
                ),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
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
