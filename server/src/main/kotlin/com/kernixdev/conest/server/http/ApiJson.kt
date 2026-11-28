package com.kernixdev.conest.server.http

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

/**
 * 服务端 JSON 唯一入口。
 *
 * - `encodeDefaults = true`：默认值也输出，`avatarUrl: null`、`status: "active"` 必须出现在响应里，
 *   客户端 `kotlinx.serialization` 才能逐字段对齐；
 * - `ignoreUnknownKeys = true`：客户端多带字段不报错（版本数据由服务端生成，另行显式拒绝）；
 * - `explicitNulls` 保持默认 true，`null` 语义（= 不修改）依赖它不被吃掉。
 */
object ApiJson {
    val json: Json = Json {
        encodeDefaults = true
        explicitNulls = true
        ignoreUnknownKeys = true
    }
}

/** 统一响应包（`docs/api.md` §1）：`{"code":0,"message":"ok","data":...,"requestId":"..."}`。 */
fun envelope(code: Int, message: String, requestId: String, data: JsonElement?): String =
    buildJsonObject {
        put("code", code)
        put("message", message)
        put("data", data ?: JsonNull)
        put("requestId", requestId)
    }.toString()

/** 成功响应，`data` 由 [data] 序列化而来。 */
inline fun <reified T> okBody(data: T, requestId: String): String =
    envelope(ApiCodes.OK, "ok", requestId, ApiJson.json.encodeToJsonElement(data))

/** 成功响应，`data` 已是 JSON 元素（学校名单这类直接透传的用例）。 */
fun okElement(data: JsonElement, requestId: String): String =
    envelope(ApiCodes.OK, "ok", requestId, data)

/** 成功响应，`data = null`（`POST /auth/logout`）。 */
fun okNull(requestId: String): String = envelope(ApiCodes.OK, "ok", requestId, JsonNull)

/** 成功响应，`data = {}`（`DELETE /dorms/current/terms/{id}` 这类「没有业务数据」的写操作）。 */
fun okEmptyObject(requestId: String): String =
    envelope(ApiCodes.OK, "ok", requestId, buildJsonObject { })
