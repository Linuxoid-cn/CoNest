package com.kernixdev.conest.core.net

import com.kernixdev.conest.BuildConfig
import com.kernixdev.conest.core.config.AppConfig
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

/**
 * OkHttp / Retrofit 的唯一装配点。
 *
 * 两个客户端：
 * - [createAuthClient]：认证接口用，**不带** Authorization 与 401 重试（避免刷新时递归）。
 * - [createApiClient]：业务接口用，带 [AuthInterceptor] + [TokenAuthenticator]。
 *
 * 业务层只拿 [ConestApi] / [AuthApi]，不直接接触 OkHttp。
 */
object NetworkModule {

    private const val HEADER_CLIENT = "CoNest-Android/${BuildConfig.VERSION_NAME}"

    private fun baseBuilder(): OkHttpClient.Builder = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("Accept", "application/json")
                .header("X-Client", HEADER_CLIENT)
                .build()
            chain.proceed(request)
        }
        .apply {
            if (BuildConfig.DEBUG) {
                addInterceptor(
                    HttpLoggingInterceptor().apply {
                        level = HttpLoggingInterceptor.Level.BODY
                    },
                )
            }
        }

    /** 认证客户端：无令牌、无 401 自动刷新。 */
    fun createAuthClient(): OkHttpClient = baseBuilder().build()

    /** 业务客户端：附令牌 + 401 自动刷新。 */
    fun createApiClient(tokenStore: TokenStore, authApi: AuthApi): OkHttpClient = baseBuilder()
        .addInterceptor(AuthInterceptor(tokenStore))
        .authenticator(TokenAuthenticator(tokenStore, authApi))
        .build()

    private fun retrofit(baseUrl: String, client: OkHttpClient): Retrofit {
        require(baseUrl.endsWith("/")) { "接口基地址必须以 / 结尾：$baseUrl" }
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(JsonConverterFactory())
            .build()
    }

    fun createAuthApi(baseUrl: String = AppConfig.apiBaseUrl): AuthApi =
        retrofit(baseUrl, createAuthClient()).create(AuthApi::class.java)

    fun createApi(
        tokenStore: TokenStore,
        authApi: AuthApi,
        baseUrl: String = AppConfig.apiBaseUrl,
    ): ConestApi = retrofit(baseUrl, createApiClient(tokenStore, authApi)).create(ConestApi::class.java)
}
