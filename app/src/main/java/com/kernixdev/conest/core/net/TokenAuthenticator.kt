package com.kernixdev.conest.core.net

import com.kernixdev.conest.core.net.dto.RefreshRequest
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * 401 时自动用 refreshToken 换新会话，并重放原请求（只重试一次，避免死循环）。
 *
 * 刷新走的是不带本拦截器的 [AuthApi] 实例，所以不会递归触发鉴权。
 * 刷新失败 → 清空本地会话（上层 [com.kernixdev.conest.data.repository.AuthRepository]
 * 观察到令牌清空后会把界面切回登录页）。
 */
class TokenAuthenticator(
    private val tokenStore: TokenStore,
    private val authApi: AuthApi,
) : Authenticator {

    override fun authenticate(route: Route?, response: Response): Request? {
        // 请求本来就没带令牌（登录/注册/验证码）→ 不处理
        if (response.request.headers["Authorization"].isNullOrBlank()) return null
        // 已经重试过 1 次仍然 401 → 放弃，避免无限循环
        if (responseCount(response) >= 2) return null

        val refreshToken = tokenStore.current?.refreshToken ?: return null

        return when (val result = runBlocking { apiCall { authApi.refresh(RefreshRequest(refreshToken)) } }) {
            is ApiResult.Success -> {
                val session = result.data
                if (session.accessToken.isBlank() || session.refreshToken.isBlank()) {
                    runBlocking { tokenStore.clear() }
                    null
                } else {
                    runBlocking { tokenStore.save(session.toAuthTokens()) }
                    response.request.newBuilder()
                        .header("Authorization", "Bearer ${session.accessToken}")
                        .build()
                }
            }

            is ApiResult.Failure -> {
                runBlocking { tokenStore.clear() }
                null
            }
        }
    }

    private fun responseCount(response: Response): Int {
        var current: Response? = response
        var count = 0
        while (current != null) {
            count++
            current = current.priorResponse
        }
        return count
    }
}
