package com.kernixdev.conest.server

import com.kernixdev.conest.server.auth.AdminSessionStore
import com.kernixdev.conest.server.auth.TokenService
import com.kernixdev.conest.server.config.ServerConfig
import com.kernixdev.conest.server.http.Routes
import com.kernixdev.conest.server.http.Router
import com.kernixdev.conest.server.service.AdminOpsService
import com.kernixdev.conest.server.service.AdminService
import com.kernixdev.conest.server.service.AppReleaseAppService
import com.kernixdev.conest.server.service.AuthService
import com.kernixdev.conest.server.service.DataResetService
import com.kernixdev.conest.server.service.DormService
import com.kernixdev.conest.server.service.ExpenseService
import com.kernixdev.conest.server.service.FileService
import com.kernixdev.conest.server.service.GitHubActionsClient
import com.kernixdev.conest.server.service.MailService
import com.kernixdev.conest.server.service.MeService
import com.kernixdev.conest.server.service.SchoolService
import com.kernixdev.conest.server.service.SystemInfoService
import com.kernixdev.conest.server.service.TerminalService
import com.kernixdev.conest.server.store.AdminAccountStore
import com.kernixdev.conest.server.store.AdminAuditStore
import com.kernixdev.conest.server.store.AvatarLibraryStore
import com.kernixdev.conest.server.store.AppReleaseStore
import com.kernixdev.conest.server.store.DormEventStore
import com.kernixdev.conest.server.store.DormStore
import com.kernixdev.conest.server.store.ExpenseStore
import com.kernixdev.conest.server.store.FileStore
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
    // 文件（头像 / 收款码 / 账单凭据）：元数据 files.json + 本体 data/files/
    val secret = TokenService.loadOrCreateSecret(config.dataDir)
    val files = FileStore(config.dataDir, secret)
    // 邮件系统（SMTP 配置 + 模板 + 验证码 + 全量日志）
    val mailStore = MailStore(config.dataDir)
    // 运营后台操作留痕（与宿舍审计分开存）
    val adminAudit = AdminAuditStore(config.dataDir)
    // 后台管理员账号（与客户端用户表隔离）+ 内存会话 + 自定义默认头像库
    val adminAccounts = AdminAccountStore(config.dataDir)
    val adminSessions = AdminSessionStore()
    val avatarLibrary = AvatarLibraryStore(config.dataDir)
    // P18：客户端更新（版本列表 + APK 本体 + GitHub 构建入口）
    val appReleaseStore = AppReleaseStore(config.dataDir)
    val gitHubActions = GitHubActionsClient(
        repo = config.githubRepo,
        token = config.githubToken,
        workflow = config.githubWorkflow,
        defaultRef = config.githubRef,
    )

    // 初始超级管理员：**每次启动**都换一个新的 16 位密码，只活在本进程内存里（不落盘）
    val bootstrapAccount = adminAccounts.rotateBootstrap()
    val bootPassword = adminAccounts.bootstrapPassword

    // 令牌密钥落盘：重启后旧 token 仍然有效
    val tokens = TokenService(secret, config.tokenTtlMinutes)

    // 业务层
    val mailService = MailService(mailStore, profiles, adminAudit)
    val authService = AuthService(profiles, tokens, mailService)
    val meService = MeService(profiles, files, avatarLibrary)
    val dormService = DormService(dorms, profiles, events)
    val expenseService = ExpenseService(dorms, expenses, profiles, idempotency, files, events)
    val schoolService = SchoolService()
    val fileService = FileService(files)
    val opsService = AdminOpsService(dorms, profiles, expenses, adminAudit, events)
    val appReleaseService = AppReleaseAppService(
        store = appReleaseStore,
        github = gitHubActions,
        githubRepo = config.githubRepo,
        githubWorkflow = config.githubWorkflow,
        githubRef = config.githubRef,
    )
    // P18.1：「清空所有数据」——把服务端恢复成刚部署的样子（后台只有超管能点）
    val dataResetService = DataResetService(
        profiles = profiles,
        dorms = dorms,
        expenses = expenses,
        idempotency = idempotency,
        dormEvents = events,
        adminAudit = adminAudit,
        mail = mailStore,
        files = files,
        avatars = avatarLibrary,
        appReleases = appReleaseStore,
    )

    // 路由（后台鉴权 = 账号密码会话；adminToken 只是「运维旁路」）
    val router = Router(tokens, profiles, adminAccounts, adminSessions, config.adminToken)
    // 仪表盘的启动时间 = 装配完成、即将 listen 的时刻
    val startedAt = OffsetDateTime.now()
    val systemInfo = SystemInfoService(config, startedAt)
    val terminalService = TerminalService(config, systemInfo, adminAudit)
    val adminService = AdminService(
        config, startedAt, profiles, dorms, expenses, events, mailStore, adminAudit, systemInfo, router,
    )
    Routes.register(
        router, authService, meService, dormService, expenseService, schoolService,
        adminService, mailService, opsService, terminalService, fileService,
        adminAccounts, adminSessions, avatarLibrary, appReleaseService, dataResetService,
    )

    // P16：多线程处理请求（8 线程）。各 store 都有 @Synchronized；终端 cwd 已按会话隔离
    val executor = Executors.newFixedThreadPool(config.workerThreads) { runnable ->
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
    println("  控制台    http://${displayHost(config.host)}:${config.port}/  （账号密码登录）")
    println("  数据目录  ${config.dataDir.absolutePath}")
    println("  配置来源  ${config.source}")
    println("  令牌有效期 ${config.tokenTtlMinutes} 分钟（refreshToken 30 天）")
    println("  请求处理  ${config.workerThreads} 线程并发")
    println("  已注册接口 ${router.size} 条")
    if (bootPassword != null) {
        println()
        println("  ┏━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━┓")
        println("  ┃ 初始超级管理员密码（每次启动重新生成 · 只打印在这里 · 不存任何文件）")
        println("  ┃   账号：${bootstrapAccount.username}")
        println("  ┃   密码：$bootPassword")
        println("  ┃   数据目录里没有它：丢了就重启服务端看新密码（docker logs <容器名>）")
        println("  ┃   它是初始超管，删不掉 / 改不了密码 / 禁不掉 —— 需要常驻账号请自己新建")
        println("  ┗━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━┛")
        println()
    }
    println("  后台账号  ${adminAccounts.count()} 个（含超级管理员 ${adminAccounts.superCount()} 个；普通管理员在账号管理页维护）")
    if (config.adminToken.isNotBlank()) {
        println("  运维令牌  已启用（请求头 X-Admin-Token，等同超级管理员；建议只在脚本里用）")
    }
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
