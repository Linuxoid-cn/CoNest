package com.kernixdev.conest.server.http

import com.kernixdev.conest.server.service.AuthService
import com.kernixdev.conest.server.service.DormService
import com.kernixdev.conest.server.service.ExpenseService
import com.kernixdev.conest.server.service.MeService
import com.kernixdev.conest.server.service.SchoolService

/**
 * 全部路由（`docs/api.md` 的 `/api/v1` 前缀）。
 *
 * 这里只做「取参数 → 调 service → 包 envelope」三件事；业务校验、错误码、权限判断都在 service 层，
 * 处理器保持一屏可读，接口清单和 `docs/api.md` 对照就能检查完。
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
    ) {
        // ---------------------------------------------------------------- 认证
        router.post("$PREFIX/auth/email/code") { ctx ->
            okBody(auth.sendEmailCode(ctx.decodeBody<EmailCodeBody>().email), ctx.requestId)
        }
        router.post("$PREFIX/auth/register") { ctx ->
            okBody(auth.register(ctx.decodeBody<RegisterBody>()), ctx.requestId)
        }
        router.post("$PREFIX/auth/login") { ctx ->
            okBody(auth.login(ctx.decodeBody<LoginBody>()), ctx.requestId)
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
        router.get("$PREFIX/dorms/current/term") { ctx ->
            okBody(dorm.term(ctx.requireUser().email), ctx.requestId)
        }
        router.put("$PREFIX/dorms/current/term") { ctx ->
            okBody(dorm.updateTerm(ctx.requireUser().email, ctx.decodeBody<UpdateTermBody>()), ctx.requestId)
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
    }

    private const val DEFAULT_LIMIT = 20
}
