package com.kernixdev.conest.ui.auth

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kernixdev.conest.R
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.core.config.AppConfig
import com.kernixdev.conest.core.net.ApiError
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.validation.AuthValidation
import com.kernixdev.conest.data.repository.AuthRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 登录 / 注册表单的 ViewModel。
 *
 * 职责：本地校验（与 Mock 用同一套 [AuthValidation]）→ 调 [AuthRepository] → 把中文错误回填到表单。
 * 登录成功不需要这里跳转：会话状态变了，根路由自动切主界面。
 */
class AuthViewModel(private val authRepository: AuthRepository) : ViewModel() {

    private val _state = MutableStateFlow(AuthFormState())
    val state: StateFlow<AuthFormState> = _state.asStateFlow()

    private var countdownJob: Job? = null

    fun onEmailChange(value: String) = _state.update { it.copy(email = value, error = null) }

    fun onPasswordChange(value: String) = _state.update { it.copy(password = value, error = null, errorRes = null) }

    /** P18：注册时的「确认密码」。 */
    fun onPasswordConfirmChange(value: String) =
        _state.update { it.copy(passwordConfirm = value, error = null, errorRes = null) }

    fun onCodeChange(value: String) = _state.update { it.copy(code = value.filter(Char::isDigit).take(6), error = null) }

    fun onNicknameChange(value: String) = _state.update { it.copy(nickname = value, error = null) }

    fun togglePasswordVisible() = _state.update { it.copy(passwordVisible = !it.passwordVisible) }

    fun switchMode(mode: AuthMode) {
        if (_state.value.mode == mode) return
        _state.update {
            it.copy(mode = mode, error = null, hint = null, errorRes = null, hintRes = null, hintArg = null)
        }
    }

    fun sendCode() {
        val snapshot = _state.value
        if (!snapshot.canSendCode) return
        AuthValidation.emailError(snapshot.email)?.let { message ->
            _state.update { it.copy(error = message) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(error = null, hint = null, errorRes = null, hintRes = null, hintArg = null) }
            val purpose = if (snapshot.mode == AuthMode.Register) "register" else "login"
            when (val result = authRepository.requestEmailCode(snapshot.email, purpose)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(
                            hint = null,
                            hintRes = if (AppConfig.useMockApi) {
                                R.string.auth_hint_code_sent_mock
                            } else {
                                R.string.auth_hint_code_sent
                            },
                            hintArg = if (AppConfig.useMockApi) AppConfig.MOCK_EMAIL_CODE else null,
                        )
                    }
                    startCountdown(result.data.toInt())
                }

                is ApiResult.Failure -> _state.update { it.copy(error = result.error.message) }
            }
        }
    }

    fun submit() {
        val snapshot = _state.value
        if (snapshot.submitting) return

        // 本地校验：错误优先级与表单顺序一致
        AuthValidation.emailError(snapshot.email)?.let { return fail(it) }
        if (snapshot.mode == AuthMode.Register) {
            AuthValidation.codeError(snapshot.code)?.let { return fail(it) }
            AuthValidation.nicknameError(snapshot.nickname)?.let { return fail(it) }
            // P18：两遍密码必须一致（界面里也会实时提示，这里兜一道）
            if (snapshot.password != snapshot.passwordConfirm) {
                return failRes(R.string.auth_password_mismatch)
            }
        }
        if (snapshot.needCode && snapshot.code.isBlank()) return failRes(R.string.auth_need_code)
        AuthValidation.passwordError(snapshot.password)?.let { return fail(it) }

        viewModelScope.launch {
            _state.update { it.copy(submitting = true, error = null, hint = null, errorRes = null) }
            val result = if (snapshot.mode == AuthMode.Register) {
                authRepository.register(
                    email = snapshot.email,
                    password = snapshot.password,
                    code = snapshot.code,
                    nickname = snapshot.nickname,
                )
            } else {
                authRepository.login(
                    email = snapshot.email,
                    password = snapshot.password,
                    code = snapshot.code,
                )
            }

            when (result) {
                is ApiResult.Success -> _state.update {
                    // 成功即离开本页，顺手清掉密码/验证码，避免下次登出回来还留着
                    it.copy(submitting = false, password = "", passwordConfirm = "", code = "", hint = null)
                }

                is ApiResult.Failure -> {
                    val businessCode = (result.error as? ApiError.Business)?.code
                    _state.update {
                        it.copy(
                            submitting = false,
                            error = result.error.message,
                            needCode = businessCode == CODE_NEED_EMAIL_CODE || it.needCode,
                        )
                    }
                }
            }
        }
    }

    private fun fail(message: String) {
        _state.update { it.copy(error = message, errorRes = null) }
    }

    /** 本地校验失败，提示走资源 id（跟随语言）。 */
    private fun failRes(@StringRes res: Int) {
        _state.update { it.copy(error = null, errorRes = res) }
    }

    private fun startCountdown(seconds: Int) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            for (remaining in seconds downTo 1) {
                _state.update { it.copy(countdown = remaining) }
                delay(1_000)
            }
            _state.update { it.copy(countdown = 0) }
        }
    }

    override fun onCleared() {
        countdownJob?.cancel()
        super.onCleared()
    }

    companion object {
        /** `docs/api.md` §1.1：1010 = 服务端要求邮箱验证码。 */
        private const val CODE_NEED_EMAIL_CODE = 1010

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { AuthViewModel(AppGraph.authRepository) }
        }
    }
}
