package com.kernixdev.conest.core.net

import com.kernixdev.conest.core.net.dto.AuthSessionDto
import com.kernixdev.conest.core.net.dto.EmailCodeDto
import com.kernixdev.conest.core.net.dto.EmailCodeRequest
import com.kernixdev.conest.core.net.dto.LoginRequest
import com.kernixdev.conest.core.net.dto.RefreshRequest
import com.kernixdev.conest.core.net.dto.RegisterRequest
import retrofit2.http.Body
import retrofit2.http.POST

/**
 * 认证相关接口（不需要 Bearer，所以单独一份 Retrofit 实例，避免刷新时递归触发鉴权）。
 * 契约见 `docs/api.md` §2。
 */
interface AuthApi {

    /** 发送邮箱验证码。Mock 阶段固定返回 `123456`。 */
    @POST("auth/email/code")
    suspend fun sendEmailCode(@Body body: EmailCodeRequest): ApiEnvelope<EmailCodeDto>

    /** 注册：邮箱 + 密码 + 验证码 + 昵称，成功即返回会话（自动登录）。 */
    @POST("auth/register")
    suspend fun register(@Body body: RegisterRequest): ApiEnvelope<AuthSessionDto>

    /** 登录：邮箱 + 密码；服务端要求验证码时返回 `code = 1010`。 */
    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): ApiEnvelope<AuthSessionDto>

    /** 用 refreshToken 换新会话（服务端轮换 refreshToken）。 */
    @POST("auth/refresh")
    suspend fun refresh(@Body body: RefreshRequest): ApiEnvelope<AuthSessionDto>

    /** 登出：吊销当前设备的 refreshToken（`data` 为 null）。 */
    @POST("auth/logout")
    suspend fun logout(): ApiEnvelope<Unit>
}
