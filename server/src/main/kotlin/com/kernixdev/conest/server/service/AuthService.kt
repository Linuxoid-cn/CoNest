package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.auth.TokenService
import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.AuthSessionDto
import com.kernixdev.conest.server.http.EmailCodeBody
import com.kernixdev.conest.server.http.EmailCodeDto
import com.kernixdev.conest.server.http.LoginBody
import com.kernixdev.conest.server.http.RefreshBody
import com.kernixdev.conest.server.http.RegisterBody
import com.kernixdev.conest.server.store.ProfileStore
import com.kernixdev.conest.server.store.StoredUser
import com.kernixdev.conest.server.store.toMeDto
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 认证（Mock 级：不发真实邮件，验证码固定 [MOCK_EMAIL_CODE]）。
 *
 * 与客户端 Mock 的差异只有一处：用户表**落盘**（`profiles.json`），所以「注册 → 重启 → 登录」
 * 仍然成立；令牌仍然无状态（服务端不存会话表）。
 */
class AuthService(
    private val profiles: ProfileStore,
    private val tokens: TokenService,
) {

    /** 邮箱 → 上次发送验证码的时间戳（毫秒），用于 60s 冷却。 */
    private val lastCodeSentAt = mutableMapOf<String, Long>()

    /** `POST /auth/email/code`：60s 冷却，超频 `1006` 并带剩余秒数。 */
    @Synchronized
    fun sendEmailCode(rawEmail: String): EmailCodeDto {
        val email = normalizeEmail(rawEmail)
        AuthRules.emailError(email)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }

        val now = System.currentTimeMillis()
        val last = lastCodeSentAt[email]
        if (last != null) {
            val remainingMillis = CODE_COOLDOWN_MILLIS - (now - last)
            if (remainingMillis > 0) {
                val seconds = (remainingMillis + 999) / 1000
                throw ApiException(
                    code = ApiCodes.TOO_FREQUENT,
                    message = "验证码发送过于频繁，请 $seconds 秒后再试",
                    data = buildJsonObject { put("cooldownSeconds", seconds) },
                )
            }
        }
        lastCodeSentAt[email] = now
        return EmailCodeDto(COOLDOWN_SECONDS)
    }

    /** `POST /auth/register`：邮箱已注册 `1002`，验证码错 `1003`。 */
    @Synchronized
    fun register(body: RegisterBody): AuthSessionDto {
        val email = normalizeEmail(body.email)
        AuthRules.emailError(email)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        AuthRules.nicknameError(body.nickname)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        AuthRules.passwordError(body.password)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        if (body.code.trim() != MOCK_EMAIL_CODE) {
            throw ApiException(ApiCodes.BAD_CODE, "邮箱验证码错误或已过期")
        }
        if (profiles.byEmail(email) != null) {
            throw ApiException(ApiCodes.EMAIL_TAKEN, "该邮箱已注册，请直接登录")
        }
        val user = profiles.create(email, body.nickname.trim(), body.password)
        return session(user)
    }

    /**
     * `POST /auth/login`。
     *
     * `error@conest.local` 固定返回 `1004`（客户端用它复现错误提示）；
     * 未注册邮箱 + 合法密码直接建号（联调便利，与 Mock 行为一致，README 已注明）。
     */
    @Synchronized
    fun login(body: LoginBody): AuthSessionDto {
        val email = normalizeEmail(body.email)
        AuthRules.emailError(email)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        if (body.password.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "请输入密码")
        if (body.code.isNotBlank() && body.code.trim() != MOCK_EMAIL_CODE) {
            throw ApiException(ApiCodes.BAD_CODE, "邮箱验证码错误或已过期")
        }
        if (email == ERROR_EMAIL) throw ApiException(ApiCodes.BAD_CREDENTIALS, "邮箱或密码错误")

        val existing = profiles.byEmail(email)
        val user = when {
            existing == null -> profiles.create(email, email.substringBefore('@'), body.password)
            profiles.verifyPassword(existing, body.password) -> existing
            else -> throw ApiException(ApiCodes.BAD_CREDENTIALS, "邮箱或密码错误")
        }
        return session(user)
    }

    /** `POST /auth/refresh`：用 refreshToken 重新签发一对令牌（无状态，旧令牌到期自然失效）。 */
    @Synchronized
    fun refresh(body: RefreshBody): AuthSessionDto {
        val fromToken = tokens.parseRefresh(body.refreshToken)
            ?: throw ApiException(ApiCodes.TOKEN_INVALID, "登录状态已失效，请重新登录")
        val stored = profiles.byEmail(fromToken.email)
        // 用户还在就以资料表为准（期间可能改过昵称/头像）
        val user = stored ?: StoredUser(
            id = fromToken.id,
            email = fromToken.email,
            nickname = fromToken.nickname,
            avatarUrl = fromToken.avatarUrl,
            school = fromToken.school,
        )
        return session(user)
    }

    /** `POST /auth/logout`：无状态令牌没有服务端会话可吊销，`data = null`。 */
    fun logout() = Unit

    // ------------------------------------------------------------------ 内部

    private fun session(user: StoredUser): AuthSessionDto {
        val me = user.toMeDto()
        return AuthSessionDto(
            accessToken = tokens.issueAccess(me),
            refreshToken = tokens.issueRefresh(me),
            expiresIn = tokens.expiresInSeconds,
            user = me,
        )
    }

    private fun normalizeEmail(raw: String): String = raw.trim().lowercase()

    private companion object {
        /** Mock 阶段固定验证码（客户端 `AppConfig.MOCK_EMAIL_CODE` 同值）。 */
        const val MOCK_EMAIL_CODE = "123456"

        /** 客户端用来复现「邮箱或密码错误」的邮箱。 */
        const val ERROR_EMAIL = "error@conest.local"

        const val COOLDOWN_SECONDS = 60L
        const val CODE_COOLDOWN_MILLIS = 60_000L
    }
}

/** 认证表单规则（与客户端 `AuthValidation` 同规则；那份在 `:app` 模块，服务端这边等价实现）。 */
private object AuthRules {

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
