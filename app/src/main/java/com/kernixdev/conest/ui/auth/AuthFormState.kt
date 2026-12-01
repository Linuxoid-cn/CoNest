package com.kernixdev.conest.ui.auth

import androidx.annotation.StringRes

/** 认证页的两种形态。 */
enum class AuthMode {
    Login,
    Register,
}

/**
 * 认证表单的完整状态（单一 StateFlow，避免多个可变状态互相打架）。
 *
 * 关于 `errorRes` / `hintRes`：表单里的本地校验提示也要跟随语言，
 * 所以 ViewModel 只存**字符串资源 id**，等到 Compose 渲染时才按当前语言解析
 * （`error` / `hint` 留给服务端返回的原文）。
 */
data class AuthFormState(
    val mode: AuthMode = AuthMode.Login,
    val email: String = "",
    val password: String = "",
    /** P18：注册时的第二遍密码（登录态不显示、也不参与校验）。 */
    val passwordConfirm: String = "",
    val code: String = "",
    val nickname: String = "",
    val passwordVisible: Boolean = false,
    val submitting: Boolean = false,
    val error: String? = null,
    val hint: String? = null,
    @param:StringRes val errorRes: Int? = null,
    @param:StringRes val hintRes: Int? = null,
    /** `hintRes` 带占位符时的参数（例如 Mock 固定验证码）。 */
    val hintArg: String? = null,
    val countdown: Int = 0,
    /** 服务端返回 1010：本次登录还要求邮箱验证码。 */
    val needCode: Boolean = false,
) {
    val canSendCode: Boolean get() = countdown == 0 && !submitting

    /** 两次密码是否一致（登录态恒为 true，不参与判断）。 */
    val passwordsMatch: Boolean
        get() = mode != AuthMode.Register || passwordConfirm.isEmpty() || password == passwordConfirm
}
