package com.kernixdev.conest.core.validation

/**
 * 认证表单的校验规则（UI 与 Mock 数据源共用同一套，保证「前端拦下的」和「Mock 拒掉的」一致）。
 * 密码规则与 `docs/api.md` §2.2 一致：8–64 字符，至少 1 个字母 + 1 个数字。
 */
object AuthValidation {

    private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val CODE_REGEX = Regex("^\\d{6}$")

    fun isValidEmail(value: String): Boolean = EMAIL_REGEX.matches(value.trim())

    /** 返回 null 表示合法，否则返回可直接展示的中文错误。 */
    fun emailError(value: String): String? = when {
        value.isBlank() -> "请输入邮箱"
        !isValidEmail(value) -> "邮箱格式不正确"
        else -> null
    }

    fun passwordError(value: String): String? = when {
        value.isEmpty() -> "请输入密码"
        value.length < 8 -> "密码至少 8 位"
        value.length > 64 -> "密码最多 64 位"
        value.none { it.isLetter() } || value.none { it.isDigit() } -> "密码需同时包含字母和数字"
        else -> null
    }

    fun codeError(value: String): String? = when {
        value.isBlank() -> "请输入验证码"
        !CODE_REGEX.matches(value.trim()) -> "验证码为 6 位数字"
        else -> null
    }

    fun nicknameError(value: String): String? = when {
        value.isBlank() -> "请输入昵称"
        value.length > 20 -> "昵称最多 20 个字符"
        else -> null
    }
}
