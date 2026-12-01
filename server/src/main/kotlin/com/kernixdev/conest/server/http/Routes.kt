package com.kernixdev.conest.server.http

import com.kernixdev.conest.server.auth.AdminSessionStore
import com.kernixdev.conest.server.image.AvatarPresets
import com.kernixdev.conest.server.service.AdminOpsService
import com.kernixdev.conest.server.service.AdminService
import com.kernixdev.conest.server.service.AppReleaseAppService
import com.kernixdev.conest.server.service.AuthService
import com.kernixdev.conest.server.service.DataResetService
import com.kernixdev.conest.server.service.DormService
import com.kernixdev.conest.server.service.ResetRequest
import com.kernixdev.conest.server.service.ExpenseService
import com.kernixdev.conest.server.service.FileService
import com.kernixdev.conest.server.service.MailService
import com.kernixdev.conest.server.service.MeService
import com.kernixdev.conest.server.service.SchoolService
import com.kernixdev.conest.server.service.TerminalService
import com.kernixdev.conest.server.store.AvatarLibraryStore
import com.kernixdev.conest.server.store.AdminAccountStore
import com.kernixdev.conest.server.store.AppReleaseStore
import com.kernixdev.conest.server.store.FileStore
import kotlinx.serialization.json.put

/**
 * 全部路由（`docs/api.md` 的 `/api/v1` 前缀 + 仪表盘）。
 *
 * 这里只做「取参数 → 调 service → 包 envelope」三件事；业务校验、错误码、权限判断都在 service 层，
 * 处理器保持一屏可读，接口清单和 `docs/api.md` 对照就能检查完。
 *
 * 注意：仪表盘的 `GET /` 与 `GET /api/v1/admin/overview` 前缀不同，
 * 路由是「整段匹配」（段数 + 字面量），不会被 `/api/v1` 前缀的接口吞掉。
 */
object Routes {

    private const val PREFIX = "/api/v1"

    fun register(
        router: Router,
        auth: AuthService,
        me: MeService,
        dorm: DormService,
        expense: ExpenseService,
        school: SchoolService,
        admin: AdminService,
        mail: MailService,
        ops: AdminOpsService,
        terminal: TerminalService,
        files: FileService,
        adminAccounts: AdminAccountStore,
        adminSessions: AdminSessionStore,
        avatars: AvatarLibraryStore,
        appReleases: AppReleaseAppService,
        dataReset: DataResetService,
    ) {
        // ---------------------------------------------------------------- 认证
        // 验证码由 MailService 真实签发（6 位 / TTL / 限流 / 尝试次数 / 全量日志）
        router.post("$PREFIX/auth/email/code") { ctx ->
            okBody(
                auth.sendEmailCode(ctx.decodeBody<EmailCodeBody>(), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }
        router.post("$PREFIX/auth/register") { ctx ->
            okBody(auth.register(ctx.decodeBody<RegisterBody>(), ctx.clientIp, ctx.requestId), ctx.requestId)
        }
        router.post("$PREFIX/auth/login") { ctx ->
            okBody(auth.login(ctx.decodeBody<LoginBody>(), ctx.clientIp, ctx.requestId), ctx.requestId)
        }
        router.post("$PREFIX/auth/refresh") { ctx ->
            okBody(auth.refresh(ctx.decodeBody<RefreshBody>()), ctx.requestId)
        }
        router.post("$PREFIX/auth/logout") { ctx ->
            ctx.requireUser()
            auth.logout()
            okNull(ctx.requestId)
        }

        // ------------------------------------------------------------ 个人资料
        router.get("$PREFIX/me") { ctx ->
            okBody(me.me(ctx.requireUser().email), ctx.requestId)
        }
        router.patch("$PREFIX/me") { ctx ->
            val user = ctx.requireUser()
            okBody(me.patch(user.email, ctx.decodeBody<UpdateMeBody>()), ctx.requestId)
        }
        // 被移除提示：不要求用户当前有宿舍（被移除的人正好没有宿舍）
        router.get("$PREFIX/me/removed") { ctx ->
            okBody(dorm.removedDorms(ctx.requireUser().email), ctx.requestId)
        }
        router.get("$PREFIX/avatars/presets") { ctx ->
            ctx.requireUser()
            okBody(me.avatarPresets(), ctx.requestId)
        }
        // 内置头像的本体：公开 + 可缓存一天（`<img src>` / Coil 直接取，不带 token）
        router.get("$PREFIX/avatars/preset/{file}") { ctx ->
            val preset = AvatarPresets.byFileName(ctx.param("file"))
                ?: throw ApiException(ApiCodes.NOT_FOUND, "头像不存在", status = 404)
            ctx.asBinary(AvatarPresets.pngOf(preset.index), "image/png", "public, max-age=86400")
        }
        // 后台上传的默认头像本体（同样公开可缓存）
        router.get("$PREFIX/avatars/library/{file}") { ctx ->
            val id = ctx.param("file").substringBefore('.')
            val bytes = avatars.bytesOf(id)
                ?: throw ApiException(ApiCodes.NOT_FOUND, "头像不存在", status = 404)
            val item = avatars.byId(id)
            ctx.asBinary(bytes, item?.mime ?: "image/png", "public, max-age=86400")
        }
        // 我的收款码（P15）：设置 / 清除
        router.put("$PREFIX/me/pay-qr") { ctx ->
            val user = ctx.requireUser()
            okBody(me.setPayQr(user.email, ctx.decodeBody<PayQrBody>()), ctx.requestId)
        }
        // 文件直传（P15）：开票 → PUT 原始字节 → 带签名读回
        router.post("$PREFIX/files/upload-ticket") { ctx ->
            val user = ctx.requireUser()
            okBody(files.ticket(user.email, ctx.decodeBody<UploadTicketBody>()), ctx.requestId)
        }
        router.put("$PREFIX/files/{id}") { ctx ->
            val user = ctx.requireUser()
            okBody(files.put(user.email, ctx.param("id"), ctx.rawBody(FileStore.MAX_BYTES)), ctx.requestId)
        }
        router.get("$PREFIX/files/{id}") { ctx ->
            val id = ctx.param("id")
            val record = files.meta(id) ?: throw ApiException(ApiCodes.NOT_FOUND, "文件不存在", status = 404)
            // 两种放行方式：签名 URL（img/Coil）或有效登录令牌（App 内下载）
            val signed = files.verifySignature(id, ctx.query("sig"))
            if (!signed) {
                runCatching { ctx.requireUser() }.getOrElse {
                    throw ApiException(ApiCodes.FORBIDDEN, "链接已失效，请重新打开", status = 403)
                }
            }
            val bytes = files.read(id) ?: throw ApiException(ApiCodes.NOT_FOUND, "文件还没上传完成", status = 404)
            ctx.asBinary(bytes, record.mime, "private, max-age=3600")
        }

        // ==================================================================================
        // P18：客户端更新（公开接口 —— 登录前也要能查到，坏掉的地址不该把人卡在登录页）
        // ==================================================================================
        router.get("$PREFIX/app/update") { ctx ->
            okBody(
                appReleases.update(
                    channel = ctx.query("channel") ?: AppReleaseStore.CHANNEL_STABLE,
                    clientVersionCode = ctx.queryInt("versionCode", 0),
                    origin = ctx.origin(),
                ),
                ctx.requestId,
            )
        }
        // 后台上传的 APK 本体：公开下载（浏览器 / 第三方下载器直接取，不带后台 cookie）
        router.get("$PREFIX/app/download/{file}") { ctx ->
            val id = ctx.param("file").substringBefore('.')
            val bytes = appReleases.apk(id)
                ?: throw ApiException(ApiCodes.NOT_FOUND, "安装包不存在或还没上传", status = 404)
            ctx.asBinary(bytes, "application/vnd.android.package-archive", "public, max-age=300")
        }

        // ---------------------------------------------------------------- 健康检查（公开）        // 不查库、不鉴权：给 Docker healthcheck / 负载均衡用，避免「加了后台口令 → 健康检查 401 → 容器被判定不健康」
        router.get("$PREFIX/health") { ctx ->
            okBody(
                kotlinx.serialization.json.buildJsonObject {
                    put("status", "ok")
                    put("time", java.time.OffsetDateTime.now().toString())
                },
                ctx.requestId,
            )
        }

        // ---------------------------------------------------------------- 宿舍
        router.post("$PREFIX/dorms") { ctx ->
            okBody(dorm.create(ctx.requireUser().email, ctx.decodeBody<CreateDormBody>()), ctx.requestId)
        }
        router.post("$PREFIX/dorms/join") { ctx ->
            okBody(dorm.join(ctx.requireUser().email, ctx.decodeBody<JoinDormBody>()), ctx.requestId)
        }
        router.get("$PREFIX/dorms/current") { ctx ->
            okBody(dorm.current(ctx.requireUser().email), ctx.requestId)
        }
        router.patch("$PREFIX/dorms/current") { ctx ->
            okBody(dorm.rename(ctx.requireUser().email, ctx.decodeBody<RenameDormBody>()), ctx.requestId)
        }
        router.get("$PREFIX/dorms/current/members") { ctx ->
            okBody(dorm.members(ctx.requireUser().email), ctx.requestId)
        }
        router.delete("$PREFIX/dorms/current/members/{memberId}") { ctx ->
            val user = ctx.requireUser()
            okBody(dorm.removeMember(user.email, ctx.param("memberId")), ctx.requestId)
        }
        router.post("$PREFIX/dorms/current/leader") { ctx ->
            okBody(dorm.transferLeader(ctx.requireUser().email, ctx.decodeBody<TransferLeaderBody>()), ctx.requestId)
        }

        // 邀请码有效期（只有宿舍长；邀请码字符串不变，只是重新签发时间）
        router.patch("$PREFIX/dorms/current/invite") { ctx ->
            okBody(dorm.patchInvite(ctx.requireUser().email, ctx.decodeBody<InviteTtlBody>()), ctx.requestId)
        }

        // 多学期：旧单学期接口保留（GET 当前学期 / PUT 更新最新一份）
        router.get("$PREFIX/dorms/current/term") { ctx ->
            okBody(dorm.term(ctx.requireUser().email), ctx.requestId)
        }
        router.put("$PREFIX/dorms/current/term") { ctx ->
            okBody(dorm.updateTerm(ctx.requireUser().email, ctx.decodeBody<UpdateTermBody>()), ctx.requestId)
        }
        router.get("$PREFIX/dorms/current/terms") { ctx ->
            okBody(dorm.terms(ctx.requireUser().email), ctx.requestId)
        }
        router.post("$PREFIX/dorms/current/terms") { ctx ->
            okBody(dorm.createTerm(ctx.requireUser().email, ctx.decodeBody<CreateTermBody>()), ctx.requestId)
        }
        router.patch("$PREFIX/dorms/current/terms/{id}") { ctx ->
            okBody(dorm.patchTerm(ctx.requireUser().email, ctx.param("id"), ctx.decodeBody<PatchTermBody>()), ctx.requestId)
        }
        router.delete("$PREFIX/dorms/current/terms/{id}") { ctx ->
            dorm.deleteTerm(ctx.requireUser().email, ctx.param("id"))
            okEmptyObject(ctx.requestId)
        }

        // 宿舍管理审计（只读；没有写接口）
        router.get("$PREFIX/dorms/current/audit") { ctx ->
            val user = ctx.requireUser()
            okBody(
                dorm.audit(
                    viewerEmail = user.email,
                    limit = ctx.queryInt("limit", DEFAULT_AUDIT_LIMIT),
                    cursor = ctx.query("cursor"),
                    type = ctx.query("type"),
                ),
                ctx.requestId,
            )
        }

        // ---------------------------------------------------------------- 账单
        router.get("$PREFIX/expenses") { ctx ->
            val user = ctx.requireUser()
            okBody(
                expense.list(
                    viewerEmail = user.email,
                    limit = ctx.queryInt("limit", DEFAULT_LIMIT),
                    cursor = ctx.query("cursor"),
                    tz = ctx.query("tz").orEmpty(),
                    // P15：全部 / 未还 / 待确认 / 已还
                    settle = ctx.query("settle"),
                ),
                ctx.requestId,
            )
        }
        // P16：谁欠谁多少（未还账单按分摊人头拆开）
        router.get("$PREFIX/expenses/debts") { ctx ->
            okBody(expense.debts(ctx.requireUser().email), ctx.requestId)
        }
        router.post("$PREFIX/expenses") { ctx ->
            val user = ctx.requireUser()
            okBody(
                expense.create(
                    viewerEmail = user.email,
                    idempotencyKey = ctx.header("Idempotency-Key"),
                    body = ctx.decodeBody<CreateExpenseBody>(),
                ),
                ctx.requestId,
            )
        }
        router.get("$PREFIX/expenses/summary") { ctx ->
            val user = ctx.requireUser()
            okBody(
                expense.summary(
                    viewerEmail = user.email,
                    period = ctx.query("period") ?: "month",
                    tz = ctx.query("tz").orEmpty(),
                    // period=term 时可用 termId 指定某一份学期；缺省 = 当前学期
                    termId = ctx.query("termId"),
                ),
                ctx.requestId,
            )
        }
        router.get("$PREFIX/expenses/{id}") { ctx ->
            okBody(expense.detail(ctx.requireUser().email, ctx.param("id")), ctx.requestId)
        }
        router.patch("$PREFIX/expenses/{id}") { ctx ->
            val user = ctx.requireUser()
            // 先拿原始 JSON：客户端不得提交版本数据（version/hash/prevHash/...）
            val rawBody = ctx.jsonBody()
            val body = ctx.decodeBody<UpdateExpenseBody>()
            okBody(expense.patch(user.email, ctx.param("id"), body, rawBody), ctx.requestId)
        }
        router.post("$PREFIX/expenses/{id}/revoke") { ctx ->
            val user = ctx.requireUser()
            val body = ctx.decodeBody<VersionBody>()
            okBody(expense.revoke(user.email, ctx.param("id"), body.expectedVersion), ctx.requestId)
        }
        router.post("$PREFIX/expenses/{id}/restore") { ctx ->
            val user = ctx.requireUser()
            val body = ctx.decodeBody<VersionBody>()
            okBody(expense.restore(user.email, ctx.param("id"), body.expectedVersion), ctx.requestId)
        }
        router.get("$PREFIX/expenses/{id}/history") { ctx ->
            val user = ctx.requireUser()
            okBody(
                expense.history(
                    viewerEmail = user.email,
                    id = ctx.param("id"),
                    limit = ctx.queryInt("limit", DEFAULT_LIMIT),
                    cursor = ctx.query("cursor"),
                    order = ctx.query("order"),
                ),
                ctx.requestId,
            )
        }
        router.get("$PREFIX/expenses/{id}/verify") { ctx ->
            okBody(expense.verify(ctx.requireUser().email, ctx.param("id")), ctx.requestId)
        }

        // ------------------------------------------- 附件与还款（P15：凭据 / 已还·未还）
        router.post("$PREFIX/expenses/{id}/attachments") { ctx ->
            val user = ctx.requireUser()
            okBody(expense.attach(user.email, ctx.param("id"), ctx.decodeBody<AttachFileBody>()), ctx.requestId)
        }
        router.delete("$PREFIX/expenses/{id}/attachments/{attachmentId}") { ctx ->
            val user = ctx.requireUser()
            okBody(
                expense.detach(user.email, ctx.param("id"), ctx.param("attachmentId")),
                ctx.requestId,
            )
        }
        router.post("$PREFIX/expenses/{id}/settle/request") { ctx ->
            val user = ctx.requireUser()
            okBody(
                expense.requestSettle(user.email, ctx.param("id"), ctx.decodeBody<SettleRequestBody>()),
                ctx.requestId,
            )
        }
        router.post("$PREFIX/expenses/{id}/settle/confirm") { ctx ->
            okBody(expense.confirmSettle(ctx.requireUser().email, ctx.param("id")), ctx.requestId)
        }
        router.post("$PREFIX/expenses/{id}/settle/reject") { ctx ->
            val user = ctx.requireUser()
            okBody(
                expense.rejectSettle(user.email, ctx.param("id"), ctx.decodeBody<SettleRejectBody>()),
                ctx.requestId,
            )
        }
        // P16：一键催收（写宿舍审计，对方下次打开能看到）
        router.post("$PREFIX/expenses/{id}/remind") { ctx ->
            okBody(expense.remind(ctx.requireUser().email, ctx.param("id")), ctx.requestId)
        }
        // 还款中心（主页「还款」）：我该还的 / 等我审核的 / 我提交的，一次拉完
        router.get("$PREFIX/settlements/mine") { ctx ->
            okBody(expense.repayments(ctx.requireUser().email), ctx.requestId)
        }

        // ------------------------------------------------------------ 学校名单
        router.get("$PREFIX/schools/catalog") { ctx -> okBody(school.catalog(), ctx.requestId) }
        router.get("$PREFIX/schools/middle") { ctx -> okElement(school.middle(), ctx.requestId) }
        router.get("$PREFIX/schools/university") { ctx -> okElement(school.university(), ctx.requestId) }

        // ------------------------------------------------------------ 实时通道
        router.get("$PREFIX/realtime") {
            throw ApiException(
                code = ApiCodes.REALTIME_NOT_IMPLEMENTED,
                message = "WebSocket 实时通道本期未实现（客户端仍走 MockRealtimeClient）",
                status = 501,
            )
        }

        // ------------------------------------------------------------ 后台登录（P16：账号密码）
        // 登录页是服务端渲染的小 HTML：不依赖 app.js（那时还没 cookie），断网也能开
        router.get("/login") { ctx -> ctx.asHtml(AdminLoginPage.html()) }
        router.post("$PREFIX/admin/session") { ctx ->
            // 表单（浏览器）与 JSON（脚本）都收
            val username = ctx.formField("username") ?: ctx.jsonFieldOrNull("username").orEmpty()
            val password = ctx.formField("password") ?: ctx.jsonFieldOrNull("password").orEmpty()
            val account = adminAccounts.authenticate(username, password)
            if (account == null) {
                val message = "账号或密码不正确"
                if (ctx.header("Content-Type")?.contains("json") == true) {
                    ctx.asText(
                        """{"code":${ApiCodes.BAD_CREDENTIALS},"message":"$message","data":null}""",
                        "application/json; charset=utf-8",
                        401,
                    )
                } else {
                    ctx.asHtml(AdminLoginPage.html(message, username), 401)
                }
            } else {
                val sessionId = adminSessions.create(account.id, account.username, account.role)
                ctx.addResponseHeader(
                    "Set-Cookie",
                    "${AdminSessionStore.COOKIE}=$sessionId; Path=/; HttpOnly; SameSite=Lax; Max-Age=${AdminSessionStore.TTL_HOURS * 3600}",
                )
                if (ctx.header("Content-Type")?.contains("json") == true) {
                    okBody(account.toAdminAccountDto(), ctx.requestId)
                } else {
                    ctx.redirect("/")
                }
            }
        }
        router.delete("$PREFIX/admin/session") { ctx ->
            adminSessions.revoke(ctx.header("X-Admin-Session"))
            ctx.addResponseHeader(
                "Set-Cookie",
                "${AdminSessionStore.COOKIE}=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0",
            )
            okEmptyObject(ctx.requestId)
        }
        // 当前登录的后台管理员（侧栏显示名字 / 隐藏「账号管理」入口用）
        router.get("$PREFIX/admin/me") { ctx ->
            val session = ctx.requireAdmin()
            okBody(
                AdminMeDto(
                    id = session?.accountId.orEmpty(),
                    username = session?.username ?: ctx.adminActorName(),
                    role = session?.role ?: "super",
                    isSuper = session?.isSuper ?: true,
                ),
                ctx.requestId,
            )
        }

        // ---------------------------------------------------- 管理员账号管理（仅超级管理员，P16）
        router.get("$PREFIX/admin/accounts") { ctx ->
            ctx.requireSuper()
            okBody(AdminAccountListDto(items = adminAccounts.all().map { it.toAdminAccountDto() }), ctx.requestId)
        }
        router.post("$PREFIX/admin/accounts") { ctx ->
            ctx.requireSuper()
            val body = ctx.decodeBody<AdminCreateAccountBody>()
            val username = body.username.trim()
            if (username.length < 2) throw ApiException(ApiCodes.BAD_PARAM, "账号至少 2 个字符")
            if (adminAccounts.byUsername(username) != null) {
                throw ApiException(ApiCodes.EMAIL_TAKEN, "这个账号已经存在")
            }
            val generated = body.password.trim().ifEmpty { AdminAccountStore.randomPassword(16) }
            if (generated.length < 6) throw ApiException(ApiCodes.BAD_PARAM, "密码至少 6 位")
            val account = adminAccounts.create(
                username = username,
                password = generated,
                displayName = body.displayName,
                role = body.role,
            )
            okBody(
                account.toAdminAccountDto().copy(initialPassword = generated.takeIf { body.password.isBlank() }),
                ctx.requestId,
            )
        }
        router.patch("$PREFIX/admin/accounts/{id}") { ctx ->
            val session = ctx.requireSuper()
            val id = ctx.param("id")
            val body = ctx.decodeBody<AdminUpdateAccountBody>()
            val target = adminAccounts.byId(id) ?: throw ApiException(ApiCodes.NOT_FOUND, "账号不存在", 404)
            // 初始超管（CoNest）是每次启动内存生成的：不允许改密码 / 降级 / 禁用
            if (adminAccounts.isBootstrap(id)) {
                throw ApiException(
                    ApiCodes.FORBIDDEN,
                    "初始超级管理员由服务端每次启动生成，不能改密码、降级或禁用（要常驻账号请新建一个）",
                    403,
                )
            }
            // 不能把自己降级 / 禁用，避免把自己锁在门外
            if (session != null && session.accountId == id) {
                if (body.role != null && body.role != "super") {
                    throw ApiException(ApiCodes.FORBIDDEN, "不能把自己降级成普通管理员", 403)
                }
                if (body.disabled == true) throw ApiException(ApiCodes.FORBIDDEN, "不能禁用自己", 403)
            }
            // 最后一个超管不能被降级/禁用/删除
            if (target.isSuper && (body.role == "admin" || body.disabled == true) && adminAccounts.superCount() <= 1) {
                throw ApiException(ApiCodes.FORBIDDEN, "至少要保留一个可用的超级管理员", 403)
            }
            val updated = adminAccounts.update(
                id = id,
                displayName = body.displayName,
                role = body.role,
                disabled = body.disabled,
                password = body.password?.takeIf { it.isNotBlank() },
            ) ?: throw ApiException(ApiCodes.NOT_FOUND, "账号不存在", 404)
            if (body.disabled == true || !body.password.isNullOrBlank()) adminSessions.revokeAccount(id)
            okBody(updated.toAdminAccountDto(), ctx.requestId)
        }
        router.delete("$PREFIX/admin/accounts/{id}") { ctx ->
            val session = ctx.requireSuper()
            val id = ctx.param("id")
            val target = adminAccounts.byId(id) ?: throw ApiException(ApiCodes.NOT_FOUND, "账号不存在", 404)
            if (adminAccounts.isBootstrap(id)) {
                throw ApiException(
                    ApiCodes.FORBIDDEN,
                    "初始超级管理员不能删除（它每次启动重新生成，重启服务端即可换密码）",
                    403,
                )
            }
            if (session != null && session.accountId == id) {
                throw ApiException(ApiCodes.FORBIDDEN, "不能删除自己", 403)
            }
            if (target.isSuper && adminAccounts.superCount() <= 1) {
                throw ApiException(ApiCodes.FORBIDDEN, "至少要保留一个超级管理员", 403)
            }
            adminAccounts.delete(id)
            adminSessions.revokeAccount(id)
            okEmptyObject(ctx.requestId)
        }

        // ------------------------------------------------------------ 管理后台（无鉴权）
        // `/` 与 `/api/v1/...` 段数不同，这里是完整匹配，不会被前缀路由吞掉。
        // 页面 = 原生 HTML/CSS/JS（`server/src/main/resources/web/`），零 CDN 依赖。
        router.get("/") { ctx -> ctx.asText(admin.html(), "text/html; charset=utf-8") }
        // 前端资源：index.html 里用相对路径引用（app.css / app.js / favicon.svg）
        router.get("/app.css") { ctx ->
            ctx.asText(admin.asset("app.css") ?: "", admin.contentTypeOf("app.css"))
        }
        router.get("/app.js") { ctx ->
            ctx.asText(admin.asset("app.js") ?: "", admin.contentTypeOf("app.js"))
        }
        // 运营扩展页（邮箱系统 / 宿舍与用户 / 账单审计）的业务脚本
        router.get("/admin-extras.js") { ctx ->
            ctx.asText(admin.asset("admin-extras.js") ?: "", admin.contentTypeOf("admin-extras.js"))
        }
        // 兼容 /assets/<file> 形式（便于以后拆多个资源文件）
        router.get("/assets/{file}") { ctx ->
            val file = ctx.param("file")
            val body = admin.asset(file)
                ?: throw ApiException(ApiCodes.NOT_FOUND, "静态资源不存在：$file", status = 404)
            ctx.asText(body, admin.contentTypeOf(file))
        }
        router.get("/favicon.svg") { ctx ->
            ctx.asText(admin.asset("favicon.svg") ?: "", "image/svg+xml")
        }
        // 浏览器仍可能请求 /favicon.ico：回空响应，免得日志里刷 404
        router.get("/favicon.ico") { ctx -> ctx.asText("", "image/x-icon") }

        router.get("/api/v1/admin/overview") { ctx -> okBody(admin.overview(), ctx.requestId) }
        router.get("/api/v1/admin/dorms") { ctx ->
            okBody(
                admin.dormList(
                    limit = ctx.queryInt("limit", DEFAULT_AUDIT_LIMIT),
                    cursor = ctx.query("cursor"),
                    query = ctx.query("q"),
                ),
                ctx.requestId,
            )
        }
        router.get("/api/v1/admin/users") { ctx ->
            okBody(
                admin.userList(
                    limit = ctx.queryInt("limit", DEFAULT_AUDIT_LIMIT),
                    cursor = ctx.query("cursor"),
                    query = ctx.query("q"),
                ),
                ctx.requestId,
            )
        }
        router.get("/api/v1/admin/expenses") { ctx ->
            okBody(
                admin.expenseList(
                    limit = ctx.queryInt("limit", DEFAULT_AUDIT_LIMIT),
                    cursor = ctx.query("cursor"),
                    query = ctx.query("q"),
                    status = ctx.query("status"),
                ),
                ctx.requestId,
            )
        }
        router.get("/api/v1/admin/audit") { ctx ->
            okBody(
                admin.auditList(
                    limit = ctx.queryInt("limit", DEFAULT_AUDIT_LIMIT),
                    cursor = ctx.query("cursor"),
                    type = ctx.query("type"),
                ),
                ctx.requestId,
            )
        }
        router.get("/api/v1/admin/endpoints") { ctx -> okBody(admin.endpoints(), ctx.requestId) }
        router.get("/api/v1/admin/schools") { ctx -> okBody(school.catalog(), ctx.requestId) }
        // 后台「学校名单」页：把 2.6 万条按类型 + 关键字分页列出来（不再只给计数）
        router.get("/api/v1/admin/schools/items") { ctx ->
            okBody(
                school.page(
                    type = ctx.query("type") ?: "university",
                    query = ctx.query("q"),
                    limit = ctx.queryInt("limit", DEFAULT_AUDIT_LIMIT),
                    cursor = ctx.query("cursor"),
                ),
                ctx.requestId,
            )
        }

        // ---------------------------------------------------- 邮箱系统（配置 / 模板 / 日志）
        router.get("/api/v1/admin/mail") { ctx -> okBody(mail.overview(), ctx.requestId) }
        router.put("/api/v1/admin/mail/config") { ctx ->
            okBody(
                mail.updateConfig(ctx.decodeBody<AdminMailConfigBody>(), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }
        router.put("/api/v1/admin/mail/template") { ctx ->
            okBody(
                mail.updateTemplate(ctx.decodeBody<AdminMailTemplateBody>(), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }
        router.post("/api/v1/admin/mail/preview") { ctx ->
            okBody(mail.preview(ctx.decodeBody<AdminMailPreviewBody>()), ctx.requestId)
        }
        router.post("/api/v1/admin/mail/test") { ctx ->
            okBody(mail.testSend(ctx.decodeBody<AdminMailTestBody>(), ctx.clientIp, ctx.requestId), ctx.requestId)
        }
        router.post("/api/v1/admin/mail/code") { ctx ->
            okBody(mail.issueManually(ctx.decodeBody<AdminMailIssueBody>(), ctx.clientIp, ctx.requestId), ctx.requestId)
        }
        router.get("/api/v1/admin/mail/logs") { ctx ->
            okBody(
                mail.logs(
                    limit = ctx.queryInt("limit", DEFAULT_AUDIT_LIMIT),
                    cursor = ctx.query("cursor"),
                    kind = ctx.query("kind"),
                    email = ctx.query("email"),
                    query = ctx.query("q"),
                ),
                ctx.requestId,
            )
        }
        router.get("/api/v1/admin/mail/codes") { ctx ->
            okBody(
                mail.codes(
                    includeInactive = ctx.query("all") == "1",
                    limit = ctx.queryInt("limit", DEFAULT_AUDIT_LIMIT),
                ),
                ctx.requestId,
            )
        }
        router.delete("/api/v1/admin/mail/codes/{id}") { ctx ->
            mail.invalidate(ctx.param("id"), ctx.clientIp, ctx.requestId)
            okEmptyObject(ctx.requestId)
        }
        router.delete("/api/v1/admin/mail/logs") { ctx ->
            val removed = mail.clearLogs(ctx.query("kind"), ctx.clientIp, ctx.requestId)
            okBody(kotlinx.serialization.json.buildJsonObject { put("removed", removed) }, ctx.requestId)
        }

        // ------------------------------------------- 宿舍管理（写操作：建 / 改名 / 归档 / 拉人）
        router.post("/api/v1/admin/dorms") { ctx ->
            okBody(ops.createDorm(ctx.decodeBody<AdminCreateDormBody>(), ctx.clientIp, ctx.requestId), ctx.requestId)
        }
        router.get("/api/v1/admin/dorms/{id}") { ctx -> okBody(ops.dormDetail(ctx.param("id")), ctx.requestId) }
        router.patch("/api/v1/admin/dorms/{id}") { ctx ->
            okBody(
                ops.patchDorm(ctx.param("id"), ctx.decodeBody<AdminPatchDormBody>(), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }
        router.post("/api/v1/admin/dorms/{id}/members") { ctx ->
            okBody(
                ops.addMember(ctx.param("id"), ctx.decodeBody<AdminAddMemberBody>(), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }
        router.delete("/api/v1/admin/dorms/{id}/members/{userId}") { ctx ->
            okBody(
                ops.removeMember(ctx.param("id"), ctx.param("userId"), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }
        router.post("/api/v1/admin/dorms/{id}/leader") { ctx ->
            okBody(
                ops.transferLeader(ctx.param("id"), ctx.decodeBody<AdminTransferLeaderBody>(), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }
        router.post("/api/v1/admin/dorms/{id}/invite") { ctx ->
            okBody(
                ops.patchInvite(ctx.param("id"), ctx.decodeBody<AdminInviteBody>(), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }

        // --------------------------------------------------- 用户管理（建号 / 改资料 / 禁用 / 换宿舍）
        router.post("/api/v1/admin/users") { ctx ->
            okBody(ops.createUser(ctx.decodeBody<AdminCreateUserBody>(), ctx.clientIp, ctx.requestId), ctx.requestId)
        }
        router.get("/api/v1/admin/users/{id}") { ctx -> okBody(ops.userDetail(ctx.param("id")), ctx.requestId) }
        router.patch("/api/v1/admin/users/{id}") { ctx ->
            okBody(
                ops.patchUser(ctx.param("id"), ctx.decodeBody<AdminPatchUserBody>(), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }
        router.post("/api/v1/admin/users/{id}/password") { ctx ->
            okBody(
                ops.resetPassword(ctx.param("id"), ctx.decodeBody<AdminResetPasswordBody>(), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }
        router.post("/api/v1/admin/users/{id}/dorm") { ctx ->
            okBody(
                ops.moveUser(ctx.param("id"), ctx.decodeBody<AdminMoveUserBody>(), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }

        // ----------------------------------- 账单审计（按宿舍分组 + commit + 后台改账 / 重写历史）
        router.get("/api/v1/admin/ledger") { ctx -> okBody(ops.ledger(), ctx.requestId) }
        router.get("/api/v1/admin/ledger/{dormId}") { ctx ->
            okBody(
                ops.ledgerOfDorm(
                    dormId = ctx.param("dormId"),
                    limit = ctx.queryInt("limit", DEFAULT_AUDIT_LIMIT),
                    cursor = ctx.query("cursor"),
                    query = ctx.query("q"),
                    status = ctx.query("status"),
                    includeCommits = ctx.query("commits") == "1",
                ),
                ctx.requestId,
            )
        }
        router.get("/api/v1/admin/expenses/{id}") { ctx -> okBody(ops.billDetail(ctx.param("id")), ctx.requestId) }
        router.patch("/api/v1/admin/expenses/{id}") { ctx ->
            okBody(
                ops.patchBill(ctx.param("id"), ctx.decodeBody<AdminPatchBillBody>(), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }
        router.post("/api/v1/admin/expenses/{id}/revoke") { ctx ->
            val body = ctx.decodeBody<AdminBillActionBody>()
            okBody(ops.revokeBill(ctx.param("id"), body.reason, ctx.clientIp, ctx.requestId), ctx.requestId)
        }
        router.post("/api/v1/admin/expenses/{id}/restore") { ctx ->
            val body = ctx.decodeBody<AdminBillActionBody>()
            okBody(ops.restoreBill(ctx.param("id"), body.reason, ctx.clientIp, ctx.requestId), ctx.requestId)
        }
        router.post("/api/v1/admin/expenses/{id}/rewrite") { ctx ->
            okBody(
                ops.rewriteCommit(ctx.param("id"), ctx.decodeBody<AdminRewriteCommitBody>(), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }
        router.post("/api/v1/admin/expenses/{id}/tags") { ctx ->
            okBody(
                ops.setTags(ctx.param("id"), ctx.decodeBody<AdminBillTagsBody>(), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }
        router.get("/api/v1/admin/audit-ops") { ctx ->
            okBody(
                ops.auditOps(
                    limit = ctx.queryInt("limit", DEFAULT_AUDIT_LIMIT),
                    cursor = ctx.query("cursor"),
                    action = ctx.query("action"),
                    targetType = ctx.query("targetType"),
                    query = ctx.query("q"),
                ),
                ctx.requestId,
            )
        }

        // ==================================================================================
        // P16：审计可编辑 / 可删除 / 可清空（客户端仍只读；后台管理员操作，全部留运营审计）
        // ==================================================================================
        router.get("/api/v1/admin/dorm-events") { ctx ->
            okBody(
                ops.dormEventPage(
                    type = ctx.query("type"),
                    query = ctx.query("q"),
                    limit = ctx.queryInt("limit", DEFAULT_AUDIT_LIMIT),
                    cursor = ctx.query("cursor"),
                ),
                ctx.requestId,
            )
        }
        router.patch("/api/v1/admin/dorm-events/{id}") { ctx ->
            okBody(
                ops.editDormEvent(
                    ctx.param("id"), ctx.decodeBody<AdminAuditPatchBody>(),
                    ctx.adminActorName(), ctx.clientIp, ctx.requestId,
                ),
                ctx.requestId,
            )
        }
        router.delete("/api/v1/admin/dorm-events/{id}") { ctx ->
            ops.deleteDormEvent(ctx.param("id"), ctx.clientIp, ctx.requestId)
            okEmptyObject(ctx.requestId)
        }
        router.delete("/api/v1/admin/dorm-events") { ctx ->
            val removed = ops.clearDormEvents(ctx.query("type"), ctx.clientIp, ctx.requestId)
            okBody(AdminClearResultDto(removed = removed), ctx.requestId)
        }

        // 运营审计：编辑 / 删除 / 清空只给超级管理员
        router.patch("/api/v1/admin/audit-ops/{id}") { ctx ->
            ctx.requireSuper()
            okBody(ops.editAdminAudit(ctx.param("id"), ctx.decodeBody<AdminAuditPatchBody>()), ctx.requestId)
        }
        router.delete("/api/v1/admin/audit-ops/{id}") { ctx ->
            ctx.requireSuper()
            ops.deleteAdminAudit(ctx.param("id"))
            okEmptyObject(ctx.requestId)
        }
        router.delete("/api/v1/admin/audit-ops") { ctx ->
            ctx.requireSuper()
            val removed = ops.clearAdminAudits(
                action = ctx.query("action"),
                targetType = ctx.query("targetType"),
                actor = ctx.adminActorName(),
            )
            okBody(AdminClearResultDto(removed = removed), ctx.requestId)
        }

        // 版本链 commit：删一版 / 清空历史（都会重算整条链，verify 仍通过）
        router.delete("/api/v1/admin/expenses/{id}/commits/{version}") { ctx ->
            val version = ctx.param("version").toIntOrNull()
                ?: throw ApiException(ApiCodes.BAD_PARAM, "version 必须是数字")
            okBody(ops.deleteCommit(ctx.param("id"), version, ctx.clientIp, ctx.requestId), ctx.requestId)
        }
        router.delete("/api/v1/admin/expenses/{id}/commits") { ctx ->
            okBody(ops.clearCommits(ctx.param("id"), ctx.clientIp, ctx.requestId), ctx.requestId)
        }

        // ==================================================================================
        // P16：默认头像（后台上传 → 下发；客户端 `GET /avatars/presets` 里就能选到）
        // ==================================================================================
        router.get("/api/v1/admin/avatars") { ctx ->
            val items = avatars.all().map { it.toAdminAvatarDto(avatars) }
            okBody(AdminAvatarListDto(version = avatars.version(), items = items), ctx.requestId)
        }
        router.post("/api/v1/admin/avatars") { ctx ->
            val body = ctx.decodeBody<AdminAvatarCreateBody>()
            val bytes = avatars.decodeBase64(body.dataBase64)
            val item = avatars.add(name = body.name, bytes = bytes, mime = body.mime)
            okBody(item.toAdminAvatarDto(avatars), ctx.requestId)
        }
        router.patch("/api/v1/admin/avatars/{id}") { ctx ->
            val body = ctx.decodeBody<AdminAvatarPatchBody>()
            val item = avatars.update(ctx.param("id"), body.name, body.enabled, body.order)
                ?: throw ApiException(ApiCodes.NOT_FOUND, "头像不存在", status = 404)
            okBody(item.toAdminAvatarDto(avatars), ctx.requestId)
        }
        router.delete("/api/v1/admin/avatars/{id}") { ctx ->
            if (!avatars.delete(ctx.param("id"))) {
                throw ApiException(ApiCodes.NOT_FOUND, "头像不存在", status = 404)
            }
            okEmptyObject(ctx.requestId)
        }
        router.post("/api/v1/admin/avatars/publish") { ctx ->
            val version = avatars.publish()
            okBody(kotlinx.serialization.json.buildJsonObject { put("version", version) }, ctx.requestId)
        }

        // ==================================================================================
        // P18：客户端更新管理（后台「开发 → 客户端更新」页）
        // ==================================================================================
        router.get("/api/v1/admin/app") { ctx ->
            ctx.requireAdmin()
            okBody(appReleases.state(ctx.origin()), ctx.requestId)
        }
        router.patch("/api/v1/admin/app/settings") { ctx ->
            ctx.requireAdmin()
            val body = ctx.decodeBody<AppUpdateSettingsBody>()
            okBody(
                appReleases.saveSettings(
                    enabled = body.enabled,
                    endpointUrl = body.endpointUrl,
                    minSupportedVersionCode = body.minSupportedVersionCode,
                    origin = ctx.origin(),
                ),
                ctx.requestId,
            )
        }
        router.post("/api/v1/admin/app/releases") { ctx ->
            ctx.requireAdmin()
            okBody(appReleases.create(ctx.decodeBody<AppReleaseCreateBody>(), ctx.origin()), ctx.requestId)
        }
        router.patch("/api/v1/admin/app/releases/{id}") { ctx ->
            ctx.requireAdmin()
            okBody(
                appReleases.patch(ctx.param("id"), ctx.decodeBody<AppReleasePatchBody>(), ctx.origin()),
                ctx.requestId,
            )
        }
        router.delete("/api/v1/admin/app/releases/{id}") { ctx ->
            ctx.requireAdmin()
            appReleases.delete(ctx.param("id"))
            okEmptyObject(ctx.requestId)
        }
        // 上传 APK：原始字节（不是 multipart），单包 ≤200 MB
        router.put("/api/v1/admin/app/releases/{id}/apk") { ctx ->
            ctx.requireAdmin()
            val bytes = ctx.rawBody(AppReleaseStore.MAX_APK_BYTES)
            okBody(appReleases.putApk(ctx.param("id"), bytes, ctx.origin()), ctx.requestId)
        }
        router.post("/api/v1/admin/app/build") { ctx ->
            ctx.requireAdmin()
            val body = ctx.decodeBody<AppBuildBody>()
            okBody(appReleases.build(body, ctx.origin()), ctx.requestId)
        }
        router.get("/api/v1/admin/app/builds") { ctx ->
            ctx.requireAdmin()
            okBody(appReleases.builds(), ctx.requestId)
        }

        // ==================================================================================
        // P18.1：清空所有数据（侧栏最下面的「重置整个服务端」，只有超管能点）
        // ==================================================================================
        router.get("/api/v1/admin/reset/preview") { ctx ->
            ctx.requireSuper()
            val preview = dataReset.preview()
            okBody(
                AdminResetResultDto(
                    users = preview.users,
                    dorms = preview.dorms,
                    expenses = preview.expenses,
                    dormEvents = preview.dormEvents,
                    adminAudits = preview.adminAudits,
                    mailEntries = preview.mailEntries,
                    files = preview.files,
                    avatars = preview.avatars,
                    appReleases = preview.appReleases,
                    message = "下面是将要清掉的规模（点确认前不会动任何数据）",
                ),
                ctx.requestId,
            )
        }
        router.post("/api/v1/admin/reset") { ctx ->
            ctx.requireSuper()
            val body = ctx.decodeBody<AdminResetBody>()
            val result = dataReset.reset(
                request = ResetRequest(
                    confirm = body.confirm,
                    includeAppReleases = body.includeAppReleases,
                    includeAdminAudit = body.includeAdminAudit,
                ),
                actor = ctx.adminActorName(),
                clientIp = ctx.clientIp,
            )
            okBody(
                AdminResetResultDto(
                    ok = result.ok,
                    users = result.users,
                    dorms = result.dorms,
                    expenses = result.expenses,
                    dormEvents = result.dormEvents,
                    adminAudits = result.adminAudits,
                    mailEntries = result.mailEntries,
                    files = result.files,
                    avatars = result.avatars,
                    appReleases = result.appReleases,
                    message = result.message,
                ),
                ctx.requestId,
            )
        }

        // ------------------------------------------------------- Web 终端（容器内 shell）
        router.get("/api/v1/admin/terminal") { ctx ->
            okBody(terminal.info(ctx.adminSessionId ?: "ops-terminal"), ctx.requestId)
        }
        router.post("/api/v1/admin/terminal/exec") { ctx ->
            okBody(
                terminal.exec(
                    ctx.adminSessionId ?: "ops-terminal",
                    ctx.decodeBody<AdminTerminalExecBody>(),
                    ctx.clientIp,
                    ctx.requestId,
                ),
                ctx.requestId,
            )
        }
    }

    private const val DEFAULT_LIMIT = 20
    private const val DEFAULT_AUDIT_LIMIT = 50
}
