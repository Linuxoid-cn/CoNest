package com.kernixdev.conest.ui.auth

import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kernixdev.conest.R
import com.kernixdev.conest.ui.theme.AppTheme
import com.kernixdev.conest.ui.theme.ErrorRed
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val ErrorColor = ErrorRed

/**
 * 登录 / 注册页（P1）。
 *
 * 一页两态：`AuthMode.Login` 与 `AuthMode.Register`，切换不跳路由；
 * 登录成功后由根路由（`AppRoot`）根据会话状态自动进入主界面。
 *
 * 关于 `@Suppress("DEPRECATION")`：Miuix 目前只提供基于 `VisualTransformation` 的
 * TextField 重载来支持密码遮罩（新 API 走 `OutputTransformation` / SecureTextField，
 * 但 Miuix 还没暴露对应入口）。等库升级后一起迁移，行为不受影响。
 */
@Suppress("DEPRECATION")
@Composable
fun AuthScreen(viewModel: AuthViewModel = viewModel(factory = AuthViewModel.Factory)) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = stringResource(
                    if (state.mode == AuthMode.Register) R.string.auth_register_title
                    else R.string.auth_login_title,
                ),
            )
        },
        content = { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = paddingValues.calculateTopPadding())
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(
                        if (state.mode == AuthMode.Register) R.string.auth_subtitle_register
                        else R.string.auth_subtitle_login,
                    ),
                )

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
                        )
                    },
                )

                if (state.mode == AuthMode.Register) {
                    AuthTextField(
                        value = state.nickname,
                        onValueChange = viewModel::onNicknameChange,
                        label = stringResource(R.string.auth_nickname),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    )
                }

                state.error?.let { message ->
                    Text(text = message, color = ErrorColor)
                }
                state.hint?.let { message ->
                    Text(text = message, color = MiuixTheme.colorScheme.primary)
                }

                Button(
                    onClick = viewModel::submit,
                    enabled = !state.submitting,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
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
