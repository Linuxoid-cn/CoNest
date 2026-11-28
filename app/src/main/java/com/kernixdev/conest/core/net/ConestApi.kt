package com.kernixdev.conest.core.net

import com.kernixdev.conest.core.net.dto.MeDto
import retrofit2.http.GET

/**
 * CoNest 业务接口（Retrofit 声明式定义）。
 *
 * 契约见 `docs/api.md`。P0 只放一个只读自检接口；P1 之后按分期往里加，
 * 每次加接口都在 `docs/api.md` 同步登记。
 *
 * 注意：Mock 数据源实现同一个接口（`data/mock/MockConestApi`），
 * 所以 UI/Repository 完全不知道当前走的是 Mock 还是真实后端。
 */
interface ConestApi {

    /** `GET /me` — 当前登录用户资料（P0 用于验证接口链路）。 */
    @GET("me")
    suspend fun getMe(): ApiEnvelope<MeDto>
}
