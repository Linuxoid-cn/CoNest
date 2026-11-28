package com.kernixdev.conest.ui.repayment

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.kernixdev.conest.R
import com.kernixdev.conest.core.net.dto.RepaymentItemDto
import com.kernixdev.conest.core.net.dto.RepaymentOverviewDto
import com.kernixdev.conest.ui.bills.ImagePreviewDialog
import com.kernixdev.conest.ui.bills.PendingAmber
import com.kernixdev.conest.ui.bills.RejectDialog
import com.kernixdev.conest.ui.bills.SettleProofDialog
import com.kernixdev.conest.ui.bills.SettledGreen
import com.kernixdev.conest.ui.bills.formatOccurredAt
import com.kernixdev.conest.ui.common.AppCard
import com.kernixdev.conest.ui.common.Pill
import com.kernixdev.conest.ui.common.RemoteImage
import com.kernixdev.conest.ui.common.SectionLabel
import com.kernixdev.conest.ui.theme.AppShapes
import com.kernixdev.conest.ui.theme.ErrorRed
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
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
 * 还款页（主页「还款」进来）：**成员提交 → 垫付人审核 → 已还清**。
 *
 * 一页三块：
 * 1. 顶部概览（我还欠多少 + 「还款」「查看订单」两个按钮）；
 * 2. **等我审核**：我垫付、别人提交了还款申请 —— 只有这里能确认收款 / 驳回；
 * 3. **我提交的** + **我该还的**：已提交等审核的、还需要去还的。
 */
@Composable
fun RepaymentScreen(
    state: RepaymentUiState,
    onBack: () -> Unit,
    onViewOrders: () -> Unit,
    onRefresh: () -> Unit,
    onRequestSettle: (expenseId: String, proof: ByteArray?, proofName: String, proofMime: String, note: String) -> Unit,
    onConfirm: (expenseId: String) -> Unit,
    onReject: (expenseId: String, reason: String) -> Unit,
    onClearNotice: () -> Unit,
    onOpenExpense: (expenseId: String) -> Unit = {},
) {
    val overview = state.overview

    /** 正在提交还款申请的那一笔。 */
    var payTarget by remember { mutableStateOf<RepaymentItemDto?>(null) }
    /** 正在选「要还哪一笔」。 */
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    /** 正在驳回的那一笔。 */
    var rejectTarget by remember { mutableStateOf<RepaymentItemDto?>(null) }
    /** 正在看收款码 / 凭据。 */
    var previewUrl by remember { mutableStateOf<String?>(null) }
    var previewTitle by remember { mutableStateOf("") }

    // 提示 3 秒后自动消失，避免下次进来还挂着上次的成功文案
    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            kotlinx.coroutines.delay(3_000)
            onClearNotice()
        }
    }

    val openPayFlow = {
        when {
            overview.toPay.size == 1 -> payTarget = overview.toPay.first()
            overview.toPay.isEmpty() -> Unit
            else -> pickerOpen = true
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            SmallTopAppBar(
                color = Color.Transparent,
                title = stringResource(R.string.repayment_title),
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
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HeroCard(
                    overview = overview,
                    loading = state.loading,
                    error = state.error,
                    onPay = openPayFlow,
                    onOrders = onViewOrders,
                    onRetry = onRefresh,
                )

                state.actionError?.let { message ->
                    Text(
                        text = message,
                        style = MiuixTheme.textStyles.footnote1,
                        color = ErrorRed,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                state.notice?.let { message ->
                    Text(
                        text = message,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                if (overview.toReview.isNotEmpty()) {
                    SectionLabel(stringResource(R.string.repayment_section_review))
                    overview.toReview.forEach { item ->
                        ReviewCard(
                            item = item,
                            busy = state.busyExpenseId == item.expenseId,
                            onConfirm = { onConfirm(item.expenseId) },
                            onReject = { rejectTarget = item },
                            onOpen = { onOpenExpense(item.expenseId) },
                            onPreview = { url, title ->
                                previewUrl = url
                                previewTitle = title
                            },
                        )
                    }
                }

                if (overview.waiting.isNotEmpty()) {
                    SectionLabel(stringResource(R.string.repayment_section_waiting))
                    overview.waiting.forEach { item ->
                        WaitingCard(item = item, onOpen = { onOpenExpense(item.expenseId) })
                    }
                }

                SectionLabel(stringResource(R.string.repayment_section_pay))
                if (overview.toPay.isEmpty()) {
                    AppCard {
                        Text(
                            text = stringResource(R.string.repayment_empty_pay),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                        )
                    }
                } else {
                    overview.toPay.forEach { item ->
                        PayCard(
                            item = item,
                            busy = state.busyExpenseId == item.expenseId,
                            onPay = { payTarget = item },
                            onOpen = { onOpenExpense(item.expenseId) },
                            onPreview = { url, title ->
                                previewUrl = url
                                previewTitle = title
                            },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        },
    )

    // ---------------------------------------------------------------- 弹窗

    if (pickerOpen) {
        PayPickerDialog(
            items = overview.toPay,
            onDismiss = { pickerOpen = false },
            onPick = { item ->
                pickerOpen = false
                payTarget = item
            },
        )
    }

    payTarget?.let { target ->
        SettleProofDialog(
            onDismiss = { payTarget = null },
            onConfirm = { bytes, name, mime, note ->
                payTarget = null
                onRequestSettle(target.expenseId, bytes, name, mime, note)
            },
        )
    }

    rejectTarget?.let { target ->
        RejectDialog(
            onDismiss = { rejectTarget = null },
            onConfirm = { reason ->
                rejectTarget = null
                onReject(target.expenseId, reason)
            },
        )
    }

    val url = previewUrl
    if (url != null) {
        ImagePreviewDialog(url = url, title = previewTitle, onDismiss = { previewUrl = null })
    }
}

/** 顶部概览：我还欠多少 + 「还款」「查看订单」。 */
@Composable
private fun HeroCard(
    overview: RepaymentOverviewDto,
    loading: Boolean,
    error: String?,
    onPay: () -> Unit,
    onOrders: () -> Unit,
    onRetry: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val owes = overview.owesText
    AppCard {
        Box {
            // 柔光渐变底：深浅色都用主题色压出来，不写死颜色
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                scheme.primary.copy(alpha = 0.16f),
                                scheme.tertiaryContainer.copy(alpha = 0.55f),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.repayment_hero_label),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    if (overview.toReviewCount > 0) {
                        Pill(
                            text = stringResource(R.string.repayment_home_review, overview.toReviewCount),
                            containerColor = PendingAmber.copy(alpha = 0.16f),
                            contentColor = PendingAmber,
                        )
                    }
                }

                Text(
                    text = when {
                        loading && overview.items.isEmpty() -> stringResource(R.string.repayment_loading)
                        owes.isNotBlank() -> owes
                        else -> stringResource(R.string.repayment_all_clear)
                    },
                    style = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.SemiBold),
                    color = if (owes.isNotBlank()) MiuixTheme.colorScheme.onSurface else SettledGreen,
                )

                Text(
                    text = repaymentHint(overview),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )

                error?.let { message ->
                    Text(
                        text = message,
                        style = MiuixTheme.textStyles.footnote2,
                        color = ErrorRed,
                    )
                    TextButton(
                        text = stringResource(R.string.action_retry),
                        onClick = onRetry,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onPay,
                        enabled = overview.toPay.isNotEmpty() && !loading,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.repayment_action_pay))
                    }
                    Button(
                        onClick = onOrders,
                        colors = ButtonDefaults.buttonColors(
                            color = MiuixTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MiuixTheme.colorScheme.primary,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.repayment_action_orders))
                    }
                }
            }
        }
    }
}

/** 等我审核：别人提交的还款申请（只有垫付人能确认 / 驳回）。 */
@Composable
private fun ReviewCard(
    item: RepaymentItemDto,
    busy: Boolean,
    onConfirm: () -> Unit,
    onReject: () -> Unit,
    onOpen: () -> Unit,
    onPreview: (String, String) -> Unit,
) {
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ItemHead(item = item, amountText = item.amountText, onClick = onOpen)
            Text(
                text = stringResource(R.string.repayment_pending_line, item.requestedByName.ifBlank { "—" }),
                style = MiuixTheme.textStyles.footnote1,
                color = PendingAmber,
            )
            if (item.requestNote.isNotBlank()) {
                Text(
                    text = stringResource(R.string.repayment_note_line, item.requestNote),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            val proof = item.proofUrl
            if (!proof.isNullOrBlank()) {
                val proofTitle = stringResource(R.string.settle_proof_title)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RemoteImage(
                        url = proof,
                        size = 56.dp,
                        onClick = { onPreview(proof, proofTitle) },
                    )
                    Text(
                        text = stringResource(R.string.settle_proof_open),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable { onPreview(proof, proofTitle) }
                            .padding(4.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onConfirm,
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = if (busy) {
                            stringResource(R.string.repayment_busy)
                        } else {
                            stringResource(R.string.repayment_confirm_action)
                        },
                    )
                }
                TextButton(
                    text = stringResource(R.string.settle_reject_action),
                    onClick = onReject,
                    enabled = !busy,
                )
            }
        }
    }
}

/** 我提交的：等垫付人审核。 */
@Composable
private fun WaitingCard(item: RepaymentItemDto, onOpen: () -> Unit) {
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ItemHead(item = item, amountText = item.amountText, onClick = onOpen)
            Text(
                text = stringResource(R.string.repayment_wait_line, item.payerName.ifBlank { "—" }),
                style = MiuixTheme.textStyles.footnote1,
                color = PendingAmber,
            )
        }
    }
}

/** 我该还的：去提交还款申请。 */
@Composable
private fun PayCard(
    item: RepaymentItemDto,
    busy: Boolean,
    onPay: () -> Unit,
    onOpen: () -> Unit,
    onPreview: (String, String) -> Unit,
) {
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ItemHead(item = item, amountText = item.amountText, onClick = onOpen)
            Text(
                text = stringResource(R.string.repayment_pay_hint, item.payerName.ifBlank { "—" }),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (item.rejectReason.isNotBlank()) {
                Text(
                    text = stringResource(R.string.repayment_rejected_line, item.rejectReason),
                    style = MiuixTheme.textStyles.footnote2,
                    color = ErrorRed,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onPay,
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(
                        text = if (busy) {
                            stringResource(R.string.repayment_busy)
                        } else {
                            stringResource(R.string.repayment_action_pay)
                        },
                    )
                }
                val qr = item.payerPayQrUrl
                if (!qr.isNullOrBlank()) {
                    val qrTitle = stringResource(R.string.settle_qr_title)
                    TextButton(
                        text = stringResource(R.string.settle_show_qr),
                        onClick = { onPreview(qr, qrTitle) },
                    )
                }
            }
        }
    }
}

/** 卡片头：说明 + 金额（点整块进账单详情）。 */
@Composable
private fun ItemHead(item: RepaymentItemDto, amountText: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.note.ifBlank { stringResource(R.string.repayment_item_unnamed) },
                style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            )
            Text(
                text = amountText,
                style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                color = MiuixTheme.colorScheme.primary,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Pill(text = stringResource(R.string.repayment_payer, item.payerName.ifBlank { "—" }))
            Text(
                text = formatOccurredAt(item.occurredAt),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

/** 多笔待还时先选一笔（只有一笔时直接进还款弹窗）。 */
@Composable
private fun PayPickerDialog(
    items: List<RepaymentItemDto>,
    onDismiss: () -> Unit,
    onPick: (RepaymentItemDto) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = AppShapes.sheet, color = MiuixTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.repayment_picker_title),
                    style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                )
                Text(
                    text = stringResource(R.string.repayment_picker_hint),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(AppShapes.control)
                                .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                                .clickable { onPick(item) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.note.ifBlank { stringResource(R.string.repayment_item_unnamed) },
                                    style = MiuixTheme.textStyles.body1,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.repayment_pay_hint,
                                        item.payerName.ifBlank { "—" },
                                    ),
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = item.amountText,
                                style = MiuixTheme.textStyles.body1,
                                color = MiuixTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                TextButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
