package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.config.ServerConfig
import com.kernixdev.conest.server.http.AdminCountsDto
import com.kernixdev.conest.server.http.AdminOverviewDto
import com.kernixdev.conest.server.http.AdminRouteDto
import com.kernixdev.conest.server.http.AdminStoreFileDto
import com.kernixdev.conest.server.http.DormEventDto
import com.kernixdev.conest.server.http.Router
import com.kernixdev.conest.server.store.DormEventStore
import com.kernixdev.conest.server.store.DormStore
import com.kernixdev.conest.server.store.ExpenseStore
import com.kernixdev.conest.server.store.ProfileStore
import com.kernixdev.conest.server.store.StoredDormEvent
import java.io.File
import java.time.Duration
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/**
 * 仪表盘 + 运维概览。
 *
 * 同一个数据源出两种视图：
 * - `GET /` → 自包含 HTML（内联 CSS，不引外部 CDN，`<meta refresh>` 每 10 秒自动刷新）；
 * - `GET /api/v1/admin/overview` → 同源同值的 JSON。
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
    private val router: Router,
) {

    /** `GET /api/v1/admin/overview`：计数、最近事件、路由表、数据文件。 */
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
            recentEvents = events.recent(RECENT_EVENT_LIMIT).map { it.toDto() },
            routes = router.describe().map { (method, path) -> AdminRouteDto(method = method, path = path) },
            stores = storeFiles(),
        )
    }

    /** `GET /`：一段自包含 HTML（内联 CSS，中文，每 10 秒刷新）。 */
    fun html(): String {
        val data = overview()
        val rows = data.counts
        return buildString(8 * 1024) {
            append("<!doctype html>\n<html lang=\"zh-CN\">\n<head>\n")
            append("<meta charset=\"utf-8\">\n")
            // 每 10 秒整页刷新（最简单的自动刷新，不需要 JS）
            append("<meta http-equiv=\"refresh\" content=\"10\">\n")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
            append("<title>CoNest Server · 仪表盘</title>\n")
            append("<style>")
            append(STYLE)
            append("</style>\n</head>\n<body>\n")

            append("<header>\n")
            append("<h1>CoNest Server <span class=\"ver\">v${esc(data.version)}</span></h1>\n")
            append("<p class=\"sub\">启动时间 <b>${esc(shortTime(data.startedAt))}</b>")
            append(" · 运行 <b>${esc(data.uptime)}</b>")
            append(" · 端口 <b>${data.port}</b>")
            append(" · 监听 <b>${esc(data.host)}</b>")
            append(" · 每 10 秒自动刷新</p>\n")
            append("<p class=\"warn\">本页与 <code>/api/v1/admin/overview</code> 无鉴权，仅限本机/内网使用。</p>\n")
            append("</header>\n")

            // ---------------------------------------------------------- 计数
            append("<section class=\"cards\">\n")
            card(this, "用户", rows.users.toString(), "profiles.json")
            card(this, "宿舍", rows.dorms.toString(), "dorms.json")
            card(this, "账单", rows.expenses.toString(), "expenses.json")
            card(this, "commit 总数", rows.commits.toString(), "版本链全部记录")
            card(this, "审计事件", rows.auditEvents.toString(), "dorm_events.json")
            append("</section>\n")

            // ---------------------------------------------------------- 审计
            append("<section>\n<h2>最近 ${RECENT_EVENT_LIMIT} 条审计事件")
            append("<span class=\"hint\">共 ${rows.auditEvents} 条，倒序</span></h2>\n")
            if (data.recentEvents.isEmpty()) {
                append("<p class=\"empty\">还没有审计事件（建宿舍 / 改名 / 移除成员 / 转让 / 学期变更 / 邀请码有效期都会记一条）。</p>\n")
            } else {
                append("<table><thead><tr><th>时间</th><th>类型</th><th>操作人</th><th>目标</th><th>详情</th></tr></thead><tbody>\n")
                for (event in data.recentEvents) {
                    append("<tr>")
                    append("<td class=\"mono nowrap\" title=\"${esc(event.createdAt)}\">${esc(shortTime(event.createdAt))}</td>")
                    append("<td class=\"mono\">${esc(event.type)}</td>")
                    append("<td>${esc(event.actorName)}</td>")
                    append("<td>${esc(targetOf(event))}</td>")
                    append("<td class=\"detail\">${esc(event.detail)}</td>")
                    append("</tr>\n")
                }
                append("</tbody></table>\n")
            }
            append("</section>\n")

            // ---------------------------------------------------------- 路由表
            append("<section>\n<h2>路由表<span class=\"hint\">${data.routes.size} 条</span></h2>\n")
            append("<table class=\"routes\"><thead><tr><th>方法</th><th>路径</th></tr></thead><tbody>\n")
            for (route in data.routes) {
                append("<tr><td class=\"mono method\">${esc(route.method)}</td><td class=\"mono\">${esc(route.path)}</td></tr>\n")
            }
            append("</tbody></table>\n</section>\n")

            // ---------------------------------------------------------- 数据文件
            append("<section>\n<h2>数据文件<span class=\"hint\">${esc(data.dataDir)}</span></h2>\n")
            append("<table><thead><tr><th>文件</th><th>大小</th><th>路径</th></tr></thead><tbody>\n")
            for (store in data.stores) {
                append("<tr>")
                append("<td class=\"mono\">${esc(store.name)}</td>")
                append("<td class=\"mono nowrap\">${if (store.exists) esc(humanSize(store.sizeBytes)) else "—"}</td>")
                append("<td class=\"mono detail\">${esc(store.path)}</td>")
                append("</tr>\n")
            }
            append("</tbody></table>\n</section>\n")

            append("<footer>CoNest Server v${esc(data.version)} · 生成于 ${esc(shortTime(data.now))}")
            append(" · 数据目录 <code>${esc(data.dataDir)}</code></footer>\n")
            append("</body>\n</html>\n")
        }
    }

    // ------------------------------------------------------------------ 内部：取数

    private fun counts(): AdminCountsDto = AdminCountsDto(
        users = profiles.count(),
        dorms = dorms.count(),
        expenses = expenses.count(),
        commits = expenses.commitCount(),
        auditEvents = events.count(),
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

    private fun targetOf(event: DormEventDto): String = when {
        event.targetName.isNotBlank() -> "${event.dormName} · ${event.targetName}"
        else -> event.dormName
    }

    private fun card(out: StringBuilder, label: String, value: String, note: String) {
        out.append("<div class=\"card\"><div class=\"label\">${esc(label)}</div>")
        out.append("<div class=\"value\">${esc(value)}</div>")
        out.append("<div class=\"note\">${esc(note)}</div></div>\n")
    }

    companion object {

        /** 服务端版本（`BuildConfig` 在纯 JVM 模块不好用，这里直接写常量）。 */
        const val SERVER_VERSION = "0.10.0"

        private const val RECENT_EVENT_LIMIT = 20

        private val STORE_FILES = listOf(
            "profiles.json",
            "dorms.json",
            "dorm_events.json",
            "expenses.json",
            "idempotency.json",
            "secret.key",
        )

        private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")

        /** ISO-8601 → `MM-dd HH:mm:ss`（解析失败就原样返回，不让仪表盘因为脏数据 500）。 */
        private fun shortTime(iso: String): String =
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

        /** HTML 转义：宿舍名/昵称/详情都是用户输入，必须转义后再拼进页面。 */
        private fun esc(raw: String): String = buildString(raw.length + 8) {
            for (ch in raw) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(ch)
                }
            }
        }

        /** 内联样式：不引任何外部 CDN，断网/内网也能看。 */
        private val STYLE = """
            :root { color-scheme: dark; }
            * { box-sizing: border-box; }
            body { margin: 0; padding: 24px; background: #0f1218; color: #e6edf3;
                   font: 14px/1.6 -apple-system, "Segoe UI", "Microsoft YaHei", sans-serif; }
            header { margin-bottom: 20px; }
            h1 { margin: 0 0 6px; font-size: 24px; letter-spacing: .3px; }
            h1 .ver { font-size: 13px; font-weight: 500; color: #7ee787; background: #12351f;
                      border: 1px solid #1f6f3f; border-radius: 10px; padding: 1px 8px; vertical-align: middle; }
            h2 { margin: 0 0 10px; font-size: 16px; }
            h2 .hint { margin-left: 10px; font-size: 12px; font-weight: 400; color: #8b949e; }
            .sub { margin: 0; color: #9aa7b4; font-size: 13px; }
            .sub b { color: #e6edf3; font-weight: 600; }
            .warn { margin: 6px 0 0; font-size: 12px; color: #d29922; }
            section { margin: 22px 0; background: #161b22; border: 1px solid #21262d;
                      border-radius: 10px; padding: 16px; }
            .cards { display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
                     gap: 12px; background: none; border: 0; padding: 0; }
            .card { background: #161b22; border: 1px solid #21262d; border-radius: 10px; padding: 14px 16px; }
            .card .label { font-size: 12px; color: #8b949e; }
            .card .value { font-size: 26px; font-weight: 700; color: #58a6ff; line-height: 1.3; }
            .card .note { font-size: 11px; color: #6e7681; }
            table { width: 100%; border-collapse: collapse; font-size: 13px; }
            th, td { text-align: left; padding: 6px 8px; border-bottom: 1px solid #21262d; vertical-align: top; }
            th { color: #8b949e; font-weight: 600; font-size: 12px; }
            tbody tr:hover { background: #1c2129; }
            .mono { font-family: ui-monospace, Consolas, "Cascadia Mono", monospace; font-size: 12px; }
            .nowrap { white-space: nowrap; }
            .detail { color: #9aa7b4; word-break: break-all; }
            .method { color: #7ee787; font-weight: 600; width: 70px; }
            .routes td:nth-child(2) { color: #c9d1d9; }
            .empty { color: #8b949e; margin: 0; }
            footer { margin-top: 24px; color: #6e7681; font-size: 12px; }
            code { font-family: ui-monospace, Consolas, monospace; font-size: 12px; color: #79c0ff; }
        """.trimIndent()
    }
}
