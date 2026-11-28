package com.kernixdev.conest.server.http

import com.kernixdev.conest.server.auth.AdminSessionStore
import com.kernixdev.conest.server.auth.TokenService
import com.kernixdev.conest.server.store.AdminAccountStore
import com.kernixdev.conest.server.store.ProfileStore
import com.sun.net.httpserver.HttpExchange
import java.net.URLDecoder
import java.security.SecureRandom

/** 一个接口的处理器：返回 JSON 响应包字符串（业务失败请抛 [ApiException]）。 */
typealias ApiHandler = (RequestContext) -> String

/**
 * 极简路由：`/api/v1/expenses/{id}/history` 这种模式匹配，不做框架。
 *
 * 匹配顺序：**字面量段多的优先**（`/expenses/summary` 必须排在 `/expenses/{id}` 前面），
 * 同优先级按注册顺序，保证行为可预期。
 *
 * 另外负责两件事：统一异常翻译（→ 响应包）、请求日志；
 * 以及把已注册路由导出成「方法 + 路径」清单给仪表盘用（[describe]）。
 */
class Router(
    private val tokens: TokenService,
    private val profiles: ProfileStore,
    /** 后台管理员账号（与客户端用户表隔离）。 */
    private val adminAccounts: AdminAccountStore,
    /** 后台会话（内存，重启失效）。 */
    private val adminSessions: AdminSessionStore,
    /** 运维旁路令牌（可选，给脚本/部署用）；空串 = 不启用。 */
    private val opsToken: String = "",
) {

    private val routes = mutableListOf<Route>()

    /** 已注册接口数（启动日志里打印，方便一眼核对接口清单）。 */
    val size: Int get() = routes.size

    fun get(path: String, handler: ApiHandler) = route("GET", path, handler)

    fun post(path: String, handler: ApiHandler) = route("POST", path, handler)

    fun patch(path: String, handler: ApiHandler) = route("PATCH", path, handler)

    fun put(path: String, handler: ApiHandler) = route("PUT", path, handler)

    fun delete(path: String, handler: ApiHandler) = route("DELETE", path, handler)

    fun route(method: String, path: String, handler: ApiHandler) {
        val segments = path.trim('/').split('/')
        routes += Route(
            method = method.uppercase(),
            path = path,
            pattern = segments,
            paramCount = segments.count { it.startsWith("{") },
            handler = handler,
        )
        // 字面量优先（sortedBy 是稳定排序，同优先级保持注册顺序）
        routes.sortBy { it.paramCount }
    }

    /** 已注册路由清单（注册顺序，`method` + 原始 `path`）：仪表盘路由表用。 */
    fun describe(): List<Pair<String, String>> = routes.map { it.method to it.path }

    /** 分发一次请求：任何异常都会翻译成统一响应包，不会把堆栈丢给客户端。 */
    fun dispatch(exchange: HttpExchange) {
        val requestId = "req_" + randomHex(6)
        val startedAt = System.nanoTime()
        val method = exchange.requestMethod.uppercase()
        val rawPath = exchange.requestURI.rawPath ?: "/"
        var status = 200
        try {
            if (method == "OPTIONS") {
                status = 204
                sendEmpty(exchange, status)
                return
            }

            val segments = rawPath.trim('/').split('/').map(::decodeSegment)

            // ---- 后台鉴权（P16：账号密码登录，与客户端账号完全隔离）
            if (!isAdminAuthorized(exchange, rawPath)) {
                status = if (rawPath.startsWith("/api/")) 401 else 302
                if (rawPath.startsWith("/api/")) {
                    respond(
                        exchange,
                        status,
                        envelope(ApiCodes.TOKEN_INVALID, "请先登录后台（账号密码）", requestId, null),
                        null,
                    )
                } else {
                    redirect(exchange, "/login")
                }
                return
            }
            val adminSession = adminSessions.resolve(sessionIdOf(exchange))
            val viaOpsToken = opsToken.isNotBlank() && opsTokenMatches(exchange)
            var matched: Route? = null
            var params: Map<String, String> = emptyMap()
            for (route in routes) {
                val result = route.match(method, segments)
                if (result != null) {
                    matched = route
                    params = result
                    break
                }
            }

            val route = matched
            if (route == null) {
                status = 404
                respond(
                    exchange,
                    status,
                    envelope(ApiCodes.NOT_FOUND, "接口不存在：$method $rawPath", requestId, null),
                    null,
                )
                return
            }

            val context = RequestContext(exchange, params, requestId, tokens, profiles)
            context.adminSession = adminSession
            context.adminSessionId = sessionIdOf(exchange)
            context.adminViaOpsToken = viaOpsToken
            context.adminAuthEnabled = true
            val body = route.handler(context)

            // 非 JSON 响应：原始字节（图片/附件）、302 跳转、文本（HTML/CSS/JS）
            context.binary?.let { bytes ->
                status = 200
                respondBytes(exchange, status, bytes, context.responseContentType, context.binaryCacheControl, context)
                return
            }
            context.redirectTo?.let { location ->
                status = 302
                sendRedirect(exchange, location, context)
                return
            }

            status = 200
            respond(exchange, status, body, context.responseContentType, context, context.responseStatus)
        } catch (e: ApiException) {
            status = e.status
            respond(exchange, status, envelope(e.code, e.message, requestId, e.data), null)
        } catch (e: Throwable) {
            status = 500
            System.err.println("[$requestId] 未捕获异常：$method $rawPath")
            e.printStackTrace()
            respond(exchange, status, envelope(ApiCodes.INTERNAL, "服务端内部错误", requestId, null), null)
        } finally {
            val cost = (System.nanoTime() - startedAt) / 1_000_000
            println("[$requestId] $method $rawPath -> $status (${cost}ms)")
        }
    }

    // ------------------------------------------------------------------ 后台鉴权

    /**
     * 后台鉴权（P16：**账号密码**，与客户端用户表完全隔离）。
     *
     * - 需要登录：后台页面 `/` 与 `/api/v1/admin` 下的全部接口；
     * - 放行：`/login`、`POST /api/v1/admin/session`、静态资源、`GET /api/v1/health`、
     *   公开头像图片 `/api/v1/avatars/...`、文件下载 `/api/v1/files/...`（自己校验签名）；
     * - 凭证：cookie `conest_admin_session`（登录接口下发，内存会话，8 小时）；
     *   脚本也可以用请求头 `X-Admin-Session: <sessionId>`；
     * - 运维旁路：配置了 `adminToken` 时，`X-Admin-Token: <token>` 等同超级管理员（部署/脚本用）。
     */
    private fun isAdminAuthorized(exchange: HttpExchange, rawPath: String): Boolean {
        val needsAuth = rawPath == "/" || rawPath == "" || rawPath.startsWith("/api/v1/admin")
        if (!needsAuth) return true
        if (rawPath == "/api/v1/admin/session") return true
        if (rawPath == "/login") return true
        if (adminSessions.resolve(sessionIdOf(exchange)) != null) return true
        return opsToken.isNotBlank() && opsTokenMatches(exchange)
    }

    private fun sessionIdOf(exchange: HttpExchange): String? {
        exchange.requestHeaders.getFirst("X-Admin-Session")?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val raw = exchange.requestHeaders.getFirst("Cookie") ?: return null
        return raw.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("${AdminSessionStore.COOKIE}=") }
            ?.substringAfter('=')
            ?.takeIf { it.isNotBlank() }
    }

    private fun opsTokenMatches(exchange: HttpExchange): Boolean {
        val header = exchange.requestHeaders.getFirst("X-Admin-Token")?.trim() ?: return false
        return java.security.MessageDigest.isEqual(
            header.toByteArray(),
            opsToken.toByteArray(),
        )
    }

    companion object {
        /** 兼容旧名字：现在指向会话 cookie（旧 `conest_admin` 口令哈希已废弃）。 */
        const val ADMIN_COOKIE = AdminSessionStore.COOKIE
    }

    /** 是否启用了运维旁路令牌（登录页提示用）。 */
    val adminAuthEnabled: Boolean get() = true

    // ------------------------------------------------------------------ 内部

    private fun sendRedirect(exchange: HttpExchange, location: String, context: RequestContext) {
        try {
            writeCommonHeaders(exchange, null, null, context)
            exchange.responseHeaders.set("Location", location)
            exchange.sendResponseHeaders(302, -1)
        } catch (e: Exception) {
            System.err.println("跳转写入失败：${e.message}")
        } finally {
            exchange.close()
        }
    }

    private fun redirect(exchange: HttpExchange, location: String) {
        try {
            writeCommonHeaders(exchange, null, null, null)
            exchange.responseHeaders.set("Location", location)
            exchange.sendResponseHeaders(302, -1)
        } catch (e: Exception) {
            System.err.println("跳转写入失败：${e.message}")
        } finally {
            exchange.close()
        }
    }

    private fun respondBytes(
        exchange: HttpExchange,
        status: Int,
        bytes: ByteArray,
        contentType: String?,
        cacheControl: String?,
        context: RequestContext,
    ) {
        try {
            writeCommonHeaders(exchange, contentType ?: "application/octet-stream", cacheControl, context)
            exchange.responseHeaders.set("Content-Length", bytes.size.toString())
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        } catch (e: Exception) {
            System.err.println("二进制响应写入失败：${e.message}")
        }
    }

    private fun respond(
        exchange: HttpExchange,
        status: Int,
        body: String,
        contentType: String?,
        context: RequestContext? = null,
        overrideStatus: Int? = null,
    ) {
        val realStatus = overrideStatus ?: status
        val bytes = body.toByteArray(Charsets.UTF_8)
        try {
            writeCommonHeaders(exchange, contentType, null, context)
            exchange.sendResponseHeaders(realStatus, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        } catch (e: Exception) {
            // 客户端提前断开（弱网/杀进程）不是服务端错误，只记一行
            System.err.println("响应写入失败：${e.message}")
        }
    }

    private class Route(
        val method: String,
        val path: String,
        val pattern: List<String>,
        val paramCount: Int,
        val handler: ApiHandler,
    ) {
        /** 命中则返回路径参数（字面量路由返回空表），未命中返回 null。 */
        fun match(method: String, segments: List<String>): Map<String, String>? {
            if (this.method != method) return null
            if (pattern.size != segments.size) return null
            val params = LinkedHashMap<String, String>()
            for (index in pattern.indices) {
                val part = pattern[index]
                if (part.length >= 2 && part.first() == '{' && part.last() == '}') {
                    params[part.substring(1, part.length - 1)] = segments[index]
                } else if (part != segments[index]) {
                    return null
                }
            }
            return params
        }
    }

    private fun respond(exchange: HttpExchange, status: Int, body: String, contentType: String?) {
        respond(exchange, status, body, contentType, null, null)
    }

    private fun sendEmpty(exchange: HttpExchange, status: Int) {
        try {
            writeCommonHeaders(exchange, null)
            exchange.sendResponseHeaders(status, -1)
        } catch (e: Exception) {
            System.err.println("空响应写入失败：${e.message}")
        } finally {
            exchange.close()
        }
    }

    private fun writeCommonHeaders(
        exchange: HttpExchange,
        contentType: String?,
        cacheControl: String?,
        context: RequestContext?,
    ) {
        exchange.responseHeaders.apply {
            // 绝大多数接口是 JSON；仪表盘 HTML 通过 RequestContext.responseContentType 覆盖
            set("Content-Type", contentType ?: "application/json; charset=utf-8")
            set("Cache-Control", cacheControl ?: "no-store")
            // 方便用浏览器/curl 直接调试；Android 客户端并不依赖 CORS
            set("Access-Control-Allow-Origin", "*")
            set("Access-Control-Allow-Headers", "Authorization,Content-Type,Idempotency-Key,X-Admin-Token")
            set("Access-Control-Allow-Methods", "GET,POST,PATCH,PUT,DELETE,OPTIONS")
            context?.extraResponseHeaders?.forEach { (name, value) -> add(name, value) }
        }
    }

    private fun writeCommonHeaders(exchange: HttpExchange, contentType: String?) {
        writeCommonHeaders(exchange, contentType, null, null)
    }

    private fun decodeSegment(segment: String): String =
        if ('%' in segment) runCatching { URLDecoder.decode(segment, "UTF-8") }.getOrDefault(segment) else segment

    private fun randomHex(bytes: Int): String {
        val buffer = ByteArray(bytes)
        SecureRandom().nextBytes(buffer)
        return buffer.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}