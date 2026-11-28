package com.kernixdev.conest.ui.dorm

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kernixdev.conest.R
import com.kernixdev.conest.ui.common.RemovedNoticeCard
import com.kernixdev.conest.ui.common.SectionLabel
import com.kernixdev.conest.ui.theme.ErrorRed
import com.kernixdev.conest.ui.common.AppCard
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 创建 / 加入宿舍（P3，P8 视觉重整）：一屏两块，创建在上、加入在下。
 *
 * 一个用户只能属于一个宿舍，所以两个操作成功后都会直接进宿舍详情。
 */
@Suppress("DEPRECATION")
@Composable
fun DormSetupScreen(
    state: DormUiState,
    onBack: () -> Unit,
    onCreate: (String) -> Unit,
    onJoin: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    // 被移出提示卡的两个按钮把焦点送到对应输入框（表单就在同一屏）
    val nameFocus = remember { FocusRequester() }
    val codeFocus = remember { FocusRequester() }

    Scaffold(containerColor = Color.Transparent,
        topBar = {
            SmallTopAppBar(color = Color.Transparent, 
                title = stringResource(R.string.dorm_setup_title),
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
                Text(
                    text = stringResource(R.string.dorm_setup_hint),
                    modifier = Modifier.padding(horizontal = 4.dp),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )

                // 被移出宿舍：空态上方先解释「为什么突然没有宿舍了」，再给创建/加入两个出口
                if (state.showRemovedNotice) {
                    RemovedNoticeCard(
                        removed = state.removed.first(),
                        onRecreate = { runCatching { nameFocus.requestFocus() } },
                        onJoin = { runCatching { codeFocus.requestFocus() } },
                    )
                }

                AppCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SectionLabel(stringResource(R.string.dorm_create_title))
                        TextField(
                            value = name,
                            onValueChange = { name = it.take(20) },
                            modifier = Modifier.focusRequester(nameFocus),
                            label = stringResource(R.string.dorm_name_label),
                            useLabelAsPlaceholder = true,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Done,
                            ),
                        )
                        Button(
                            onClick = { onCreate(name) },
                            enabled = !state.submitting,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = if (state.submitting) {
                                    stringResource(R.string.dorm_submitting)
                                } else {
                                    stringResource(R.string.dorm_create_action)
                                },
                            )
                        }
                    }
                }

                AppCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SectionLabel(stringResource(R.string.dorm_join_title))
                        TextField(
                            value = code,
                            onValueChange = { raw ->
                                code = raw.uppercase()
                                    .filter { it.isLetterOrDigit() }
                                    .take(6)
                            },
                            modifier = Modifier.focusRequester(codeFocus),
                            label = stringResource(R.string.dorm_invite_label),
                            useLabelAsPlaceholder = true,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                capitalization = KeyboardCapitalization.Characters,
                                imeAction = ImeAction.Done,
                            ),
                        )
                        Button(
                            onClick = { onJoin(code) },
                            enabled = !state.submitting,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = if (state.submitting) {
                                    stringResource(R.string.dorm_submitting)
                                } else {
                                    stringResource(R.string.dorm_join_action)
                                },
                            )
                        }
                    }
                }

                state.formError?.let { message ->
                    Text(
                        text = message,
                        modifier = Modifier.padding(horizontal = 4.dp),
                        style = MiuixTheme.textStyles.body2,
                        color = ErrorRed,
                    )
                }
            }
        },
    )
}
