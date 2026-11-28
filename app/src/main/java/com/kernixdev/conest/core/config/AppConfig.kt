package com.kernixdev.conest.core.config

import com.kernixdev.conest.BuildConfig

/**
 * 运行期配置：由 `app/build.gradle.kts` 的 `buildConfigField` 注入，改代码不用动。
 *
 * - [useMockApi]：true 走本地 Mock 数据源（离线可跑），false 走真实后端。
 * - [apiBaseUrl]：真实后端网关地址，占位为 `https://api.example.com/api/v1/`。
 */
object AppConfig {

    /** Mock 开关（gradle.properties 的 `conest.mockApi`）。 */
    val useMockApi: Boolean = BuildConfig.MOCK_API

    /** 接口基地址，必须以 "/" 结尾（gradle.properties 的 `conest.apiBaseUrl`）。 */
    val apiBaseUrl: String = BuildConfig.API_BASE_URL

    /** Mock 阶段固定验证码，联调用；P1 接真实后端时由服务端下发。 */
    const val MOCK_EMAIL_CODE: String = "123456"

    /** 环境名称，用于首页自检展示。 */
    val environmentLabel: String
        get() = if (useMockApi) "Mock 数据源" else "真实后端"
}
