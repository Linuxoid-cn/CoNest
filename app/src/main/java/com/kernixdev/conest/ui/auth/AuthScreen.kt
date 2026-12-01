package com.kernixdev.conest.ui.auth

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kernixdev.conest.R
import com.kernixdev.conest.core.i18n.AppPrefs
import com.kernixdev.conest.ui.common.LanguagePickerDialog
import com.kernixdev.conest.ui.common.LanguageSwitcherButton
import com.kernixdev.conest.ui.common.switchLanguage
import com.kernixdev.conest.ui.theme.AmbientBackdrop
import com.kernixdev.conest.ui.theme.AppTheme
import com.kernixdev.conest.ui.theme.ErrorRed
import com.kernixdev.conest.ui.common.AppCard
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val ErrorColor = ErrorRed

/**
 * 登录 / 注册页（P1，P8 视觉重整）。
 *
 * 一页两态：`AuthMode.Login` 与 `AuthMode.Register`，切换不跳路由；
 * 登录成功后由根路由（`AppRoot`）根据会话状态自动进入主界面。
 *
 * 视觉：品牌标题 → 一句说明 → 卡片里的输入 → 主按钮 → 底部切换。
 * 关于 `@Suppress("DEPRECATION")`：Miuix 目前只提供基于 `VisualTransformation` 的
 * TextField 重载来支持密码遮罩（新 API 走 `OutputTransformation` / SecureTextField，
 * 但 Miuix 还没暴露对应入口）。等库升级后一起迁移，行为不受影响。
 */
@Suppress("DEPRECATION")
@Composable
fun AuthScreen(viewModel: AuthViewModel = viewModel(factory = AuthViewModel.Factory)) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // P18.1：登录前也要能换语言（设置页要登录后才能进，所以这里单独给一个入口）
    val context = LocalContext.current
    val language = remember { AppPrefs.language(context) }
    var showLanguagePicker by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        AmbientBackdrop()
        Scaffold(
            containerColor = Color.Transparent,
            content = { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = paddingValues.calculateTopPadding())
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 右上角的语言胶囊：一眼能看见，不用先注册
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    LanguageSwitcherButton(
                        language = language,
                        onClick = { showLanguagePicker = true },
                    )
                }

                // 品牌：小圆标 + 名称 + 一句说明
                Surface(
                    shape = CircleShape,
                    color = MiuixTheme.colorScheme.primaryContainer,
                    contentColor = MiuixTheme.colorScheme.onPrimaryContainer,
                    shadowElevation = 0.dp,
                ) {
                    Box(
                        modifier = Modifier.size(52.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "C",
                            style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.app_name),
                    style = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.SemiBold),
                )
                Text(
                    text = stringResource(
                        if (state.mode == AuthMode.Register) R.string.auth_subtitle_register
                        else R.string.auth_subtitle_login,
                    ),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )

                Spacer(modifier = Modifier.height(6.dp))

                // 输入区
                AppCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AuthTextField(
                            value = state.email,
                            onValueChange = viewModel::onEmailChange,
                            label = stringResource(R.string.auth_email),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next,
                            ),
                        )

                        if (state.mode == AuthMode.Register || state.needCode) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AuthTextField(
                                    value = state.code,
                                    onValueChange = viewModel::onCodeChange,
                                    label = stringResource(R.string.auth_code),
                                    modifier = Modifier.weight(1f),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.NumberPassword,
                                        imeAction = ImeAction.Next,
                                    ),
                                )
                                TextButton(
                                    text = if (state.countdown > 0) {
                                        stringResource(R.string.auth_send_code_countdown, state.countdown)
                                    } else {
                                        stringResource(R.string.auth_send_code)
                                    },
                                    onClick = viewModel::sendCode,
                                    enabled = state.canSendCode,
                                )
                            }
                        }

                        AuthTextField(
                            value = state.password,
                            onValueChange = viewModel::onPasswordChange,
                            label = stringResource(R.string.auth_password),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = if (state.mode == AuthMode.Register) ImeAction.Next else ImeAction.Done,
                            ),
                            visualTransformation = if (state.passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailing = {
                                Text(
                                    text = stringResource(
                                        if (state.passwordVisible) R.string.auth_hide_password
                                        else R.string.auth_show_password,
                                    ),
                                    modifier = Modifier
                                        .clickable { viewModel.togglePasswordVisible() }
                                        .padding(horizontal = 4.dp),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.primary,
                                )
                            },
                        )

                        if (state.mode == AuthMode.Register) {
                            // P18：第二遍密码。输入过程中就实时比对，不一致直接红字提示
                            AuthTextField(
                                value = state.passwordConfirm,
                                onValueChange = viewModel::onPasswordConfirmChange,
                                label = stringResource(R.string.auth_password_confirm),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    imeAction = ImeAction.Next,
                                ),
                                visualTransformation = if (state.passwordVisible) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailing = {
                                    val mismatch = state.passwordConfirm.isNotEmpty() &&
                                        state.password != state.passwordConfirm
                                    if (mismatch) {
                                        Text(
                                            text = "✕",
                                            modifier = Modifier.padding(horizontal = 4.dp),
                                            style = MiuixTheme.textStyles.body2,
                                            color = ErrorColor,
                                        )
                                    }
                                },
                            )
                            if (state.passwordConfirm.isNotEmpty() &&
                                state.password != state.passwordConfirm
                            ) {
                                Text(
                                    text = stringResource(R.string.auth_password_mismatch),
                                    modifier = Modifier.padding(horizontal = 2.dp),
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = ErrorColor,
                                )
                            }
                        }

                        if (state.mode == AuthMode.Register) {
                            AuthTextField(
                                value = state.nickname,
                                onValueChange = viewModel::onNicknameChange,
                                label = stringResource(R.string.auth_nickname),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            )
                        }
                    }
                }

                // 本地校验提示走资源 id（跟随语言），服务端错误直接用原文
                val errorText = state.error
                    ?: state.errorRes?.let { res -> stringResource(res) }
                val hintText = state.hint
                    ?: state.hintRes?.let { res ->
                        state.hintArg?.let { arg -> stringResource(res, arg) } ?: stringResource(res)
                    }

                errorText?.let { message ->
                    Text(
                        text = message,
                        style = MiuixTheme.textStyles.body2,
                        color = ErrorColor,
                    )
                }
                hintText?.let { message ->
                    Text(
                        text = message,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.primary,
                    )
                }

                Button(
                    onClick = viewModel::submit,
                    // 注册时两遍密码不一致就先别让它提交
                    enabled = !state.submitting && state.passwordsMatch,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Text(
                        text = if (state.submitting) {
                            stringResource(R.string.auth_submitting)
                        } else {
                            stringResource(
                                if (state.mode == AuthMode.Register) R.string.auth_register_action
                                else R.string.auth_login_action,
                            )
                        },
                    )
                }

                TextButton(
                    text = stringResource(
                        if (state.mode == AuthMode.Register) R.string.auth_switch_to_login
                        else R.string.auth_switch_to_register,
                    ),
                    onClick = {
                        viewModel.switchMode(
                            if (state.mode == AuthMode.Register) AuthMode.Login else AuthMode.Register,
                        )
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
        },
        )
    }

    if (showLanguagePicker) {
        LanguagePickerDialog(
            language = language,
            onPick = { picked ->
                showLanguagePicker = false
                // 落盘 + 重建：登录页会按新语言重画，已输入的邮箱/密码由 ViewModel 保留
                switchLanguage(context, picked)
            },
            onDismiss = { showLanguagePicker = false },
        )
    }
}

/** Miuix TextField 的统一形态：单行、占位式 label、可选尾部图标。 */
@Suppress("DEPRECATION")
@Composable
private fun AuthTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = label,
        useLabelAsPlaceholder = true,
        singleLine = true,
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        trailingIcon = trailing,
    )
}

@Preview
@Composable
private fun AuthScreenPreview() {
    AppTheme {
        AuthScreen()
    }
}
