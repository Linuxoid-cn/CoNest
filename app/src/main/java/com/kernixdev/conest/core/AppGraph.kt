package com.kernixdev.conest.core

import com.kernixdev.conest.core.config.AppConfig
import com.kernixdev.conest.core.net.ConestApi
import com.kernixdev.conest.core.net.NetworkModule
import com.kernixdev.conest.data.mock.MockConestApi
import com.kernixdev.conest.data.repository.MeRepository

/**
 * 手工依赖装配（P0 阶段有意不引入 Hilt，符合「不提前上过度设计」的约束）。
 *
 * 唯一的开关：[AppConfig.useMockApi]。
 * - true  → [MockConestApi]（离线可跑，验收用）
 * - false → Retrofit + OkHttp 打真实后端（[AppConfig.apiBaseUrl]）
 */
object AppGraph {

    val api: ConestApi by lazy {
        if (AppConfig.useMockApi) MockConestApi() else NetworkModule.createApi()
    }

    val meRepository: MeRepository by lazy { MeRepository(api) }
}
