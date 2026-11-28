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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kernixdev.conest.R
import com.kernixdev.conest.core.net.dto.DormMemberDto
import com.kernixdev.conest.core.validation.TermValidation
import com.kernixdev.conest.ui.common.AvatarBadge
import com.kernixdev.conest.ui.common.StatusEmptyCard
import com.kernixdev.conest.ui.theme.ErrorRed
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 宿舍信息页（P3/P4/P6）：宿舍名、成员数、邀请码（可复制）、成员列表、学期配置。
 *
 * 成员列表进页即拉，之后由实时通道推送（`member.joined` / `member.updated`）静默刷新；
 * 学期区间（`GET/PUT /dorms/current/term`）是统计 `period=term` 的依据，P6 起可在这里设置。
 */
@Composable
fun DormDetailScreen(
    state: DormUiState,
    onBack: () -> Unit,
    onSaveTerm: (String, String, String) -> Unit,
) {
    val context = LocalContext.current
    val dorm = state.dorm
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(2_500)
            copied = false
        }
    }

    Scaffold(
        topBar = { SmallTopAppBar(title = stringResource(R.string.dorm_detail_title)) },
        content = { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = paddingValues.calculateTopPadding())
                    .verticalScroll(rememberScrollState())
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

                Card {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(text = dorm.name)
                        Text(
                            text = stringResource(R.string.dorm_member_count, dorm.memberCount),
                        )
                    }
                }

                Card {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(stringResource(R.string.dorm_invite_label))
                        Text(
                            text = dorm.inviteCode,
                            style = TextStyle(
                                fontSize = 32.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 6.sp,
                            ),
                        )
                        Text(stringResource(R.string.dorm_invite_hint))
                        Button(
                            onClick = {
                                copyInviteCode(context, dorm.inviteCode)
                                copied = true
                            },
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.dorm_copy_invite))
                        }
                        if (copied) {
                            Text(
                                text = stringResource(R.string.dorm_copied),
                                color = MiuixTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                MembersCard(state = state)
                TermCard(state = state, onSave = onSaveTerm)

                TextButton(
                    text = stringResource(R.string.dorm_back_home),
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    )
}

/** 成员列表（P4）：进页拉取 + 实时静默刷新。 */
@Composable
private fun MembersCard(state: DormUiState) {
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.dorm_members_title))

            when {
                state.membersLoading && state.members.isEmpty() -> {
                    Text(stringResource(R.string.dorm_members_loading))
                }

                state.membersError != null && state.members.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.dorm_members_error, state.membersError),
                        color = ErrorRed,
                    )
                }

                state.members.isEmpty() -> {
                    Text(stringResource(R.string.dorm_members_empty))
                }

                else -> {
                    state.members.forEach { member ->
                        MemberRow(member)
                    }
                }
            }

            Text(stringResource(R.string.dorm_members_realtime))
        }
    }
}

@Composable
private fun MemberRow(member: DormMemberDto) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarBadge(
            nickname = member.nickname,
            avatarUrl = member.avatarUrl,
            size = 38.dp,
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = member.nickname)
            // ISO-8601 → 只显示日期部分，完整时间在 P6 的详情里再展开
            Text(text = member.joinedAt.take(10))
        }
    }
}

/**
 * 学期配置（P6）：统计里 `period=term` 的区间来源。
 *
 * 两个学期模板只是「帮你填日期」，起止仍可手改；校验规则与服务端共用 [TermValidation]。
 */
@Suppress("DEPRECATION")
@Composable
private fun TermCard(state: DormUiState, onSave: (String, String, String) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var startDate by rememberSaveable { mutableStateOf("") }
    var endDate by rememberSaveable { mutableStateOf("") }

    // 拉到配置（或保存成功后）就用服务端值覆盖表单并收起编辑态：
    // 保存成功时 `state.term` 会换成新值，表单自动关闭；页面首次进入同理。
    LaunchedEffect(state.term) {
        val term = state.term
        if (term != null && term.configured) {
            name = term.name
            startDate = term.startDate
            endDate = term.endDate
            editing = false
        }
    }

    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.dorm_term_title))

            when {
                state.termLoading && state.term == null -> {
                    Text(stringResource(R.string.dorm_term_loading))
                }

                state.termError != null && state.term == null -> {
                    Text(
                        text = stringResource(R.string.dorm_term_error, state.termError),
                        color = ErrorRed,
                    )
                }

                editing -> {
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
                    Text(stringResource(R.string.dorm_term_date_hint))

                    state.termFormError?.let { message ->
                        Text(text = message, color = ErrorRed)
                    }

                    Button(
                        onClick = { onSave(name, startDate, endDate) },
                        enabled = !state.termSaving,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (state.termSaving) {
                                stringResource(R.string.dorm_term_saving)
                            } else {
                                stringResource(R.string.dorm_term_save)
                            },
                        )
                    }
                    TextButton(
                        text = stringResource(R.string.action_cancel),
                        onClick = { editing = false },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                else -> {
                    val term = state.term
                    if (term != null && term.configured) {
                        Text(
                            text = stringResource(
                                R.string.dorm_term_current,
                                term.name,
                                term.startDate,
                                term.endDate,
                            ),
                        )
                    } else {
                        Text(stringResource(R.string.dorm_term_unset))
                    }
                    Button(
                        onClick = { editing = true },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.dorm_term_set))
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
