package com.kernixdev.conest.server.http

import com.kernixdev.conest.server.service.AdminOpsService
import com.kernixdev.conest.server.service.AdminService
import com.kernixdev.conest.server.service.AuthService
import com.kernixdev.conest.server.service.DormService
import com.kernixdev.conest.server.service.ExpenseService
import com.kernixdev.conest.server.service.MailService
import com.kernixdev.conest.server.service.MeService
import com.kernixdev.conest.server.service.SchoolService
import com.kernixdev.conest.server.service.TerminalService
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
        router.post("$PREFIX/files/upload-ticket") { ctx ->
            ctx.requireUser()
            okBody(me.uploadTicket(ctx.decodeBody<UploadTicketBody>()), ctx.requestId)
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
                ),
                ctx.requestId,
            )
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

        // ------------------------------------------------------- Web 终端（容器内 shell）
        router.get("/api/v1/admin/terminal") { ctx -> okBody(terminal.info(), ctx.requestId) }
        router.post("/api/v1/admin/terminal/exec") { ctx ->
            okBody(
                terminal.exec(ctx.decodeBody<AdminTerminalExecBody>(), ctx.clientIp, ctx.requestId),
                ctx.requestId,
            )
        }
    }

    private const val DEFAULT_LIMIT = 20
    private const val DEFAULT_AUDIT_LIMIT = 50
}
