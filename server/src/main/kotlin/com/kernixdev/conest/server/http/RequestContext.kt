package com.kernixdev.conest.server.http

import com.kernixdev.conest.server.auth.TokenService
import com.kernixdev.conest.server.store.ProfileStore
import com.sun.net.httpserver.HttpExchange
import kotlinx.serialization.json.JsonObject
import java.net.URLDecoder

/**
 * 一次请求的上下文：路径参数、查询参数、请求体、当前登录用户。
 *
 * 请求体只读一次并缓存（`jsonBody()` / `decodeBody<T>()` 可以同时用：先看原始 JSON 再反序列化）。
 */
class RequestContext(
    val exchange: HttpExchange,
    val pathParams: Map<String, String>,
    val requestId: String,
    private val tokens: TokenService,
    private val profiles: ProfileStore,
) {

    val method: String = exchange.requestMethod.uppercase()

    val path: String = exchange.requestURI.rawPath ?: "/"

    private val queryMap: Map<String, String> by lazy { parseQuery(exchange.requestURI.rawQuery) }

    private var bodyCache: String? = null

    /**
     * 非 JSON 响应的内容类型；`null` = 默认 `application/json`。
     *
     * 目前只有仪表盘 `GET /` 用它（`text/html`）：路由层拿到 handler 的返回值后再决定响应头。
     */
    var responseContentType: String? = null
        private set

    /** 把 [body] 标记成 HTML 并原样返回（`GET /` 用）。 */
    fun asHtml(body: String): String = asText(body, "text/html; charset=utf-8")

    /** 原样返回文本类响应（CSS / JS / SVG / HTML），并设置对应 Content-Type。 */
    fun asText(body: String, contentType: String): String {
        responseContentType = contentType
        return body
    }

    /** 路径参数（已在路由匹配阶段做过 URL 解码）。 */
    fun param(name: String): String =
        pathParams[name] ?: throw ApiException(ApiCodes.BAD_PARAM, "缺少路径参数 $name")

    /** 请求头（大小写不敏感，交给 HttpExchange）。 */
    fun header(name: String): String? = exchange.requestHeaders.getFirst(name)?.takeIf { it.isNotBlank() }

    /**
     * 客户端 IP：反代后面优先取 `X-Forwarded-For` 第一段，否则用 TCP 对端地址。
     *
     * 只用于日志/审计展示，**不做任何访问控制**（这个头可以伪造）。
     */
    val clientIp: String by lazy {
        header("X-Forwarded-For")?.split(',')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            ?: exchange.remoteAddress?.address?.hostAddress.orEmpty()
    }

    fun query(name: String): String? = queryMap[name]?.takeIf { it.isNotBlank() }

    fun queryInt(name: String, default: Int): Int = queryMap[name]?.trim()?.toIntOrNull() ?: default

    /** 原始请求体字符串（空体返回空串）。 */
    fun bodyText(): String {
        bodyCache?.let { return it }
        val text = exchange.requestBody.use { stream -> String(stream.readBytes(), Charsets.UTF_8) }
        bodyCache = text
        return text
    }

    /** 请求体解析成 JSON 对象；空体 = 空对象，非法 JSON → `1001`。 */
    fun jsonBody(): JsonObject {
        val text = bodyText().trim()
        if (text.isEmpty()) return JsonObject(emptyMap())
        val element = try {
            ApiJson.json.parseToJsonElement(text)
        } catch (e: Exception) {
            throw ApiException(ApiCodes.BAD_PARAM, "请求体不是合法 JSON")
        }
        return element as? JsonObject ?: throw ApiException(ApiCodes.BAD_PARAM, "请求体必须是 JSON 对象")
    }

    /** 请求体反序列化成 DTO；空体/字段类型错 → `1001`。 */
    inline fun <reified T> decodeBody(): T {
        val text = bodyText().trim()
        if (text.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "请求体不能为空")
        return try {
            ApiJson.json.decodeFromString<T>(text)
        } catch (e: Exception) {
            throw ApiException(ApiCodes.BAD_PARAM, "请求体格式不正确")
        }
    }

    /**
     * 当前登录用户，令牌缺失/过期/被改 → `1005`（HTTP 401）。
     *
     * 返回的资料以服务端用户表为准：改了昵称/头像后，令牌里的旧快照不能覆盖新资料。
     */
    fun requireUser(): MeDto {
        val raw = header("Authorization") ?: throw ApiException(ApiCodes.TOKEN_INVALID, "请先登录")
        val token = raw.trim()
            .removePrefix("Bearer ")
            .removePrefix("bearer ")
            .trim()
        val fromToken = tokens.parseAccess(token)
            ?: throw ApiException(ApiCodes.TOKEN_INVALID, "登录状态已失效，请重新登录")
        return profiles.meDtoOf(fromToken.email) ?: fromToken
    }

    private fun parseQuery(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split('&')
            .filter { it.isNotEmpty() }
            .mapNotNull { pair ->
                val index = pair.indexOf('=')
                if (index < 0) {
                    decode(pair) to ""
                } else {
                    decode(pair.substring(0, index)) to decode(pair.substring(index + 1))
                }
            }
            .toMap()
    }

    private fun decode(value: String): String =
        if ('%' in value || '+' in value) {
            runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
        } else {
            value
        }
}
