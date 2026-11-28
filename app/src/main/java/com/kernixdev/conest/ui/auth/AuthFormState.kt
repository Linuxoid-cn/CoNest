package com.kernixdev.conest.ui.auth

/** 认证页的两种形态。 */
enum class AuthMode {
    Login,
    Register,
}

/** 认证表单的完整状态（单一 StateFlow，避免多个可变状态互相打架）。 */
data class AuthFormState(
    val mode: AuthMode = AuthMode.Login,
    val email: String = "",
    val password: String = "",
    val code: String = "",
    val nickname: String = "",
    val passwordVisible: Boolean = false,
    val submitting: Boolean = false,
    val error: String? = null,
    val hint: String? = null,
    val countdown: Int = 0,
    /** 服务端返回 1010：本次登录还要求邮箱验证码。 */
    val needCode: Boolean = false,
) {
    val canSendCode: Boolean get() = countdown == 0 && !submitting
}
