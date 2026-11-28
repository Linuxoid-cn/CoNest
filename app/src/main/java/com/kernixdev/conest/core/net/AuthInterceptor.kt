package com.kernixdev.conest.core.net

import okhttp3.Interceptor
import okhttp3.Response

/**
 * 给业务请求附加 `Authorization: Bearer <accessToken>`。
 * 没有登录态时不加头（登录/注册本身不需要令牌）。
 */
class AuthInterceptor(private val tokenStore: TokenStore) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val token = tokenStore.current?.accessToken
        val request = if (token.isNullOrBlank()) {
            chain.request()
        } else {
            chain.request().newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        }
        return chain.proceed(request)
    }
}
