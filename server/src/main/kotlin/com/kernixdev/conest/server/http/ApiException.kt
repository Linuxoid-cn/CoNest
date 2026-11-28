package com.kernixdev.conest.server.http

import kotlinx.serialization.json.JsonElement

/**
 * 业务异常：由路由统一翻译成统一响应包 + 语义化 HTTP 状态码。
 *
 * 抛它就等于「这个请求的业务结果是失败」，不需要在每个 handler 里手写响应。
 */
class ApiException(
    val code: Int,
    override val message: String,
    val status: Int = ApiCodes.httpStatus(code),
    /** 少数接口失败时也要带数据（如 `3002` 带最新版本、`1006` 带冷却秒数）。 */
    val data: JsonElement? = null,
) : RuntimeException(message)
