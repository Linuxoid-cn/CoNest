package com.kernixdev.conest.core.net.dto

import kotlinx.serialization.Serializable

/** `POST /auth/email/code` 请求。`purpose`: register | login | reset。 */
@Serializable
data class EmailCodeRequest(
    val email: String,
    val purpose: String,
)

/** `POST /auth/email/code` 响应：冷却秒数（前端据此起倒计时）。 */
@Serializable
data class EmailCodeDto(
    val cooldownSeconds: Long = 60,
)

/** `POST /auth/register` 请求。Mock 阶段 `code` 固定 `123456`。 */
@Serializable
data class RegisterRequest(
    val email: String,
    val password: String,
    val code: String,
    val nickname: String,
)

/** `POST /auth/login` 请求。`code` 为空表示不额外提交邮箱验证码。 */
@Serializable
data class LoginRequest(
    val email: String,
    val password: String,
    val code: String = "",
)

/** `POST /auth/refresh` 请求。 */
@Serializable
data class RefreshRequest(
    val refreshToken: String,
)

/** 注册 / 登录 / 刷新的统一会话响应。 */
@Serializable
data class AuthSessionDto(
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresIn: Long = 0,
    val user: MeDto? = null,
)
