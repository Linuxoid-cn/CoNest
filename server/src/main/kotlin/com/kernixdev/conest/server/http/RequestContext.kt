package com.kernixdev.conest.server.http

import com.kernixdev.conest.server.auth.AdminSessionStore
import com.kernixdev.conest.server.auth.TokenService
import com.kernixdev.conest.server.store.ProfileStore
import com.sun.net.httpserver.HttpExchange
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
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

    private var rawBodyCache: ByteArray? = null

    /** 非 JSON 响应的内容类型；`null` = 默认 `application/json`。 */
    var responseContentType: String? = null
        private set

    /** 非空 = 这次响应是原始字节（图片 / 附件下载），路由层不再套 JSON 信封。 */
    var binary: ByteArray? = null
        private set

    /** 原始字节响应的 `Cache-Control`（内置头像可以缓存一天）。 */
    var binaryCacheControl: String? = null
        private set

    /** 非空 = 这次响应是 302 跳转（后台登录用）。 */
    var redirectTo: String? = null
        private set

    /** 需要额外写出的响应头（`Set-Cookie` 等）。 */
    val extraResponseHeaders = mutableListOf<Pair<String, String>>()

    /**
     * 自定义响应状态码（`null` = 200）。目前只有后台登录失败用它（401）+ 文本响应。
     */
    var responseStatus: Int? = null
        private set

    /** 把 [body] 标记成 HTML 并原样返回（`GET /` 用）。 */
    fun asHtml(body: String): String = asText(body, "text/html; charset=utf-8")

    /** 同上，可指定 HTTP 状态（登录失败的 401）。 */
    fun asHtml(body: String, status: Int): String {
        responseStatus = status
        return asText(body, "text/html; charset=utf-8")
    }

    /** 任意文本响应 + 自定义状态（登录接口回 JSON 401 用）。 */
    fun asText(body: String, contentType: String, status: Int): String {
        responseStatus = status
        responseContentType = contentType
        return body
    }

    /** 读 JSON 请求体里的一个字符串字段（登录接口既收表单也收 JSON）。 */
    fun jsonFieldOrNull(name: String): String? {
        val text = bodyText().trim()
        if (!text.startsWith("{")) return null
        return runCatching {
            (ApiJson.json.parseToJsonElement(text) as? JsonObject)
                ?.get(name)
                ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
        }.getOrNull()
    }

    /** 原样返回文本类响应（CSS / JS / SVG / HTML），并设置对应 Content-Type。 */
    fun asText(body: String, contentType: String): String {
        responseContentType = contentType
        return body
    }

    /** 直接返回二进制（PNG / 附件），可带 `Cache-Control`。 */
    fun asBinary(bytes: ByteArray, contentType: String, cacheControl: String? = null): String {
        binary = bytes
        responseContentType = contentType
        binaryCacheControl = cacheControl
        return ""
    }

    /** 302 跳转（后台登录成功 / 未登录访问页面）。 */
    fun redirect(location: String): String {
        redirectTo = location
        return ""
    }

    /** 追加一个响应头（可重复调用，例如同时写多个 `Set-Cookie`）。 */
    fun addResponseHeader(name: String, value: String) {
        extraResponseHeaders += name to value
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

    /**
     * 本次请求的 origin（`scheme://host`），用来把 `/api/v1/...` 的相对地址拼成绝对地址。
     *
     * 反代后面优先看 `X-Forwarded-Proto`，否则按 http 算（本项目的服务端就是明文 http）。
     */
    fun origin(): String {
        val scheme = header("X-Forwarded-Proto")?.substringBefore(',')?.trim()?.ifBlank { null } ?: "http"
        val host = header("Host")?.trim()?.ifBlank { null } ?: (exchange.localAddress?.hostString + ":" + exchange.localAddress?.port)
        return "$scheme://$host"
    }

    fun queryInt(name: String, default: Int): Int = queryMap[name]?.trim()?.toIntOrNull() ?: default

    /** 原始请求体字节（只读一次并缓存；超过 [maxBytes] 直接 413）。 */
    fun rawBody(maxBytes: Long = MAX_BODY_BYTES): ByteArray {
        rawBodyCache?.let { return it }
        val declared = header("Content-Length")?.trim()?.toLongOrNull()
        if (declared != null && declared > maxBytes) {
            throw ApiException(ApiCodes.FILE_TOO_LARGE, "文件不能超过 5 MB", status = 413)
        }
        val bytes = exchange.requestBody.use { stream ->
            val buffer = ByteArray(1 shl 16)
            val out = java.io.ByteArrayOutputStream()
            var total = 0L
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                total += n
                if (total > maxBytes) {
                    throw ApiException(ApiCodes.FILE_TOO_LARGE, "文件不能超过 5 MB", status = 413)
                }
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
        rawBodyCache = bytes
        return bytes
    }

    /** 原始请求体字符串（空体返回空串）。 */
    fun bodyText(): String {
        bodyCache?.let { return it }
        val text = String(rawBody(), Charsets.UTF_8)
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
    inline fun <reified T> decodeBody(): T {        val text = bodyText().trim()
        if (text.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "请求体不能为空")
        return try {
            ApiJson.json.decodeFromString<T>(text)
        } catch (e: Exception) {
            throw ApiException(ApiCodes.BAD_PARAM, "请求体格式不正确")
        }
    }

    /** 读 `application/x-www-form-urlencoded` 表单里的一个字段（后台登录用）。 */
    fun formField(name: String): String? = bodyText().split('&')
        .firstOrNull { it.substringBefore('=') == name }
        ?.substringAfter('=', "")
        ?.let { decode(it) }
        ?.takeIf { it.isNotBlank() }

    /** 当前后台管理员会话（由路由层解析后塞进来；没有登录 = null）。 */
    var adminSession: AdminSessionStore.AdminSession? = null

    /** 这次请求是不是用「运维旁路令牌」进来的（等同超级管理员）。 */
    var adminViaOpsToken: Boolean = false

    /** 当前的后台会话 id（Web 终端按它区分各自的 cwd）。 */
    var adminSessionId: String? = null

    /** 后台是否启用了鉴权（P16 起恒为 true，保留字段给登录页/提示用）。 */
    var adminAuthEnabled: Boolean = true

    /** 后台接口统一入口：没登录（且没有运维令牌）→ `1005` / 401。 */
    fun requireAdmin(): AdminSessionStore.AdminSession? {
        if (adminViaOpsToken) return null
        return adminSession ?: throw ApiException(ApiCodes.TOKEN_INVALID, "请先登录后台", status = 401)
    }

    /** 账号管理这类操作只允许超级管理员（运维令牌视同超管）。 */
    fun requireSuper(): AdminSessionStore.AdminSession? {
        if (adminViaOpsToken) return null
        val session = adminSession ?: throw ApiException(ApiCodes.TOKEN_INVALID, "请先登录后台", status = 401)
        if (!session.isSuper) throw ApiException(ApiCodes.FORBIDDEN, "只有超级管理员能做这个操作", status = 403)
        return session
    }

    /** 审计 / 操作日志里的操作人名（会话用户名；运维令牌显示「运维令牌」）。 */
    fun adminActorName(): String = when {
        adminViaOpsToken -> "运维令牌"
        else -> adminSession?.username ?: "未知管理员"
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

    private companion object {
        /** 默认请求体上限：16 MB（文件本身另有 5 MB 的业务校验）。 */
        const val MAX_BODY_BYTES = 16L * 1024L * 1024L
    }
}
