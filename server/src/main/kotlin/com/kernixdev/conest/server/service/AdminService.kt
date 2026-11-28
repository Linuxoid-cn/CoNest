package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.config.ServerConfig
import com.kernixdev.conest.server.http.AdminAuditListDto
import com.kernixdev.conest.server.http.AdminCountsDto
import com.kernixdev.conest.server.http.AdminDayPointDto
import com.kernixdev.conest.server.http.AdminDormItemDto
import com.kernixdev.conest.server.http.AdminDormListDto
import com.kernixdev.conest.server.http.AdminEndpointDto
import com.kernixdev.conest.server.http.AdminEndpointListDto
import com.kernixdev.conest.server.http.AdminExpenseItemDto
import com.kernixdev.conest.server.http.AdminExpenseListDto
import com.kernixdev.conest.server.http.AdminOverviewDto
import com.kernixdev.conest.server.http.AdminRouteDto
import com.kernixdev.conest.server.http.AdminStoreFileDto
import com.kernixdev.conest.server.http.AdminUserItemDto
import com.kernixdev.conest.server.http.AdminUserListDto
import com.kernixdev.conest.server.http.DormEventDto
import com.kernixdev.conest.server.http.EndpointCatalog
import com.kernixdev.conest.server.http.Router
import com.kernixdev.conest.server.store.AdminAuditStore
import com.kernixdev.conest.server.store.DormEventStore
import com.kernixdev.conest.server.store.DormStore
import com.kernixdev.conest.server.store.ExpenseStore
import com.kernixdev.conest.server.store.MailStore
import com.kernixdev.conest.server.store.ProfileStore
import com.kernixdev.conest.server.store.StoredDormEvent
import com.kernixdev.conest.server.store.StoredDorm
import com.kernixdev.conest.server.store.StoredExpense
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

/**
 * 管理后台：静态前端（`web/`）+ 只读数据接口。
 *
 * 页面本身零依赖（原生 HTML/CSS/JS，无 CDN），资源打进 jar 的 `/web/` 下：
 * - `GET /` → `index.html`
 * - `GET /assets/app.css`、`/assets/app.js`、`/favicon.svg` → 静态文件
 *
 * 数据接口全部**只读**（`/api/v1/admin/...`），不新增任何业务写操作：
 * 概览、宿舍、账单、用户、审计、接口清单。
 *
 * **无鉴权**：默认只监听 127.0.0.1；部署到服务器时请只在本机/内网暴露（见 README）。
 */
class AdminService(
    private val config: ServerConfig,
    private val startedAt: OffsetDateTime,
    private val profiles: ProfileStore,
    private val dorms: DormStore,
    private val expenses: ExpenseStore,
    private val events: DormEventStore,
    private val mail: MailStore,
    private val adminAudit: AdminAuditStore,
    private val systemInfo: SystemInfoService,
    private val router: Router,
) {

    /** 静态资源缓存：页面很小，进程内只读一次（启动后不会变）。 */
    private val assetCache = ConcurrentHashMap<String, String>()

    // ------------------------------------------------------------------ 概览

    /** `GET /api/v1/admin/overview`：计数、近 14 天序列、最近事件、路由表、数据文件。 */
    fun overview(): AdminOverviewDto {
        val now = OffsetDateTime.now()
        val uptime = Duration.between(startedAt, now).seconds.coerceAtLeast(0L)
        return AdminOverviewDto(
            version = SERVER_VERSION,
            startedAt = startedAt.toString(),
            now = now.toString(),
            uptimeSeconds = uptime,
            uptime = humanUptime(uptime),
            host = config.host,
            port = config.port,
            dataDir = config.dataDir.absolutePath,
            counts = counts(),
            series = dailySeries(DAYS_IN_SERIES),
            recentEvents = events.recent(RECENT_EVENT_LIMIT).map { it.toDto() },
            routes = router.describe().map { (method, path) -> AdminRouteDto(method = method, path = path) },
            stores = storeFiles(),
            system = systemInfo.snapshot(),
            dataFiles = systemInfo.dataFiles(),
        )
    }

    /** 近 [days] 天的记账笔数 / 金额（按设备时区切日；已作废的只计笔数不计金额）。 */
    private fun dailySeries(days: Int): List<AdminDayPointDto> {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val buckets = LinkedHashMap<LocalDate, Pair<Int, Long>>()
        for (offset in days - 1 downTo 0) buckets[today.minusDays(offset.toLong())] = 0 to 0L
        for (expense in expenses.all()) {
            val date = runCatching {
                OffsetDateTime.parse(expense.occurredAt).atZoneSameInstant(zone).toLocalDate()
            }.getOrNull() ?: continue
            val current = buckets[date] ?: continue
            val count = current.first + 1
            val amount = current.second + if (expense.status == "revoked") 0L else expense.amountMinor
            buckets[date] = count to amount
        }
        return buckets.map { (date, value) ->
            AdminDayPointDto(date = date.toString(), count = value.first, amountMinor = value.second)
        }
    }

    // ------------------------------------------------------------------ 静态资源

    /** `GET /`：管理后台首页（资源缺失时给一个可读的降级页，而不是 500）。 */
    fun html(): String = asset("index.html") ?: FALLBACK_HTML

    /**
     * 从 classpath `/web/<name>` 读取静态资源；只允许平铺文件名（防目录穿越）。
     *
     * 读取结果缓存，避免每次刷新都读 jar。
     */
    fun asset(name: String): String? {
        if (name.isBlank() || name.contains("..") || name.contains('/') || name.contains('\\')) return null
        assetCache[name]?.let { return it }
        val text = runCatching {
            javaClass.getResourceAsStream("/web/$name")?.use { stream ->
                String(stream.readBytes(), Charsets.UTF_8)
            }
        }.getOrNull() ?: return null
        assetCache[name] = text
        return text
    }

    /** 按扩展名给静态资源挑 Content-Type。 */
    fun contentTypeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "css" -> "text/css; charset=utf-8"
        "js" -> "application/javascript; charset=utf-8"
        "svg" -> "image/svg+xml"
        "json" -> "application/json; charset=utf-8"
        "woff2" -> "font/woff2"
        else -> "text/html; charset=utf-8"
    }

    // ------------------------------------------------------------------ 宿舍

    /** `GET /api/v1/admin/dorms?limit&cursor&q`：只读列表，按创建时间倒序。 */
    fun dormList(limit: Int, cursor: String?, query: String?): AdminDormListDto {
        val keyword = query?.trim()?.lowercase().orEmpty()
        val filtered = dorms.all()
            .sortedByDescending { runCatching { Instant.parse(it.createdAt) }.getOrDefault(Instant.EPOCH) }
            .filter { dorm ->
                keyword.isEmpty() ||
                    dorm.name.lowercase().contains(keyword) ||
                    dorm.inviteCode.lowercase().contains(keyword) ||
                    profiles.displayName(dorm.leaderEmail).lowercase().contains(keyword)
            }
        val (page, next) = paginate(filtered, limit, cursor)
        return AdminDormListDto(
            items = page.map { it.toAdminDto() },
            nextCursor = next,
            total = filtered.size,
        )
    }

    private fun StoredDorm.toAdminDto(): AdminDormItemDto = AdminDormItemDto(
        id = id,
        uid = uid,
        name = name,
        inviteCode = inviteCode,
        leaderName = if (leaderEmail.isBlank()) "" else profiles.displayName(leaderEmail),
        memberCount = memberEmails.size,
        termsCount = terms.size,
        createdAt = createdAt,
        inviteExpiresAt = inviteExpiry(this),
        billCount = expenses.listOf(id).size,
        archived = archived,
    )

    /** 邀请码过期时间：永久（ttl 为 null）返回 null。 */
    private fun inviteExpiry(dorm: StoredDorm): String? {
        val ttl = dorm.inviteCodeTtlSeconds ?: return null
        if (dorm.inviteCodeIssuedAt.isBlank()) return null
        return runCatching {
            OffsetDateTime.parse(dorm.inviteCodeIssuedAt).plusSeconds(ttl).toString()
        }.getOrNull()
    }

    // ------------------------------------------------------------------ 用户

    /** `GET /api/v1/admin/users?limit&cursor&q`：只读，按创建时间倒序。 */
    fun userList(limit: Int, cursor: String?, query: String?): AdminUserListDto {
        val keyword = query?.trim()?.lowercase().orEmpty()
        val filtered = profiles.all()
            .sortedByDescending { runCatching { Instant.parse(it.createdAt) }.getOrDefault(Instant.EPOCH) }
            .filter { user ->
                keyword.isEmpty() ||
                    user.email.lowercase().contains(keyword) ||
                    user.nickname.lowercase().contains(keyword) ||
                    (user.school ?: "").lowercase().contains(keyword)
            }
        val (page, next) = paginate(filtered, limit, cursor)
        return AdminUserListDto(
            items = page.map { user ->
                val dorm = dorms.currentDormOf(user.email)
                AdminUserItemDto(
                    id = user.id,
                    email = user.email,
                    nickname = user.nickname,
                    school = user.school,
                    avatarUrl = user.avatarUrl,
                    dormName = dorm?.name,
                    dormId = dorm?.id,
                    dormUid = dorm?.uid,
                    disabled = user.disabled,
                    createdAt = user.createdAt,
                )
            },
            nextCursor = next,
            total = filtered.size,
        )
    }

    // ------------------------------------------------------------------ 账单

    /** `GET /api/v1/admin/expenses?limit&cursor&q&status`：只读，跨宿舍，按发生时间倒序。 */
    fun expenseList(limit: Int, cursor: String?, query: String?, status: String?): AdminExpenseListDto {
        val keyword = query?.trim()?.lowercase().orEmpty()
        val dormNames = dorms.all().associate { it.id to it.name }
        val filtered = expenses.all()
            .filter { status.isNullOrBlank() || it.status == status }
            .filter { expense ->
                keyword.isEmpty() ||
                    expense.note.lowercase().contains(keyword) ||
                    (dormNames[expense.dormId] ?: "").lowercase().contains(keyword) ||
                    profiles.displayName(expense.payerEmail).lowercase().contains(keyword)
            }
        val (page, next) = paginate(filtered, limit, cursor)
        return AdminExpenseListDto(
            items = page.map { it.toAdminDto(dormNames) },
            nextCursor = next,
            total = filtered.size,
        )
    }

    private fun StoredExpense.toAdminDto(dormNames: Map<String, String>): AdminExpenseItemDto =
        AdminExpenseItemDto(
            id = id,
            dormName = dormNames[dormId] ?: "",
            amountMinor = amountMinor,
            currency = currency,
            note = note,
            category = category,
            status = status,
            version = version,
            historyCount = commits.size,
            payerName = profiles.displayName(payerEmail),
            occurredAt = occurredAt,
            createdAt = createdAt,
        )

    // ------------------------------------------------------------------ 审计

    /** `GET /api/v1/admin/audit?limit&cursor&type`：全站审计，倒序。 */
    fun auditList(limit: Int, cursor: String?, type: String?): AdminAuditListDto {
        // 复用宿舍维度的分页语义：这里「全站」= 不按 dormId 过滤
        val all = collectAllEvents()
            .filter { type.isNullOrBlank() || it.type == type }
        val (page, next) = paginate(all, limit, cursor)
        return AdminAuditListDto(
            items = page.map { it.toDto() },
            nextCursor = next,
            total = all.size,
        )
    }

    /** 全站审计事件（`recent` 只给最近 N 条，这里需要全量做 type 过滤 + 分页）。 */
    private fun collectAllEvents(): List<StoredDormEvent> {
        val total = events.count()
        if (total <= 0) return emptyList()
        // 一次取全量：审计表在单机规模下很小（每宿舍每天几条），避免给 store 再加一个接口
        return events.recent(total)
    }

    // ------------------------------------------------------------------ 接口实验室

    /** `GET /api/v1/admin/endpoints`：路由 + 归属 + 实现状态 + 用途说明（只读，不发起任何写操作）。 */
    fun endpoints(): AdminEndpointListDto = AdminEndpointListDto(
        items = router.describe().map { (method, path) ->
            val hint = EndpointCatalog.of(method, path)
            AdminEndpointDto(
                method = method,
                path = path,
                scope = scopeOf(path),
                status = statusOf(path),
                desc = hint.desc,
                audience = hint.audience,
            )
        },
    )

    private fun scopeOf(path: String): String = when {
        path.startsWith("/api/v1/auth") -> "auth"
        path.startsWith("/api/v1/me") || path.startsWith("/api/v1/avatars") ||
            path.startsWith("/api/v1/files") -> "me"
        path.contains("/dorms/current/audit") -> "audit"
        path.contains("/dorms/current/invite") -> "invite"
        path.contains("/terms") || path.endsWith("/term") -> "term"
        path.startsWith("/api/v1/dorms") -> "dorm"
        path.startsWith("/api/v1/expenses") -> "expense"
        path.startsWith("/api/v1/schools") -> "school"
        path.startsWith("/api/v1/realtime") -> "realtime"
        // P12：邮箱系统单独成组（否则会被 admin 吞掉，接口实验室里看不出归属）
        path.startsWith("/api/v1/admin/mail") -> "mail"
        path.startsWith("/api/v1/admin") -> "admin"
        else -> "other"
    }

    private fun statusOf(path: String): String = when {
        path.endsWith("/realtime") -> "not_implemented"
        path.contains("/avatars/presets") || path.contains("/files/upload-ticket") -> "stub"
        else -> "real"
    }

    // ------------------------------------------------------------------ 内部：取数 / 分页

    private fun counts(): AdminCountsDto = AdminCountsDto(
        users = profiles.count(),
        dorms = dorms.count(),
        expenses = expenses.count(),
        commits = expenses.commitCount(),
        auditEvents = events.count(),
        mailCodes = mail.countCodes(activeOnly = false),
        mailLogs = mail.logCount(),
        adminAuditEvents = adminAudit.count(),
    )

    /** 四份主数据 + 幂等表 + 令牌密钥，都把路径与大小列出来（排障/备份时用）。 */
    private fun storeFiles(): List<AdminStoreFileDto> = STORE_FILES.map { name ->
        val file = File(config.dataDir, name)
        AdminStoreFileDto(
            name = name,
            path = file.absolutePath,
            sizeBytes = if (file.isFile) file.length() else 0L,
            exists = file.isFile,
        )
    }

    /** 通用分页：`cursor = idx:<offset>`；返回（当页, 下一页游标）。 */
    private fun <T> paginate(all: List<T>, limit: Int, cursor: String?): Pair<List<T>, String?> {
        val size = limit.coerceIn(1, MAX_PAGE_SIZE)
        val offset = cursor?.removePrefix(CURSOR_PREFIX)?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val page = all.drop(offset).take(size)
        val consumed = offset + page.size
        return page to if (consumed < all.size) "$CURSOR_PREFIX$consumed" else null
    }

    private fun StoredDormEvent.toDto(): DormEventDto = DormEventDto(
        id = id,
        dormId = dormId,
        dormName = dormName,
        type = type,
        actorId = actorId,
        actorName = actorName,
        targetId = targetId,
        targetName = targetName,
        detail = detail,
        createdAt = createdAt,
    )

    companion object {

        /** 服务端版本（`BuildConfig` 在纯 JVM 模块不好用，这里直接写常量）。 */
        const val SERVER_VERSION = "0.13.0"

        private const val RECENT_EVENT_LIMIT = 20
        private const val DAYS_IN_SERIES = 14
        private const val MAX_PAGE_SIZE = 100
        private const val CURSOR_PREFIX = "idx:"

        private val STORE_FILES = listOf(
            "profiles.json",
            "dorms.json",
            "dorm_events.json",
            "expenses.json",
            "mail.json",
            "admin_audit.json",
            "idempotency.json",
            "secret.key",
        )

        /** 资源缺失时的降级页：提示先构建/重启，而不是白屏。 */
        private val FALLBACK_HTML = """
            <!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
            <title>CoNest Admin</title><style>
            body{font:14px/1.6 -apple-system,"PingFang SC",sans-serif;background:#fafafa;color:#1d1d1f;
                 display:flex;min-height:100vh;align-items:center;justify-content:center;margin:0}
            .card{background:#fff;border:1px solid rgba(0,0,0,.08);border-radius:12px;padding:24px 28px;
                  max-width:520px;box-shadow:0 1px 2px rgba(0,0,0,.04)}
            code{font-family:ui-monospace,Consolas,monospace;background:#f5f5f7;padding:1px 6px;border-radius:6px}
            </style></head><body><div class="card">
            <h1 style="font-size:20px;margin:0 0 8px">管理后台资源缺失</h1>
            <p style="color:#6e6e73;margin:0 0 12px">服务端没有找到 <code>web/index.html</code>。</p>
            <p style="color:#6e6e73;margin:0">请确认 <code>server/src/main/resources/web/</code> 存在后重新构建并重启。</p>
            </div></body></html>
        """.trimIndent()

        private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")

        /** ISO-8601 → `MM-dd HH:mm:ss`（解析失败原样返回，避免脏数据把页面打挂）。 */
        fun shortTime(iso: String): String =
            runCatching { OffsetDateTime.parse(iso).format(TIME_FORMAT) }.getOrDefault(iso)

        /** 秒 → `1 天 2 小时 3 分 4 秒`（前导 0 单位省略）。 */
        fun humanUptime(totalSeconds: Long): String {
            val days = totalSeconds / 86_400
            val hours = totalSeconds % 86_400 / 3_600
            val minutes = totalSeconds % 3_600 / 60
            val seconds = totalSeconds % 60
            return buildString {
                if (days > 0) append("$days 天 ")
                if (days > 0 || hours > 0) append("$hours 小时 ")
                if (days > 0 || hours > 0 || minutes > 0) append("$minutes 分 ")
                append("$seconds 秒")
            }
        }

        /** 字节 → `1.2 MB`。 */
        fun humanSize(bytes: Long): String {
            if (bytes < 1024) return "$bytes B"
            val units = listOf("KB", "MB", "GB")
            var value = bytes / 1024.0
            var index = 0
            while (value >= 1024 && index < units.lastIndex) {
                value /= 1024
                index++
            }
            return "%.1f %s".format(value, units[index])
        }
    }
}
