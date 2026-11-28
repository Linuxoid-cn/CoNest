package com.kernixdev.conest.ui.bills

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.kernixdev.conest.R
import com.kernixdev.conest.core.net.dto.DormMemberDto
import com.kernixdev.conest.core.net.dto.ExpenseCommitDto
import com.kernixdev.conest.core.net.dto.ExpenseDto
import com.kernixdev.conest.core.validation.ExpenseValidation
import com.kernixdev.conest.data.model.ExpenseCategory
import com.kernixdev.conest.ui.common.AvatarBadge
import com.kernixdev.conest.ui.common.KeyValueRow
import com.kernixdev.conest.ui.common.Pill
import com.kernixdev.conest.ui.common.SectionLabel
import com.kernixdev.conest.ui.common.StatusErrorCard
import com.kernixdev.conest.ui.common.StatusHintCard
import com.kernixdev.conest.ui.theme.ErrorRed
import com.kernixdev.conest.ui.common.AppCard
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
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 账单详情（P6 → P9）：金额主视觉 + 类别/分摊 + **变更记录**（时间 + 操作人）+ 链校验 + 作废入口。
 *
 * 规则（用户明确要求）：
 * - 账单不能删除，只能修改或作废；作废是追加一版 `revoke` commit，历史全部保留；
 * - 详情页下方就是「变更记录」：每一版显示动作（创建/编辑/作废）、时间、操作人；
 * - 只有宿舍长能改/作废（[canManage]），其他成员只读；
 * - 已作废的账不能再改，也不计入统计，但历史仍可查看。
 */
@Composable
fun ExpenseDetailScreen(
    state: ExpenseDetailUiState,
    canManage: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onRevoke: () -> Unit,
    onRestore: () -> Unit = {},
    onRefresh: () -> Unit,
    /** P15：成员列表（用来找垫付人的收款码 + 判断谁是宿舍长）。 */
    members: List<DormMemberDto> = emptyList(),
    /** P15：当前用户 id（判断「我是不是付款人」）。 */
    currentUserId: String = "",
    /** P15：添加凭据（字节、文件名、MIME）。 */
    onAttach: (ByteArray, String, String) -> Unit = { _, _, _ -> },
    /** P15：删除凭据。 */
    onRemoveAttachment: (String) -> Unit = {},
    /** P15：「我已转账」（凭据可为空、文件名、MIME、留言）。 */
    onRequestSettle: (ByteArray?, String, String, String) -> Unit = { _, _, _, _ -> },
    /** P15：付款人确认收到钱。 */
    onConfirmSettle: () -> Unit = {},
    /** P15：付款人驳回（原因）。 */
    onRejectSettle: (String) -> Unit = {},
    /** P16：一键催收。 */
    onRemind: () -> Unit = {},
) {
    var confirmRevoke by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }
    val expense = state.expense

    Scaffold(containerColor = Color.Transparent,
        topBar = {
            SmallTopAppBar(color = Color.Transparent, 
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
                        ExpenseHeroCard(
                            state = state,
                            expense = expense,
                            canManage = canManage,
                            onEdit = onEdit,
                        )

                        if (expense.splits.isNotEmpty()) {
                            SectionLabel(
                                text = stringResource(R.string.expense_detail_split_title),
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            SplitCard(expense = expense)
                        }

                        // P15：还款状态（谁垫的、还了没、怎么还）+ 凭据附件
                        SettlementCard(
                            expense = expense,
                            currentUserId = currentUserId,
                            canManage = canManage,
                            members = members,
                            busy = state.settling,
                            onRequestSettle = onRequestSettle,
                            onConfirm = onConfirmSettle,
                            onReject = onRejectSettle,
                            onRemind = onRemind,
                        )
                        AttachmentsCard(
                            expense = expense,
                            uploading = state.uploading,
                            currentUserId = currentUserId,
                            canManage = canManage,
                            onAdd = onAttach,
                            onRemove = onRemoveAttachment,
                        )
                        state.settleNotice?.let { notice ->
                            Text(
                                text = notice,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.primary,
                            )
                        }
                        state.settleError?.let { message ->
                            Text(text = message, style = MiuixTheme.textStyles.footnote1, color = ErrorRed)
                        }

                        SectionLabel(
                            text = stringResource(R.string.expense_history_title),
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        HistoryCard(state = state)

                        state.actionError?.let { message ->
                            Text(
                                text = message,
                                style = MiuixTheme.textStyles.body2,
                                color = ErrorRed,
                            )
                        }

                        when {
                            expense.isRevoked && canManage -> {
                                Text(
                                    text = stringResource(R.string.expense_detail_revoked_hint),
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                // 撤销作废：再写一版 restore commit（历史里会多一条「恢复」记录）
                                Button(
                                    onClick = { confirmRestore = true },
                                    enabled = !state.restoring,
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp),
                                ) {
                                    Text(
                                        text = if (state.restoring) {
                                            stringResource(R.string.expense_saving)
                                        } else {
                                            stringResource(R.string.expense_detail_restore)
                                        },
                                    )
                                }
                            }

                            expense.isRevoked -> Text(
                                text = stringResource(R.string.expense_detail_revoked_hint),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )

                            canManage -> Button(
                                onClick = { confirmRevoke = true },
                                enabled = !state.revoking,
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                            ) {
                                Text(
                                    text = if (state.revoking) {
                                        stringResource(R.string.expense_saving)
                                    } else {
                                        stringResource(R.string.expense_detail_revoke)
                                    },
                                )
                            }

                            else -> Text(
                                text = stringResource(R.string.expense_detail_readonly_hint),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }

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

    if (confirmRevoke && expense != null) {
        ConfirmActionDialog(
            title = stringResource(R.string.expense_detail_revoke_title),
            body = stringResource(R.string.expense_detail_revoke_body),
            confirmText = stringResource(R.string.expense_detail_revoke),
            onDismiss = { confirmRevoke = false },
            onConfirm = {
                confirmRevoke = false
                onRevoke()
            },
        )
    }

    if (confirmRestore && expense != null) {
        ConfirmActionDialog(
            title = stringResource(R.string.expense_detail_restore_title),
            body = stringResource(R.string.expense_detail_restore_body),
            confirmText = stringResource(R.string.expense_detail_restore),
            onDismiss = { confirmRestore = false },
            onConfirm = {
                confirmRestore = false
                onRestore()
            },
        )
    }
}

/** 金额卡：类别/版本/作废状态 + 大字金额 + 说明 + 元信息 + 编辑入口。 */
@Composable
private fun ExpenseHeroCard(
    state: ExpenseDetailUiState,
    expense: ExpenseDto,
    canManage: Boolean,
    onEdit: () -> Unit,
) {
    val emptyNote = stringResource(R.string.bills_note_empty)
    val revoked = expense.isRevoked
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Pill(text = expense.currency)
                CategoryPill(apiValue = expense.category)
                if (expense.version > 1) {
                    Pill(
                        text = stringResource(R.string.expense_detail_version_pill, expense.version),
                        containerColor = MiuixTheme.colorScheme.primaryContainer,
                        contentColor = MiuixTheme.colorScheme.onPrimaryContainer,
                    )
                }
                if (revoked) {
                    StateBadge(
                        text = stringResource(R.string.expense_detail_revoked_pill),
                        containerColor = MiuixTheme.colorScheme.errorContainer,
                        contentColor = MiuixTheme.colorScheme.onErrorContainer,
                    )
                }
            }
            Text(
                text = ExpenseValidation.formatAmount(expense.amountMinor, expense.currency),
                style = TextStyle(fontSize = 38.sp, fontWeight = FontWeight.SemiBold),
                color = if (revoked) {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                } else {
                    Color.Unspecified
                },
                textDecoration = if (revoked) TextDecoration.LineThrough else TextDecoration.None,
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
                label = stringResource(R.string.expense_detail_category_label),
                value = ExpenseCategory.fromApiValue(expense.category)
                    ?.let { stringResource(it.labelRes) }
                    ?: stringResource(R.string.expense_detail_category_empty),
            )
            KeyValueRow(
                label = stringResource(R.string.expense_detail_split_label),
                value = splitSummary(expense),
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

            if (canManage && !revoked) {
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
}

/** 分摊卡：勾了几个人、每人应付多少（均分；余数从前面的人开始补 1 分）。 */
@Composable
private fun SplitCard(expense: ExpenseDto) {
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.expense_detail_split_value, expense.splits.size, splitPerPersonText(expense)),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            expense.splits.forEachIndexed { index, split ->
                if (index > 0) HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AvatarBadge(nickname = split.memberName, avatarUrl = null, size = 30.dp)
                    Text(
                        text = split.memberName,
                        modifier = Modifier.weight(1f),
                        style = MiuixTheme.textStyles.body2,
                    )
                    Text(
                        text = ExpenseValidation.formatAmount(split.amountMinor, expense.currency),
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }
        }
    }
}

/** 「每人 X」：均分除不尽时给区间（`¥33.33–33.34`），避免四舍五入把总数讲错。 */
private fun splitPerPersonText(expense: ExpenseDto): String {
    val amounts = expense.splits.map { it.amountMinor }.distinct().sorted()
    val low = amounts.firstOrNull() ?: return ""
    val high = amounts.lastOrNull() ?: low
    val lowText = ExpenseValidation.formatAmount(low, expense.currency)
    return if (low == high) {
        lowText
    } else {
        lowText + "–" + ExpenseValidation.formatAmount(high, expense.currency).removePrefix(
            ExpenseValidation.symbolOf(expense.currency),
        )
    }
}

private fun splitSummary(expense: ExpenseDto): String = if (expense.splits.isEmpty()) {
    ""
} else {
    "${expense.splits.size} 人"
}

/** 变更记录卡：链校验结论 + 每一版一行（最新在前，含动作、时间、操作人）。 */
@Composable
private fun HistoryCard(state: ExpenseDetailUiState) {
    AppCard {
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

/**
 * 一版记录：动作胶囊（创建/编辑/作废/恢复）+ 操作人 + 时间，下面一行是该版的金额与变更字段。
 *
 * 颜色与列表徽标统一（P11）：编辑=紫、创建=蓝、作废=红、恢复=蓝紫；
 * 左侧的小圆点用同一色，让人一眼看出「这笔账被改过几次、被谁作废」。
 */
@Composable
private fun HistoryRow(commit: ExpenseCommitDto) {
    val op = commit.change.op
    // 按动作语义归类（`admin_revoke` 也算「作废」），不再按字面量兜底成「改」
    val kind = ExpenseOpKind.of(op)
    val opLabel = if (commit.isAdminAction) {
        stringResource(R.string.expense_op_admin_prefix) + stringResource(kind.labelRes)
    } else {
        stringResource(kind.labelRes)
    }
    val accent = kind.accent
    val dotColor = accent
    val badgeContainer = badgeContainerOf(accent)
    val badgeContent = accent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(8.dp)
                .background(dotColor, CircleShape),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StateBadge(
                    text = opLabel,
                    containerColor = badgeContainer,
                    contentColor = badgeContent,
                )
                Text(
                    text = stringResource(R.string.expense_history_who, "v${commit.version}", commit.authorName),
                    style = MiuixTheme.textStyles.body2,
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = formatOccurredAt(commit.createdAt),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Text(
                text = ExpenseValidation.formatAmount(
                    commit.snapshot.amountMinor,
                    commit.snapshot.currency,
                ),
                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                color = if (kind == ExpenseOpKind.Revoke) {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                } else {
                    Color.Unspecified
                },
            )
            // 创建那一版不需要列「变更字段」（五个字段本来就是它的全部内容）
            if (kind != ExpenseOpKind.Create && commit.change.fields.isNotEmpty()) {
                Text(
                    text = stringResource(
                        R.string.expense_history_fields,
                        commit.change.fields.joinToString("、") { ExpenseValidation.fieldLabel(it) },
                    ),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            // 后台远程操作会带原因（「为什么作废 / 为什么改」），原样显示给用户看
            if (commit.reason.isNotBlank()) {
                Text(
                    text = stringResource(R.string.expense_history_reason, commit.reason),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

/** 通用二次确认弹窗：用系统 Dialog 包一层 Miuix 表面，避免额外依赖 Material 的弹窗组件。 */
@Composable
private fun ConfirmActionDialog(
    title: String,
    body: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MiuixTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.body1,
                )
                Text(
                    text = body,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TextButton(
                        text = stringResource(R.string.action_cancel),
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = onConfirm,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(confirmText)
                    }
                }
            }
        }
    }
}
