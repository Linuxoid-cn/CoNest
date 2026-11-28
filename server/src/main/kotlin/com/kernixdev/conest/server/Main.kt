package com.kernixdev.conest.server

import com.kernixdev.conest.server.auth.TokenService
import com.kernixdev.conest.server.config.ServerConfig
import com.kernixdev.conest.server.http.Routes
import com.kernixdev.conest.server.http.Router
import com.kernixdev.conest.server.service.AdminOpsService
import com.kernixdev.conest.server.service.AdminService
import com.kernixdev.conest.server.service.AuthService
import com.kernixdev.conest.server.service.DormService
import com.kernixdev.conest.server.service.ExpenseService
import com.kernixdev.conest.server.service.MailService
import com.kernixdev.conest.server.service.MeService
import com.kernixdev.conest.server.service.SchoolService
import com.kernixdev.conest.server.service.SystemInfoService
import com.kernixdev.conest.server.service.TerminalService
import com.kernixdev.conest.server.store.AdminAuditStore
import com.kernixdev.conest.server.store.DormEventStore
import com.kernixdev.conest.server.store.DormStore
import com.kernixdev.conest.server.store.ExpenseStore
import com.kernixdev.conest.server.store.IdempotencyStore
import com.kernixdev.conest.server.store.MailStore
import com.kernixdev.conest.server.store.ProfileStore
import com.sun.net.httpserver.HttpServer
import java.net.BindException
import java.net.InetSocketAddress
import java.time.OffsetDateTime
import java.util.concurrent.Executors

/**
 * 服务端入口：读配置 → 装配 store/service → 启动 JDK 自带 HttpServer。
 *
 * 零第三方依赖（只有 JDK 17 的 `com.sun.net.httpserver` + `:shared` + kotlinx.serialization），
 * 单线程处理请求：写操作天然串行，不存在并发写坏 JSON 的窗口。
 *
 * 退出：`Ctrl+C` 触发 shutdown hook，先 `server.stop(1)` 让在途请求收尾，再关线程池。
 */
fun main() {
    val config = ServerConfig.load()
    if (!config.dataDir.isDirectory && !config.dataDir.mkdirs()) {
        System.err.println("数据目录创建失败：${config.dataDir.absolutePath}")
        return
    }

    // 数据层（内存 + JSON 落盘）
    val profiles = ProfileStore(config.dataDir)
    val dorms = DormStore(config.dataDir)
    val expenses = ExpenseStore(config.dataDir)
    val idempotency = IdempotencyStore(config.dataDir)
    // 宿舍管理审计（append-only，客户端只读）
    val events = DormEventStore(config.dataDir)
    // 邮件系统（SMTP 配置 + 模板 + 验证码 + 全量日志）
    val mailStore = MailStore(config.dataDir)
    // 运营后台操作留痕（append-only，与宿舍审计分开存）
    val adminAudit = AdminAuditStore(config.dataDir)

    // 令牌密钥落盘：重启后旧 token 仍然有效
    val tokens = TokenService(TokenService.loadOrCreateSecret(config.dataDir), config.tokenTtlMinutes)

    // 业务层
    val mailService = MailService(mailStore, profiles, adminAudit)
    val authService = AuthService(profiles, tokens, mailService)
    val meService = MeService(profiles, config)
    val dormService = DormService(dorms, profiles, events)
    val expenseService = ExpenseService(dorms, expenses, profiles, idempotency)
    val schoolService = SchoolService()
    val opsService = AdminOpsService(dorms, profiles, expenses, adminAudit)

    // 路由
    val router = Router(tokens, profiles)
    // 仪表盘的启动时间 = 装配完成、即将 listen 的时刻
    val startedAt = OffsetDateTime.now()
    val systemInfo = SystemInfoService(config, startedAt)
    val terminalService = TerminalService(config, systemInfo, adminAudit)
    val adminService = AdminService(
        config, startedAt, profiles, dorms, expenses, events, mailStore, adminAudit, systemInfo, router,
    )
    Routes.register(
        router, authService, meService, dormService, expenseService, schoolService,
        adminService, mailService, opsService, terminalService,
    )

    val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "conest-http").apply { isDaemon = false }
    }

    val server = try {
        HttpServer.create(InetSocketAddress(config.host, config.port), 0)
    } catch (e: BindException) {
        System.err.println("启动失败：${config.host}:${config.port} 已被占用（换端口：-Dconest.port=8081）")
        executor.shutdown()
        return
    }
    server.executor = executor
    server.createContext("/") { exchange -> router.dispatch(exchange) }
    server.start()

    val baseUrl = "http://${displayHost(config.host)}:${config.port}/api/v1"
    println("CoNest 服务端已启动")
    println("  接口前缀  $baseUrl")
    println("  仪表盘    http://${displayHost(config.host)}:${config.port}/  （浏览器直接打开，10 秒自动刷新）")
    println("  数据目录  ${config.dataDir.absolutePath}")
    println("  配置来源  ${config.source}")
    println("  令牌有效期 ${config.tokenTtlMinutes} 分钟（refreshToken 30 天）")
    println("  已注册接口 ${router.size} 条；请求单线程串行处理")
    if (config.host == "0.0.0.0") {
        println("  监听 0.0.0.0：同一局域网的手机可用本机 IP 直连（模拟器用 10.0.2.2）")
    }
    println("  按 Ctrl+C 停止")

    Runtime.getRuntime().addShutdownHook(
        Thread {
            println("\n正在停止 CoNest 服务端…")
            server.stop(1)
            executor.shutdown()
            println("已停止")
        },
    )
}

/** `0.0.0.0` / 空地址在日志里显示成 127.0.0.1，方便直接点开。 */
private fun displayHost(host: String): String = when (host) {
    "0.0.0.0", "", "::" -> "127.0.0.1"
    else -> host
}
