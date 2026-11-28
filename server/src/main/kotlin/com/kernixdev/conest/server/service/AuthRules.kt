package com.kernixdev.conest.server.service

/**
 * 认证表单规则（与客户端 `AuthValidation` 同规则；那份在 `:app` 模块，服务端这边等价实现）。
 *
 * `AuthService`（注册/登录）与 `MailService`（发送验证码前先校验邮箱）共用这一份，
 * 避免「发送时说邮箱合法、注册时说不合法」。
 */
internal object AuthRules {

    private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun emailError(value: String): String? = when {
        value.isBlank() -> "请输入邮箱"
        !EMAIL_REGEX.matches(value) -> "邮箱格式不正确"
        else -> null
    }

    fun passwordError(value: String): String? = when {
        value.isEmpty() -> "请输入密码"
        value.length < 8 -> "密码至少 8 位"
        value.length > 64 -> "密码最多 64 位"
        value.none { it.isLetter() } || value.none { it.isDigit() } -> "密码需同时包含字母和数字"
        else -> null
    }

    fun nicknameError(value: String): String? = when {
        value.trim().isEmpty() -> "请输入昵称"
        value.trim().length > 20 -> "昵称最多 20 个字符"
        else -> null
    }
}
