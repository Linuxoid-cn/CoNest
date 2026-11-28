package com.kernixdev.conest.ui.dorm

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.kernixdev.conest.R
import com.kernixdev.conest.core.net.dto.DormAuditEventDto
import com.kernixdev.conest.core.net.dto.DormDto
import com.kernixdev.conest.core.net.dto.DormMemberDto
import com.kernixdev.conest.core.net.dto.TermDto
import com.kernixdev.conest.core.validation.InviteTtl
import com.kernixdev.conest.core.validation.TermValidation
import com.kernixdev.conest.ui.common.AvatarBadge
import com.kernixdev.conest.ui.common.Pill
import com.kernixdev.conest.ui.common.SectionLabel
import com.kernixdev.conest.ui.common.StatusEmptyCard
import com.kernixdev.conest.ui.theme.ErrorRed
import kotlinx.coroutines.delay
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
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 宿舍信息页（P3/P4/P6/P10）：宿舍名、邀请码（含有效期）、成员、学期列表、管理日志。
 *
 * - 成员列表进页即拉，之后由实时通道推送（`member.joined` / `member.updated`）静默刷新；
 * - 学期是多份的（P10）：每行「名称 / 起止」+ 宿舍长的「改」「删」，底部「新增学期」；
 * - 邀请码有效期只有宿舍长能设，卡片上显示「永久有效 / 剩 6 天 3 小时 / 已过期」；
 * - 底部「管理日志」是**只读**的宿舍审计事件（触底自动加载更多）。
 */
@Composable
fun DormDetailScreen(
    state: DormUiState,
    onBack: () -> Unit,
    onCreateTerm: (String, String, String) -> Unit,
    onUpdateTerm: (String, String, String, String) -> Unit,
    onDeleteTerm: (String) -> Unit,
    onSetInviteTtl: (Long?) -> Unit,
    onLoadMoreAudit: () -> Unit,
    onTransferLeader: (String) -> Unit = {},
    onRename: (String) -> Unit = {},
    onRemoveMember: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val dorm = state.dorm
    var copied by remember { mutableStateOf(false) }
    /** 非空 = 正在对被管理的成员做操作（宿舍长显示）。 */
    var managingMember by remember { mutableStateOf<DormMemberDto?>(null) }
    /** 非空 = 正在修改宿舍名。 */
    var renaming by remember { mutableStateOf(false) }
    /** 非空 = 正在修改这份学期；`true` = 新增学期。 */
    var editingTerm by remember { mutableStateOf<TermDto?>(null) }
    var creatingTerm by remember { mutableStateOf(false) }
    /** 非空 = 正在确认删除这份学期。 */
    var deletingTerm by remember { mutableStateOf<TermDto?>(null) }
    /** 是否打开邀请码有效期弹窗。 */
    var editingInviteTtl by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()

    LaunchedEffect(copied) {
        if (copied) {
            delay(2_500)
            copied = false
        }
    }

    // 管理日志触底加载更多：与账单列表同一套 snapshotFlow 写法
    // （不在组合期读 scrollState.value，列表再长也不会按像素重组）。
    val latestHasMore by rememberUpdatedState(state.auditHasMore)
    val latestLoading by rememberUpdatedState(state.auditLoading || state.auditLoadingMore)
    val latestLoadMore by rememberUpdatedState(onLoadMoreAudit)
    LaunchedEffect(scrollState) {
        snapshotFlow { scrollState.value to scrollState.maxValue }
            .collect { (value, max) ->
                val nearBottom = max > 0 && value >= max - AUTO_LOAD_THRESHOLD_PX
                if (nearBottom && latestHasMore && !latestLoading) latestLoadMore()
            }
    }

    Scaffold(containerColor = Color.Transparent,
        topBar = {
            SmallTopAppBar(color = Color.Transparent, 
                title = stringResource(R.string.dorm_detail_title),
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
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (dorm == null) {
                    StatusEmptyCard(
                        title = stringResource(R.string.dorm_empty_hint),
                        actionText = stringResource(R.string.dorm_back_home),
                        onAction = onBack,
                    )
                    return@Column
                }

                // 宿舍名 + 成员数 + 宿舍长
                AppCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = dorm.name,
                                modifier = Modifier.weight(1f),
                                style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
                            )
                            // 宿舍名只有宿舍长能改（服务端同样会拦，返回 3005）
                            if (state.isLeader) {
                                TextButton(
                                    text = stringResource(R.string.dorm_rename_action),
                                    onClick = { renaming = true },
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Pill(text = stringResource(R.string.dorm_member_count, dorm.memberCount))
                            if (dorm.leaderName.isNotBlank()) {
                                Pill(
                                    text = stringResource(R.string.dorm_leader_label) + " " + dorm.leaderName,
                                    containerColor = MiuixTheme.colorScheme.primaryContainer,
                                    contentColor = MiuixTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.dorm_leader_hint),
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        state.manageError?.let { message ->
                            Text(
                                text = message,
                                style = MiuixTheme.textStyles.body2,
                                color = ErrorRed,
                            )
                        }
                    }
                }

                // 邀请码 + 有效期
                InviteCard(
                    dorm = dorm,
                    isLeader = state.isLeader,
                    saving = state.inviteSaving,
                    copied = copied,
                    onCopy = {
                        copyInviteCode(context, dorm.inviteCode)
                        copied = true
                    },
                    onEditTtl = { editingInviteTtl = true },
                )

                SectionLabel(
                    text = stringResource(R.string.dorm_members_title),
                    modifier = Modifier.padding(top = 2.dp),
                )
                MembersCard(state = state, onManage = { managingMember = it })

                SectionLabel(
                    text = stringResource(R.string.dorm_term_title),
                    modifier = Modifier.padding(top = 2.dp),
                )
                TermsCard(
                    state = state,
                    onEdit = { editingTerm = it },
                    onDelete = { deletingTerm = it },
                    onCreate = { creatingTerm = true },
                )

                SectionLabel(
                    text = stringResource(R.string.dorm_audit_title),
                    modifier = Modifier.padding(top = 2.dp),
                )
                AuditCard(state = state)
            }
        },
    )

    managingMember?.let { member ->
        MemberActionsDialog(
            nickname = member.nickname,
            transferring = state.leaderTransferring,
            removing = state.removingMember,
            onDismiss = { managingMember = null },
            onTransfer = {
                onTransferLeader(member.id)
                managingMember = null
            },
            onRemove = {
                onRemoveMember(member.id)
                managingMember = null
            },
        )
    }

    if (renaming) {
        RenameDormDialog(
            initial = dorm?.name.orEmpty(),
            saving = state.renaming,
            onDismiss = { renaming = false },
            onConfirm = { name ->
                onRename(name)
                renaming = false
            },
        )
    }

    if (editingInviteTtl) {
        InviteTtlDialog(
            dorm = dorm,
            saving = state.inviteSaving,
            error = state.manageError,
            onDismiss = { editingInviteTtl = false },
            onConfirm = { ttl ->
                onSetInviteTtl(ttl)
                editingInviteTtl = false
            },
        )
    }

    val editingTermValue = editingTerm
    if (creatingTerm || editingTermValue != null) {
        TermDialog(
            initial = editingTermValue,
            saving = state.termsSaving,
            error = state.termFormError,
            onDismiss = {
                creatingTerm = false
                editingTerm = null
            },
            onConfirm = { name, startDate, endDate ->
                if (editingTermValue == null) {
                    onCreateTerm(name, startDate, endDate)
                } else {
                    onUpdateTerm(editingTermValue.id, name, startDate, endDate)
                }
                creatingTerm = false
                editingTerm = null
            },
        )
    }

    deletingTerm?.let { term ->
        ConfirmDialog(
            title = stringResource(R.string.dorm_term_delete_title),
            body = stringResource(R.string.dorm_term_delete_body, term.name),
            confirmText = stringResource(R.string.dorm_term_delete),
            onDismiss = { deletingTerm = null },
            onConfirm = {
                onDeleteTerm(term.id)
                deletingTerm = null
            },
        )
    }
}

/** 邀请码卡：码、复制、有效期状态（宿舍长可改）。 */
@Composable
private fun InviteCard(
    dorm: DormDto,
    isLeader: Boolean,
    saving: Boolean,
    copied: Boolean,
    onCopy: () -> Unit,
    onEditTtl: () -> Unit,
) {
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionLabel(stringResource(R.string.dorm_invite_label))
            Text(
                text = dorm.inviteCode,
                style = TextStyle(
                    fontSize = 34.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 4.sp,
                ),
            )
            Text(
                text = stringResource(R.string.dorm_invite_hint),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )

            // 有效期状态：永久 / 剩 X / 已过期
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val expiry = InviteTtl.expiryOf(dorm.inviteCodeExpiresAt)
                val expired = expiry is InviteTtl.Expiry.Expired
                Pill(
                    text = inviteTtlText(expiry),
                    containerColor = if (expired) {
                        MiuixTheme.colorScheme.errorContainer
                    } else {
                        MiuixTheme.colorScheme.secondaryContainer
                    },
                    contentColor = if (expired) {
                        MiuixTheme.colorScheme.onErrorContainer
                    } else {
                        MiuixTheme.colorScheme.onSecondaryContainer
                    },
                )
                if (isLeader) {
                    TextButton(
                        text = if (saving) {
                            stringResource(R.string.dorm_invite_ttl_saving)
                        } else {
                            stringResource(R.string.dorm_invite_ttl_action)
                        },
                        onClick = onEditTtl,
                        enabled = !saving,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onCopy,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.dorm_copy_invite))
                }
                if (copied) {
                    Pill(
                        text = stringResource(R.string.dorm_copied),
                        containerColor = MiuixTheme.colorScheme.primaryContainer,
                        contentColor = MiuixTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

/** 有效期状态 → 中文（「剩 6 天 3 小时」「剩 40 分钟」「已过期」「永久有效」）。 */
@Composable
private fun inviteTtlText(expiry: InviteTtl.Expiry): String = when (expiry) {
    InviteTtl.Expiry.Permanent -> stringResource(R.string.dorm_invite_permanent)
    InviteTtl.Expiry.Expired -> stringResource(R.string.dorm_invite_expired)
    is InviteTtl.Expiry.Remaining -> when {
        expiry.days > 0 -> stringResource(
            R.string.dorm_invite_remaining_days,
            expiry.days,
            expiry.hours,
        )

        expiry.hours > 0 -> stringResource(
            R.string.dorm_invite_remaining_hours,
            expiry.hours,
            expiry.minutes,
        )

        else -> stringResource(R.string.dorm_invite_remaining_minutes, expiry.minutes)
    }
}

/** 成员列表（P4 → P9）：进页拉取 + 实时静默刷新 + 宿舍长徽标与转让入口。 */
@Composable
private fun MembersCard(state: DormUiState, onManage: (DormMemberDto) -> Unit) {
    val leaderId = state.dorm?.leaderId.orEmpty()
    AppCard {
        Column(modifier = Modifier.fillMaxWidth()) {
            when {
                state.membersLoading && state.members.isEmpty() -> Text(
                    text = stringResource(R.string.dorm_members_loading),
                    modifier = Modifier.padding(18.dp),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )

                state.membersError != null && state.members.isEmpty() -> Text(
                    text = stringResource(R.string.dorm_members_error, state.membersError),
                    modifier = Modifier.padding(18.dp),
                    style = MiuixTheme.textStyles.body2,
                    color = ErrorRed,
                )

                state.members.isEmpty() -> Text(
                    text = stringResource(R.string.dorm_members_empty),
                    modifier = Modifier.padding(18.dp),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )

                else -> {
                    state.members.forEachIndexed { index, member ->
                        if (index > 0) {
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 18.dp))
                        }
                        MemberRow(
                            member = member,
                            isLeader = member.id == leaderId,
                            // 只有现任宿舍长能管理别人（自己那一行不显示按钮）
                            canManage = state.isLeader && member.id != leaderId,
                            managing = state.leaderTransferring || state.removingMember,
                            onManage = { onManage(member) },
                        )
                    }
                    Text(
                        text = stringResource(R.string.dorm_members_realtime),
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}

@Composable
private fun MemberRow(
    member: DormMemberDto,
    isLeader: Boolean,
    canManage: Boolean,
    managing: Boolean,
    onManage: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarBadge(
            nickname = member.nickname,
            avatarUrl = member.avatarUrl,
            size = 38.dp,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = member.nickname,
                    style = MiuixTheme.textStyles.body1,
                )
                if (isLeader) {
                    Pill(
                        text = stringResource(R.string.dorm_leader_pill),
                        containerColor = MiuixTheme.colorScheme.primaryContainer,
                        contentColor = MiuixTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            // ISO-8601 → 只显示日期部分，完整时间在详情里再展开
            Text(
                text = member.joinedAt.take(10),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        if (canManage) {
            TextButton(
                text = stringResource(R.string.dorm_member_manage),
                onClick = onManage,
            )
        }
    }
}

/**
 * 学期列表卡（P10）：每行「名称 / 起止」+ 宿舍长的「改」「删」，底部「新增学期」。
 *
 * 学期决定统计里 `period=term` 的区间，所以这里的数据就是统计胶囊的来源。
 */
@Composable
private fun TermsCard(
    state: DormUiState,
    onEdit: (TermDto) -> Unit,
    onDelete: (TermDto) -> Unit,
    onCreate: () -> Unit,
) {
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when {
                state.termsLoading && state.terms.isEmpty() -> Text(
                    text = stringResource(R.string.dorm_term_loading),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )

                state.termsError != null && state.terms.isEmpty() -> Text(
                    text = stringResource(R.string.dorm_term_error, state.termsError),
                    style = MiuixTheme.textStyles.body2,
                    color = ErrorRed,
                )

                state.terms.isEmpty() -> Text(
                    text = stringResource(R.string.dorm_term_unset),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )

                else -> state.terms.forEachIndexed { index, term ->
                    if (index > 0) HorizontalDivider()
                    TermRow(
                        term = term,
                        canManage = state.isLeader,
                        busy = state.termsSaving,
                        onEdit = { onEdit(term) },
                        onDelete = { onDelete(term) },
                    )
                }
            }

            state.termFormError?.let { message ->
                Text(
                    text = message,
                    style = MiuixTheme.textStyles.body2,
                    color = ErrorRed,
                )
            }

            if (state.isLeader) {
                Button(
                    onClick = onCreate,
                    enabled = !state.termsSaving,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.dorm_term_add))
                }
            } else {
                Text(
                    text = stringResource(R.string.dorm_term_leader_only),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
private fun TermRow(
    term: TermDto,
    canManage: Boolean,
    busy: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(text = term.name, style = MiuixTheme.textStyles.body1)
            Text(
                text = "${TermValidation.parseDate(term.startDate) ?: term.startDate} ~ " +
                    (TermValidation.parseDate(term.endDate) ?: term.endDate),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        if (canManage) {
            TextButton(
                text = stringResource(R.string.dorm_term_edit),
                onClick = onEdit,
                enabled = !busy,
            )
            TextButton(
                text = stringResource(R.string.dorm_term_delete),
                onClick = onDelete,
                enabled = !busy,
                colors = ButtonDefaults.textButtonColors(
                    color = MiuixTheme.colorScheme.surfaceContainer,
                    textColor = ErrorRed,
                ),
            )
        }
    }
}

/**
 * 管理日志卡（P10，**只读**）：每行「时间 · 操作人 · 中文动作 · 详情」。
 *
 * 没有任何编辑/删除入口：服务端 append-only，客户端只展示。
 */
@Composable
private fun AuditCard(state: DormUiState) {
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                state.auditLoading && state.audit.isEmpty() -> Text(
                    text = stringResource(R.string.dorm_audit_loading),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )

                state.auditError != null && state.audit.isEmpty() -> Text(
                    text = stringResource(R.string.dorm_audit_error, state.auditError),
                    style = MiuixTheme.textStyles.body2,
                    color = ErrorRed,
                )

                state.audit.isEmpty() -> Text(
                    text = stringResource(R.string.dorm_audit_empty),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )

                else -> {
                    state.audit.forEachIndexed { index, event ->
                        if (index > 0) HorizontalDivider()
                        AuditRow(event = event)
                    }
                    if (state.auditHasMore) {
                        Text(
                            text = if (state.auditLoadingMore) {
                                stringResource(R.string.dorm_audit_loading_more)
                            } else {
                                stringResource(R.string.dorm_audit_more_hint)
                            },
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            state.auditError?.takeIf { state.audit.isNotEmpty() }?.let { message ->
                Text(
                    text = stringResource(R.string.dorm_audit_error, message),
                    style = MiuixTheme.textStyles.footnote2,
                    color = ErrorRed,
                )
            }
        }
    }
}

@Composable
private fun AuditRow(event: DormAuditEventDto) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Pill(
                text = auditTypeLabel(event.type),
                containerColor = MiuixTheme.colorScheme.secondaryContainer,
                contentColor = MiuixTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = event.actorName.ifBlank { stringResource(R.string.dorm_audit_unknown_actor) },
                style = MiuixTheme.textStyles.footnote1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                Text(
                    text = event.createdAt.take(16).replace('T', ' '),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        if (event.detail.isNotBlank()) {
            Text(
                text = event.detail,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

/** 事件类型 → 中文动作（`docs/api.md` §9）。 */
@Composable
private fun auditTypeLabel(type: String): String = when (type) {
    "dorm.created" -> stringResource(R.string.dorm_audit_type_created)
    "dorm.renamed" -> stringResource(R.string.dorm_audit_type_renamed)
    "dorm.leader_transferred" -> stringResource(R.string.dorm_audit_type_transferred)
    "dorm.member_removed" -> stringResource(R.string.dorm_audit_type_removed)
    "dorm.invite_ttl_changed" -> stringResource(R.string.dorm_audit_type_invite_ttl)
    "term.created" -> stringResource(R.string.dorm_audit_type_term_created)
    "term.updated" -> stringResource(R.string.dorm_audit_type_term_updated)
    "term.deleted" -> stringResource(R.string.dorm_audit_type_term_deleted)
    // 服务端将来加了新类型：原样显示 type，不至于空白
    else -> type
}

/**
 * 成员管理弹窗（只有宿舍长能看到）：设为宿舍长 / 移除成员。
 *
 * 两个动作都写清后果（转出后自己失去改账权、移除后对方不再属于本宿舍但历史账保留），
 * 避免误点；具体校验仍在服务端（3005 / 1001 / 3004）。
 */
@Composable
private fun MemberActionsDialog(
    nickname: String,
    transferring: Boolean,
    removing: Boolean,
    onDismiss: () -> Unit,
    onTransfer: () -> Unit,
    onRemove: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MiuixTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.dorm_member_manage_title, nickname),
                    style = MiuixTheme.textStyles.body1,
                )
                Text(
                    text = stringResource(R.string.dorm_member_manage_body),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Button(
                    onClick = onTransfer,
                    enabled = !transferring && !removing,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (transferring) {
                            stringResource(R.string.dorm_leader_transferring)
                        } else {
                            stringResource(R.string.dorm_leader_transfer)
                        },
                    )
                }
                Button(
                    onClick = onRemove,
                    enabled = !transferring && !removing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (removing) {
                            stringResource(R.string.dorm_member_removing)
                        } else {
                            stringResource(R.string.dorm_member_remove)
                        },
                    )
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

/** 改宿舍名弹窗：预填当前名字，保存交给服务端校验（1–20 字、仅宿舍长）。 */
@Composable
private fun RenameDormDialog(
    initial: String,
    saving: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by rememberSaveable(initial) { mutableStateOf(initial) }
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
                    text = stringResource(R.string.dorm_rename_title),
                    style = MiuixTheme.textStyles.body1,
                )
                TextField(
                    value = name,
                    onValueChange = { name = it.take(20) },
                    label = stringResource(R.string.dorm_name_label),
                    useLabelAsPlaceholder = true,
                    singleLine = true,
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
                        onClick = { onConfirm(name) },
                        enabled = !saving && name.isNotBlank(),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (saving) stringResource(R.string.profile_saving) else stringResource(R.string.action_save))
                    }
                }
            }
        }
    }
}

/**
 * 学期编辑弹窗（新增 / 修改共用）：两个模板只是「帮你填日期」，起止仍可手改。
 *
 * 校验规则与服务端共用 [TermValidation]。
 */
@Suppress("DEPRECATION")
@Composable
private fun TermDialog(
    initial: TermDto?,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String) -> Unit,
) {
    var name by rememberSaveable(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var startDate by rememberSaveable(initial?.id) { mutableStateOf(initial?.startDate.orEmpty()) }
    var endDate by rememberSaveable(initial?.id) { mutableStateOf(initial?.endDate.orEmpty()) }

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
                    text = if (initial == null) {
                        stringResource(R.string.dorm_term_add_title)
                    } else {
                        stringResource(R.string.dorm_term_edit_title)
                    },
                    style = MiuixTheme.textStyles.body1,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        text = stringResource(R.string.dorm_term_first),
                        onClick = {
                            val (start, end) = TermValidation.template(firstSemester = true)
                            startDate = start
                            endDate = end
                            if (name.isBlank()) name = "第一学期"
                        },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = stringResource(R.string.dorm_term_second),
                        onClick = {
                            val (start, end) = TermValidation.template(firstSemester = false)
                            startDate = start
                            endDate = end
                            if (name.isBlank()) name = "第二学期"
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                TextField(
                    value = name,
                    onValueChange = { name = it.take(20) },
                    label = stringResource(R.string.dorm_term_name_label),
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                )
                TextField(
                    value = startDate,
                    onValueChange = { startDate = it.take(10) },
                    label = stringResource(R.string.dorm_term_start_label),
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                )
                TextField(
                    value = endDate,
                    onValueChange = { endDate = it.take(10) },
                    label = stringResource(R.string.dorm_term_end_label),
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                )
                Text(
                    text = stringResource(R.string.dorm_term_date_hint),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                error?.let { message ->
                    Text(text = message, style = MiuixTheme.textStyles.body2, color = ErrorRed)
                }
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
                        onClick = { onConfirm(name, startDate, endDate) },
                        enabled = !saving,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = if (saving) {
                                stringResource(R.string.dorm_term_saving)
                            } else {
                                stringResource(R.string.dorm_term_save)
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 邀请码有效期弹窗：数字输入框 + 单位胶囊（分钟 / 小时 / 天 / 月 / 年 / 永久）。
 *
 * 「永久」时数量框禁用、提交 `ttlSeconds = null`；其余单位按 [InviteTtl] 换算并做 ≤ 10 年校验。
 */
@Suppress("DEPRECATION")
@Composable
private fun InviteTtlDialog(
    dorm: DormDto?,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (Long?) -> Unit,
) {
    var amountText by rememberSaveable { mutableStateOf("7") }
    var unit by rememberSaveable { mutableStateOf(InviteUnit.Day) }

    val ttlSeconds: Long? = if (unit == InviteUnit.Permanent) {
        null
    } else {
        InviteTtl.secondsOf(amountText.toLongOrNull() ?: 0L, unit.seconds)
    }
    val localError = if (unit == InviteUnit.Permanent) {
        null
    } else if (ttlSeconds == null) {
        stringResource(R.string.dorm_invite_ttl_invalid)
    } else {
        InviteTtl.errorOf(ttlSeconds)?.takeIf { it.isNotBlank() }
    }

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
                    text = stringResource(R.string.dorm_invite_ttl_title),
                    style = MiuixTheme.textStyles.body1,
                )
                Text(
                    text = stringResource(
                        R.string.dorm_invite_ttl_current,
                        inviteTtlText(InviteTtl.expiryOf(dorm?.inviteCodeExpiresAt)),
                    ),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                TextField(
                    value = amountText,
                    onValueChange = { raw -> amountText = raw.filter { it.isDigit() }.take(6) },
                    label = stringResource(R.string.dorm_invite_ttl_amount),
                    useLabelAsPlaceholder = true,
                    enabled = unit != InviteUnit.Permanent,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    InviteUnit.entries.forEach { candidate ->
                        UnitPill(
                            text = stringResource(candidate.labelRes),
                            selected = candidate == unit,
                            onClick = { unit = candidate },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.dorm_invite_ttl_hint),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                (localError ?: error)?.let { message ->
                    Text(text = message, style = MiuixTheme.textStyles.body2, color = ErrorRed)
                }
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
                        onClick = { onConfirm(ttlSeconds) },
                        enabled = !saving && localError == null,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = if (saving) {
                                stringResource(R.string.dorm_invite_ttl_saving)
                            } else {
                                stringResource(R.string.action_save)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 有效期单位：秒换算见 [InviteTtl]。 */
private enum class InviteUnit(val seconds: Long, val labelRes: Int) {
    Minute(InviteTtl.MINUTE_SECONDS, R.string.dorm_invite_unit_minute),
    Hour(InviteTtl.HOUR_SECONDS, R.string.dorm_invite_unit_hour),
    Day(InviteTtl.DAY_SECONDS, R.string.dorm_invite_unit_day),
    Month(InviteTtl.MONTH_SECONDS, R.string.dorm_invite_unit_month),
    Year(InviteTtl.YEAR_SECONDS, R.string.dorm_invite_unit_year),
    Permanent(0L, R.string.dorm_invite_unit_permanent),
}

@Composable
private fun UnitPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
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
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote2,
            maxLines = 1,
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
        )
    }
}

/** 通用二次确认弹窗（删除学期等）。 */
@Composable
private fun ConfirmDialog(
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
                Text(text = title, style = MiuixTheme.textStyles.body1)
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

private fun copyInviteCode(context: Context, inviteCode: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("CoNest 邀请码", inviteCode))
}

/** 距底部多远开始加载下一页管理日志（像素；约一张卡片的高度）。 */
private const val AUTO_LOAD_THRESHOLD_PX = 600
