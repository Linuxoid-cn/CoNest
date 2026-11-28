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
 * 认证：邮箱验证码由 [MailService] 真实签发（6 位、TTL、限流、尝试次数、全量日志），
 * 不再有「固定 123456」的 Mock 分支。
 *
 * 令牌仍然无状态（服务端不存会话表），用户表落盘（`profiles.json`），
 * 所以「注册 → 重启 → 登录」成立；`disabled = true` 的账号登录直接 `1004`。
 */
class AuthService(
    private val profiles: ProfileStore,
    private val tokens: TokenService,
    private val mail: MailService,
) {

    /**
     * `POST /auth/email/code`：由 [MailService] 负责冷却 / 日限流 / 模板渲染 / 发送 / 日志。
     *
     * `purpose` 由客户端传（`register` / `login` / `reset`），未知取值 → `1001`。
     */
    fun sendEmailCode(body: EmailCodeBody, ip: String, requestId: String): EmailCodeDto {
        val email = normalizeEmail(body.email)
        AuthRules.emailError(email)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        return mail.requestCode(email, body.purpose, ip, requestId)
    }

    /** `POST /auth/register`：邮箱已注册 `1002`，验证码错 `1003`。 */
    @Synchronized
    fun register(body: RegisterBody, ip: String, requestId: String): AuthSessionDto {
        val email = normalizeEmail(body.email)
        AuthRules.emailError(email)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        AuthRules.nicknameError(body.nickname)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        AuthRules.passwordError(body.password)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        if (profiles.byEmail(email) != null) {
            throw ApiException(ApiCodes.EMAIL_TAKEN, "该邮箱已注册，请直接登录")
        }
        val outcome = mail.verify(email, "register", body.code, ip, requestId)
        if (!outcome.ok) {
            throw ApiException(ApiCodes.BAD_CODE, outcome.message.ifBlank { "邮箱验证码错误或已过期" })
        }
        val user = profiles.create(email, body.nickname.trim(), body.password)
        return session(user)
    }

    /**
     * `POST /auth/login`。
     *
     * `error@conest.local` 固定返回 `1004`（客户端用它复现错误提示）；
     * 未注册邮箱 + 合法密码直接建号（联调便利，与 Mock 行为一致，README 已注明）；
     * 被后台禁用的账号 → `1004`（不暴露「已禁用」这个内部状态）。
     * 带了 `code` 就走一次邮箱验证码校验（二步验证）。
     */
    @Synchronized
    fun login(body: LoginBody, ip: String, requestId: String): AuthSessionDto {
        val email = normalizeEmail(body.email)
        AuthRules.emailError(email)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        if (body.password.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "请输入密码")
        if (email == ERROR_EMAIL) throw ApiException(ApiCodes.BAD_CREDENTIALS, "邮箱或密码错误")

        val existing = profiles.byEmail(email)
        if (existing?.disabled == true) throw ApiException(ApiCodes.BAD_CREDENTIALS, "邮箱或密码错误")

        if (body.code.isNotBlank()) {
            val outcome = mail.verify(email, "login", body.code, ip, requestId)
            if (!outcome.ok) {
                throw ApiException(ApiCodes.BAD_CODE, outcome.message.ifBlank { "邮箱验证码错误或已过期" })
            }
        }

        val user = when {
            existing == null -> profiles.create(email, email.substringBefore('@'), body.password)
            profiles.verifyPassword(existing, body.password) -> existing
            else -> throw ApiException(ApiCodes.BAD_CREDENTIALS, "邮箱或密码错误")
        }
        profiles.touchLogin(user.email)
        return session(profiles.byEmail(user.email) ?: user)
    }

    /** `POST /auth/refresh`：用 refreshToken 重新签发一对令牌（无状态，旧令牌到期自然失效）。 */
    @Synchronized
    fun refresh(body: RefreshBody): AuthSessionDto {
        val fromToken = tokens.parseRefresh(body.refreshToken)
            ?: throw ApiException(ApiCodes.TOKEN_INVALID, "登录状态已失效，请重新登录")
        val stored = profiles.byEmail(fromToken.email)
        if (stored?.disabled == true) throw ApiException(ApiCodes.TOKEN_INVALID, "登录状态已失效，请重新登录")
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
        /** 客户端用来复现「邮箱或密码错误」的邮箱。 */
        const val ERROR_EMAIL = "error@conest.local"
    }
}
