package com.kernixdev.conest.ui.bills

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.kernixdev.conest.R
import com.kernixdev.conest.core.net.dto.DormMemberDto
import com.kernixdev.conest.core.net.dto.ExpenseAttachmentDto
import com.kernixdev.conest.core.net.dto.ExpenseDto
import com.kernixdev.conest.data.repository.FileRepository
import com.kernixdev.conest.ui.common.AppCard
import com.kernixdev.conest.ui.common.RemoteImage
import com.kernixdev.conest.ui.theme.AppShapes
import com.kernixdev.conest.ui.theme.ErrorRed
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 还款卡（P15）：谁垫付、还了没、怎么还。
 *
 * 视觉与列表徽标同一套颜色：未还=琥珀、待确认=琥珀、已还=绿。
 * 交互收敛成三件事：
 * 1. **我已转账**（欠款人，可附转账截图 + 留言）→ `pending`；
 * 2. **确认已收到 / 驳回**（付款人或宿舍长）；
 * 3. **看收款码**（若有）→ 直接扫码转给垫付人。
 */
@Composable
fun SettlementCard(
    expense: ExpenseDto,
    currentUserId: String,
    canManage: Boolean,
    members: List<DormMemberDto>,
    busy: Boolean,
    onRequestSettle: (proof: ByteArray?, proofName: String, proofMime: String, note: String) -> Unit,
    onConfirm: () -> Unit,
    onReject: (String) -> Unit,
    /// P16：一键催收（对方下次打开能看到）
    onRemind: () -> Unit = {},
) {
    val settlement = expense.settlement
    val payer = members.firstOrNull { it.id == expense.payerId }
    val isPayer = expense.payerId == currentUserId
    /** 用户口径：**只有垫付人能审核**（宿舍长也不行 —— 钱是垫付人自己掏的）。 */
    val canConfirm = isPayer && expense.isSettlePending
    /**
     * 我在这笔账里是不是欠款人：分摊里有我；没设分摊时「宿舍里除垫付人之外的人都算」。
     *
     * 与服务端 `isParticipant` 同一口径，避免 UI 给出一个点下去必然 403 的按钮。
     */
    val amParticipant = !isPayer &&
        (expense.splits.any { it.memberId == currentUserId } || expense.splits.isEmpty())

    var showPayDialog by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var showRejectDialog by remember { mutableStateOf(false) }

    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settle_title),
                    style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                )
                Spacer(modifier = Modifier.weight(1f))
                when {
                    expense.isRevoked -> StateBadge2(
                        text = stringResource(R.string.bills_badge_revoked),
                        tint = ErrorRed,
                    )

                    expense.isSettled -> StateBadge2(
                        text = stringResource(R.string.bills_badge_settled),
                        tint = SettledGreen,
                    )

                    expense.isSettlePending -> StateBadge2(
                        text = stringResource(R.string.bills_badge_pending),
                        tint = PendingAmber,
                    )

                    else -> StateBadge2(
                        text = stringResource(R.string.settle_unsettled),
                        tint = PendingAmber,
                    )
                }
            }

            // 垫付人（默认是宿舍长）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settle_payer),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Text(
                    text = expense.payerName.ifBlank { "—" },
                    style = MiuixTheme.textStyles.body2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (payer?.isLeader == true) {
                    Text(
                        text = stringResource(R.string.settle_payer_leader),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }

            when {
                expense.isRevoked -> Text(
                    text = stringResource(R.string.settle_revoked_hint),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )

                expense.isSettled -> {
                    Text(
                        text = stringResource(
                            R.string.settle_done_line,
                            settlement.settledAt?.let { formatOccurredAt(it) } ?: "",
                            settlement.settledByName.ifBlank { expense.payerName },
                        ),
                        style = MiuixTheme.textStyles.footnote1,
                        color = SettledGreen,
                    )
                }

                expense.isSettlePending -> {
                    val who = settlement.requestedByName.ifBlank { "有人" }
                    Text(
                        text = stringResource(R.string.settle_pending_line, who),
                        style = MiuixTheme.textStyles.footnote1,
                        color = PendingAmber,
                    )
                    if (settlement.requestNote.isNotBlank()) {
                        Text(
                            text = stringResource(R.string.settle_pending_note, settlement.requestNote),
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    if (!settlement.proofUrl.isNullOrBlank()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RemoteImage(
                                url = settlement.proofUrl,
                                size = 56.dp,
                                onClick = { if (settlement.proofUrl != null) showQrDialog = true },
                            )
                            Text(
                                text = stringResource(R.string.settle_proof_open),
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.clickable { showQrDialog = true },
                            )
                        }
                    }
                    if (canConfirm) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onConfirm,
                                enabled = !busy,
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = if (busy) {
                                        stringResource(R.string.expense_saving)
                                    } else {
                                        stringResource(R.string.settle_confirm_action)
                                    },
                                )
                            }
                            TextButton(
                                text = stringResource(R.string.settle_reject_action),
                                onClick = { showRejectDialog = true },
                                enabled = !busy,
                            )
                        }
                    } else {
                        if (!isPayer) {
                            TextButton(
                                text = stringResource(R.string.settle_remind_action),
                                onClick = onRemind,
                                enabled = !busy,
                            )
                        }
                        Text(
                            text = stringResource(R.string.settle_wait_payer),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }

                else -> {
                    // 未还：只有**分摊到这笔账的成员**能提交还款申请；垫付人只等审核
                    when {
                        isPayer -> Text(
                            text = stringResource(R.string.settle_payer_waiting),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )

                        !amParticipant -> Text(
                            text = stringResource(R.string.settle_not_participant),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )

                        else -> {
                            Text(
                                text = stringResource(R.string.settle_unsettled_hint, expense.payerName),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            // 被垫付人驳回过的：把原因留在按钮上方，免得重复提交同一张图
                            if (settlement.rejectReason.isNotBlank()) {
                                Text(
                                    text = stringResource(R.string.settle_rejected_hint, settlement.rejectReason),
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = ErrorRed,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { showPayDialog = true },
                                    enabled = !busy,
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.settle_request_action))
                                }
                                if (!payer?.payQrUrl.isNullOrBlank()) {
                                    TextButton(
                                        text = stringResource(R.string.settle_show_qr),
                                        onClick = { showQrDialog = true },
                                    )
                                }
                                TextButton(
                                    text = stringResource(R.string.settle_remind_action),
                                    onClick = onRemind,
                                    enabled = !busy,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPayDialog) {
        SettleProofDialog(
            onDismiss = { showPayDialog = false },
            onConfirm = { bytes, name, mime, note ->
                showPayDialog = false
                onRequestSettle(bytes, name, mime, note)
            },
        )
    }

    if (showRejectDialog) {
        RejectDialog(
            onDismiss = { showRejectDialog = false },
            onConfirm = { reason ->
                showRejectDialog = false
                onReject(reason)
            },
        )
    }

    if (showQrDialog) {
        val url = settlement.proofUrl?.takeIf { it.isNotBlank() } ?: payer?.payQrUrl
        if (!url.isNullOrBlank()) {
            ImagePreviewDialog(
                url = url,
                title = stringResource(
                    if (settlement.proofUrl.isNullOrBlank()) R.string.settle_qr_title else R.string.settle_proof_title,
                ),
                onDismiss = { showQrDialog = false },
            )
        }
    }
}

/** 账单凭据（P15）：图片给缩略图，其它给文件名 + 大小；上传者或宿舍长可删。 */
@Composable
fun AttachmentsCard(
    expense: ExpenseDto,
    uploading: Boolean,
    currentUserId: String,
    canManage: Boolean,
    onAdd: (ByteArray, String, String) -> Unit,
    onRemove: (String) -> Unit,
) {
    val context = LocalContext.current
    var tooLarge by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val picked = readPickedFile(context, uri)
            when {
                picked == null -> tooLarge = context.getString(R.string.attach_read_failed)
                picked.bytes.size > FileRepository.MAX_BYTES -> tooLarge = context.getString(
                    R.string.attach_too_large,
                    FileRepository.formatSize(picked.bytes.size.toLong()),
                )

                else -> {
                    tooLarge = null
                    onAdd(picked.bytes, picked.name, FileRepository.mimeOf(picked.name))
                }
            }
        }
    }

    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.attach_title, expense.attachments.size),
                    style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = if (uploading) {
                        stringResource(R.string.attach_uploading)
                    } else {
                        stringResource(R.string.attach_add)
                    },
                    style = MiuixTheme.textStyles.body2,
                    color = if (uploading) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable(enabled = !uploading) { picker.launch(arrayOf("*/*")) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }

            if (expense.attachments.isEmpty()) {
                Text(
                    text = stringResource(R.string.attach_empty),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                )
            } else {
                expense.attachments.forEachIndexed { index, attachment ->
                    if (index > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 18.dp))
                    AttachmentRow(
                        attachment = attachment,
                        canRemove = canManage || attachment.uploadedByEmail == currentUserId ||
                            attachment.uploadedByEmail.isBlank(),
                        onRemove = { onRemove(attachment.id) },
                    )
                }
            }

            tooLarge?.let { message ->
                Text(
                    text = message,
                    style = MiuixTheme.textStyles.footnote1,
                    color = ErrorRed,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun AttachmentRow(
    attachment: ExpenseAttachmentDto,
    canRemove: Boolean,
    onRemove: () -> Unit,
) {
    var preview by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (attachment.isImage) {
            RemoteImage(
                url = attachment.url,
                size = 48.dp,
                onClick = { preview = true },
            )
        } else {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(MiuixTheme.colorScheme.surfaceContainerHigh, AppShapes.badge),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "📄", style = MiuixTheme.textStyles.body1)
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = attachment.name.ifBlank { stringResource(R.string.attach_unnamed) },
                style = MiuixTheme.textStyles.body2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(
                    R.string.attach_meta,
                    FileRepository.formatSize(attachment.sizeBytes),
                    attachment.uploadedByName.ifBlank { "—" },
                ),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        if (canRemove) {
            Text(
                text = stringResource(R.string.attach_remove),
                style = MiuixTheme.textStyles.footnote2,
                color = ErrorRed,
                modifier = Modifier
                    .clickable(onClick = onRemove)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }

    if (preview) {
        ImagePreviewDialog(
            url = attachment.url,
            title = attachment.name.ifBlank { stringResource(R.string.attach_unnamed) },
            onDismiss = { preview = false },
        )
    }
}

/** 「我已转账」弹窗：可选上传凭据 + 留言。 */
@Composable
internal fun SettleProofDialog(
    onDismiss: () -> Unit,
    onConfirm: (bytes: ByteArray?, name: String, mime: String, note: String) -> Unit,
) {
    val context = LocalContext.current
    var note by remember { mutableStateOf("") }
    var proofBytes by remember { mutableStateOf<ByteArray?>(null) }
    var proofName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val picked = readPickedFile(context, uri)
            if (picked == null) {
                error = context.getString(R.string.attach_read_failed)
            } else if (picked.bytes.size > FileRepository.MAX_BYTES) {
                error = context.getString(R.string.attach_too_large, FileRepository.formatSize(picked.bytes.size.toLong()))
            } else {
                proofBytes = picked.bytes
                proofName = picked.name
                error = null
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = AppShapes.sheet, color = MiuixTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.settle_request_title),
                    style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                )
                Text(
                    text = stringResource(R.string.settle_request_hint),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                TextField(
                    value = note,
                    onValueChange = { if (it.length <= 200) note = it },
                    label = stringResource(R.string.settle_request_note),
                    useLabelAsPlaceholder = true,
                    singleLine = false,
                    maxLines = 3,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Done),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        text = if (proofBytes == null) {
                            stringResource(R.string.settle_attach_proof)
                        } else {
                            stringResource(R.string.settle_proof_selected, proofName)
                        },
                        onClick = { picker.launch(arrayOf("image/*")) },
                    )
                    if (proofBytes != null) {
                        Text(
                            text = stringResource(R.string.attach_clear),
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.clickable {
                                proofBytes = null
                                proofName = ""
                            },
                        )
                    }
                }
                error?.let { Text(text = it, color = ErrorRed, style = MiuixTheme.textStyles.footnote1) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(text = stringResource(R.string.action_cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
                    Button(
                        onClick = {
                            onConfirm(proofBytes, proofName.ifBlank { "proof.jpg" }, FileRepository.mimeOf(proofName), note)
                        },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.settle_request_submit))
                    }
                }
            }
        }
    }
}

@Composable
internal fun RejectDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var reason by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = AppShapes.sheet, color = MiuixTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.settle_reject_title),
                    style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                )
                TextField(
                    value = reason,
                    onValueChange = { if (it.length <= 200) reason = it },
                    label = stringResource(R.string.settle_reject_reason),
                    useLabelAsPlaceholder = true,
                    singleLine = false,
                    maxLines = 3,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(text = stringResource(R.string.action_cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
                    Button(
                        onClick = { onConfirm(reason) },
                        colors = ButtonDefaults.buttonColors(
                            color = ErrorRed,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.settle_reject_submit))
                    }
                }
            }
        }
    }
}

/** 全屏看图（收款码 / 凭据）：点任意位置关闭。 */
@Composable
internal fun ImagePreviewDialog(url: String, title: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = AppShapes.sheet, color = MiuixTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.body1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center,
                ) {
                    RemoteImage(
                        url = url,
                        size = 300.dp,
                        corner = 16.dp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                TextButton(
                    text = stringResource(R.string.action_close),
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** 从系统选择器拿到的文件：名字 + 字节（超过 5 MB 由调用方拒绝）。 */
private data class PickedFile(val name: String, val bytes: ByteArray)

private fun readPickedFile(context: Context, uri: Uri): PickedFile? = runCatching {
    val name = queryDisplayName(context, uri) ?: "attachment"
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
    PickedFile(name, bytes)
}.getOrNull()

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull()

/** 与 `StateBadge` 同款，但颜色直接传（P15 的绿 / 琥珀）。 */
@Composable
private fun StateBadge2(text: String, tint: Color) {
    Surface(
        shape = AppShapes.badge,
        color = tint.copy(alpha = 0.16f),
        contentColor = tint,
        shadowElevation = 0.dp,
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote2,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}
