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
 * - 公共请求头（Accept、客户端标识）统一在拦截器里加，后续 token 拦截器也挂这里。
 * - Debug 构建打开 BODY 级日志，Release 不打日志。
 * - 业务层只拿 [ConestApi]，不直接接触 OkHttp。
 */
object NetworkModule {

    fun createOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("Accept", "application/json")
                .header("X-Client", "CoNest-Android/${BuildConfig.VERSION_NAME}")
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
        .build()

    fun createRetrofit(
        baseUrl: String = AppConfig.apiBaseUrl,
        client: OkHttpClient = createOkHttpClient(),
    ): Retrofit {
        require(baseUrl.endsWith("/")) { "接口基地址必须以 / 结尾：$baseUrl" }
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(JsonConverterFactory())
            .build()
    }

    fun createApi(baseUrl: String = AppConfig.apiBaseUrl): ConestApi =
        createRetrofit(baseUrl).create(ConestApi::class.java)
}
