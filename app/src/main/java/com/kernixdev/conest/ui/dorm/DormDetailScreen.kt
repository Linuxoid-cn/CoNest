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
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kernixdev.conest.R
import com.kernixdev.conest.core.net.dto.DormDto
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.delay

/**
 * 宿舍信息页（P3）：宿舍名、邀请码（可复制）、成员数。
 * 成员列表是 P4 的内容，这里只留一行说明。
 */
@Composable
fun DormDetailScreen(
    dorm: DormDto?,
    onPickSchool: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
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
                    Text(stringResource(R.string.dorm_empty_hint))
                    TextButton(
                        text = stringResource(R.string.dorm_back_home),
                        onClick = onBack,
                        modifier = Modifier.fillMaxWidth(),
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(R.string.dorm_school_label))
                                Text(
                                    text = dorm.school
                                        ?: stringResource(R.string.dorm_school_empty),
                                )
                            }
                            TextButton(
                                text = stringResource(R.string.dorm_school_pick),
                                onClick = onPickSchool,
                            )
                        }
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

                Text(stringResource(R.string.dorm_members_placeholder))

                TextButton(
                    text = stringResource(R.string.dorm_back_home),
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    )
}

private fun copyInviteCode(context: Context, inviteCode: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("CoNest 邀请码", inviteCode))
}
