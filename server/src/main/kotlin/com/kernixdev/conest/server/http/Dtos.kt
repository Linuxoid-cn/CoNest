package com.kernixdev.conest.server.http

import kotlinx.serialization.Serializable

// ============================================================================================
// 出参 DTO：字段名与 `docs/api.md`、客户端 `core/net/dto/*` 逐一对齐
// （客户端用 kotlinx.serialization 按名解析，多一个少一个都会出问题）。
// ============================================================================================

/** 用户资料（`GET /me`、会话里的 `user`）。`school` 来自离线名单，可为空。 */
@Serializable
data class MeDto(
    val id: String = "",
    val email: String = "",
    val nickname: String = "",
    val avatarUrl: String? = null,
    val school: String? = null,
    /** 我的收款码（相对路径，P15）；没设置过为 null。 */
    val payQrUrl: String? = null,
)

/** 注册 / 登录 / 刷新的统一会话响应（`docs/api.md` §2.2）。 */
@Serializable
data class AuthSessionDto(
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresIn: Long = 0,
    val user: MeDto? = null,
)

/** `POST /auth/email/code` 响应：冷却秒数 + 投递情况（`devCode` 仅本地联调开）。 */
@Serializable
data class EmailCodeDto(
    val cooldownSeconds: Long = 60,
    /** 是否成功投递（捕获模式也算 true，因为验证码已经可用）。 */
    val delivered: Boolean = true,
    /** `smtp` / `capture`。 */
    val channel: String = "",
    val expiresInSeconds: Long = 0,
    /** 仅 `exposeCodeInResponse = true` 时出现，客户端可忽略（`ignoreUnknownKeys`）。 */
    val devCode: String? = null,
)

/** 内置头像（服务端真实渲染的 PNG，`/api/v1/avatars/preset/{n}.png`）。 */
@Serializable
data class AvatarPresetDto(
    val id: String = "",
    /** 相对路径（客户端拼 baseUrl 后交给 Coil）。 */
    val url: String = "",
    val name: String = "",
)

/** `GET /avatars/presets` 响应。 */
@Serializable
data class AvatarPresetsDto(
    val items: List<AvatarPresetDto> = emptyList(),
)

/**
 * `POST /files/upload-ticket` 响应。
 *
 * `fileId` + `uploadUrl`（相对路径，客户端拼 baseUrl 后 PUT 原始字节）是本服务端自己的直传；
 * `fileUrl` 是**可以直接显示**的带签名相对路径（头像 / 收款码 / 凭据都用它）。
 */
@Serializable
data class UploadTicketDto(
    val fileId: String = "",
    val uploadUrl: String = "",
    val method: String = "PUT",
    val headers: Map<String, String> = emptyMap(),
    val fileUrl: String = "",
    val maxBytes: Long = 0L,
    val expiresAt: String? = null,
)

/**
 * 宿舍信息。`role` 是**当前登录者**的角色（`leader` / `member`）。
 *
 * 邀请码有效期三件套：
 * - [inviteCodeIssuedAt] 签发时间（`PATCH /dorms/current/invite` 时以「当前时间」重新签发，
 *   **邀请码字符串本身不变**）；
 * - [inviteCodeTtlSeconds] 有效期秒数，`null` = 永久有效（老数据默认也是永久）；
 * - [inviteCodeExpiresAt] = `issuedAt + ttl`，`null` 表示永久有效（客户端直接判断它即可）。
 */
@Serializable
data class DormDto(
    val id: String = "",
    val name: String = "",
    val inviteCode: String = "",
    val inviteCodeIssuedAt: String = "",
    val inviteCodeTtlSeconds: Long? = null,
    val inviteCodeExpiresAt: String? = null,
    val memberCount: Int = 0,
    val createdAt: String = "",
    val role: String? = null,
    val leaderId: String = "",
    val leaderName: String = "",
)

/** 宿舍成员（`GET /dorms/current/members` 的一项）。 */
@Serializable
data class DormMemberDto(
    val id: String = "",
    val nickname: String = "",
    val avatarUrl: String? = null,
    val joinedAt: String = "",
    /** 这个成员是不是当前宿舍长（P15：默认由宿舍长垫付，客户端据此选默认付款人）。 */
    val isLeader: Boolean = false,
    /** 该成员的收款码（相对路径，P15）；没设置为 null。 */
    val payQrUrl: String? = null,
)

/** 成员列表响应：`joinedAt` 升序，同时间按 `id`。 */
@Serializable
data class MemberListDto(
    val items: List<DormMemberDto> = emptyList(),
)

/**
 * 一份学期（一个宿舍可以有多份）。
 *
 * `id` 形如 `term_<uuid8>`，由服务端生成；老数据（单学期时代）没有 id，
 * 加载时会自动补一个（见 `DormStore` 的迁移逻辑）。
 * 未配置任何学期时 `GET /dorms/current/term` 仍返回**全空串**的 TermDto（不是 `data:null`）。
 */
@Serializable
data class TermDto(
    val id: String = "",
    val name: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val updatedAt: String? = null,
    val updatedBy: String? = null,
)

/** `GET /dorms/current/terms`：按 `startDate` 升序。 */
@Serializable
data class TermListDto(
    val items: List<TermDto> = emptyList(),
)

/** `POST /dorms/current/terms`。 */
@Serializable
data class CreateTermBody(
    val name: String = "",
    val startDate: String = "",
    val endDate: String = "",
)

/** `PATCH /dorms/current/terms/{id}`：只带要改的字段；`null` / 缺省 = 不改（不是清空）。 */
@Serializable
data class PatchTermBody(
    val name: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
)

/** `PATCH /dorms/current/invite`：`ttlSeconds = null`（或缺省）= 永久有效。 */
@Serializable
data class InviteTtlBody(
    val ttlSeconds: Long? = null,
)

/** 一条宿舍管理审计事件（append-only，客户端只读）。 */
@Serializable
data class DormEventDto(
    val id: String = "",
    val dormId: String = "",
    val dormName: String = "",
    val type: String = "",
    val actorId: String = "",
    val actorName: String = "",
    val targetId: String = "",
    val targetName: String = "",
    val detail: String = "",
    val createdAt: String = "",
)

/** `GET /dorms/current/audit`：`createdAt` 倒序，游标 `idx:<offset>`（无更多为 `null`）。 */
@Serializable
data class DormAuditDto(
    val items: List<DormEventDto> = emptyList(),
    val nextCursor: String? = null,
)

/** `GET /me/removed` 的一项：我被哪个宿舍移除、什么时候、被谁。 */
@Serializable
data class RemovedDormDto(
    val dormId: String = "",
    val dormName: String = "",
    val removedAt: String = "",
    val removedBy: String = "",
)

/** `GET /me/removed`：最近 5 条，倒序；没有 → 空数组。 */
@Serializable
data class RemovedDormListDto(
    val items: List<RemovedDormDto> = emptyList(),
)

// ---------------------------------------------------------------------------------------------
// 仪表盘（`GET /` 的 HTML 与 `GET /api/v1/admin/overview` 的 JSON 同源同值）
// ---------------------------------------------------------------------------------------------

/** 计数卡片：用户 / 宿舍 / 账单 / commit 总数 / 审计事件数 / 邮件验证码与日志。 */
@Serializable
data class AdminCountsDto(
    val users: Int = 0,
    val dorms: Int = 0,
    val expenses: Int = 0,
    val commits: Int = 0,
    val auditEvents: Int = 0,
    val mailCodes: Int = 0,
    val mailLogs: Int = 0,
    val adminAuditEvents: Int = 0,
)

/** 路由表的一行。 */
@Serializable
data class AdminRouteDto(
    val method: String = "",
    val path: String = "",
)

/** 一个存储文件（路径 + 大小）。 */
@Serializable
data class AdminStoreFileDto(
    val name: String = "",
    val path: String = "",
    val sizeBytes: Long = 0L,
    val exists: Boolean = false,
)

/** 计数的日序列（管理后台「近 14 天」柱状图）：某天的账单笔数与合计（分）。 */
@Serializable
data class AdminDayPointDto(
    val date: String = "",
    val count: Int = 0,
    val amountMinor: Long = 0L,
)

/** `GET /api/v1/admin/overview`（无鉴权，仅本机/内网使用）。 */
@Serializable
data class AdminOverviewDto(
    val version: String = "",
    val startedAt: String = "",
    val now: String = "",
    val uptimeSeconds: Long = 0,
    val uptime: String = "",
    val host: String = "",
    val port: Int = 0,
    val dataDir: String = "",
    val counts: AdminCountsDto = AdminCountsDto(),
    val series: List<AdminDayPointDto> = emptyList(),
    val recentEvents: List<DormEventDto> = emptyList(),
    val routes: List<AdminRouteDto> = emptyList(),
    val stores: List<AdminStoreFileDto> = emptyList(),
    /** 运行环境（发行版 / 内核 / shell / 容器 / 运行时长），系统状态页复用。 */
    val system: AdminSystemInfoDto = AdminSystemInfoDto(),
    /** 数据文件地图（带用途说明，概览与系统页共用）。 */
    val dataFiles: List<AdminDataFileDto> = emptyList(),
)

/** 管理后台：宿舍列表项（`uid` 是给运营看的短编号，`id` 是内部主键）。 */
@Serializable
data class AdminDormItemDto(
    val id: String = "",
    val uid: String = "",
    val name: String = "",
    val inviteCode: String = "",
    val leaderName: String = "",
    val memberCount: Int = 0,
    val termsCount: Int = 0,
    val createdAt: String = "",
    val inviteExpiresAt: String? = null,
    val billCount: Int = 0,
    val archived: Boolean = false,
)

/** `GET /api/v1/admin/dorms`。 */
@Serializable
data class AdminDormListDto(
    val items: List<AdminDormItemDto> = emptyList(),
    val nextCursor: String? = null,
    val total: Int = 0,
)

/** 管理后台：用户列表项（只读，不含密码相关字段）。 */
@Serializable
data class AdminUserItemDto(
    val id: String = "",
    val email: String = "",
    val nickname: String = "",
    val school: String? = null,
    val avatarUrl: String? = null,
    val dormName: String? = null,
    val dormId: String? = null,
    val dormUid: String? = null,
    val disabled: Boolean = false,
    val createdAt: String = "",
)

/** `GET /api/v1/admin/users`。 */
@Serializable
data class AdminUserListDto(
    val items: List<AdminUserItemDto> = emptyList(),
    val nextCursor: String? = null,
    val total: Int = 0,
)

/** 管理后台：账单列表项（只读，跨宿舍）。 */
@Serializable
data class AdminExpenseItemDto(
    val id: String = "",
    val dormName: String = "",
    val amountMinor: Long = 0L,
    val currency: String = "CNY",
    val note: String = "",
    val category: String = "",
    val status: String = "active",
    val version: Int = 1,
    val historyCount: Int = 0,
    val payerName: String = "",
    val occurredAt: String = "",
    val createdAt: String = "",
)

/** `GET /api/v1/admin/expenses`。 */
@Serializable
data class AdminExpenseListDto(
    val items: List<AdminExpenseItemDto> = emptyList(),
    val nextCursor: String? = null,
    val total: Int = 0,
)

/** `GET /api/v1/admin/audit`（全站审计，只读）。 */
@Serializable
data class AdminAuditListDto(
    val items: List<DormEventDto> = emptyList(),
    val nextCursor: String? = null,
    val total: Int = 0,
)

/** 接口实验室的一行：路径 + 归属 + 实现状态 + 用途说明。 */
@Serializable
data class AdminEndpointDto(
    val method: String = "",
    val path: String = "",
    val scope: String = "",
    /** `real` 已实现 / `stub` 占位 / `not_implemented` 未实现。 */
    val status: String = "real",
    /** 一句话用途（`EndpointCatalog`，新增路由必须补）。 */
    val desc: String = "",
    /** 谁在调：客户端 / 管理后台 / 运维。 */
    val audience: String = "",
)

/** `GET /api/v1/admin/endpoints`。 */
@Serializable
data class AdminEndpointListDto(
    val items: List<AdminEndpointDto> = emptyList(),
)

// ---------------------------------------------------------------- 后台管理员账号（P16）

/** 当前登录的后台管理员（`GET /api/v1/admin/me`）。 */
@Serializable
data class AdminMeDto(
    val id: String = "",
    val username: String = "",
    val role: String = "admin",
    val isSuper: Boolean = false,
)

/** 一个后台管理员账号（**不含密码哈希**）。 */
@Serializable
data class AdminAccountDto(
    val id: String = "",
    val username: String = "",
    val displayName: String = "",
    val role: String = "admin",
    val isSuper: Boolean = false,
    val disabled: Boolean = false,
    val createdAt: String = "",
    val updatedAt: String = "",
    val lastLoginAt: String? = null,
    val mustChangePassword: Boolean = false,
    /** 只有「新建时没填密码、由服务端生成」这一种情况会带回来一次。 */
    val initialPassword: String? = null,
    /**
     * `true` = 每次启动重生成密码的**初始超级管理员**（`CoNest`）。
     *
     * 它不在 `admin_accounts.json` 里、也不能被删除 / 改密 / 禁用 / 降级，
     * 后台页面据此把它的操作按钮置灰并给出说明。
     */
    val bootstrap: Boolean = false,
)

@Serializable
data class AdminAccountListDto(
    val items: List<AdminAccountDto> = emptyList(),
)

/** `POST /api/v1/admin/accounts`（仅超管）。 */
@Serializable
data class AdminCreateAccountBody(
    val username: String = "",
    val displayName: String = "",
    /** `super` / `admin`。 */
    val role: String = "admin",
    /** 空 = 服务端随机生成 16 位，并在响应里回一次。 */
    val password: String = "",
)

/** `PATCH /api/v1/admin/accounts/{id}`（仅超管；`null` = 不改）。 */
@Serializable
data class AdminUpdateAccountBody(
    val displayName: String? = null,
    val role: String? = null,
    val disabled: Boolean? = null,
    val password: String? = null,
)

// ---------------------------------------------------------------- 默认头像库（P16）

/** 后台「默认头像」列表的一项。 */
@Serializable
data class AdminAvatarDto(
    val id: String = "",
    val name: String = "",
    val url: String = "",
    val mime: String = "image/png",
    val sizeBytes: Long = 0L,
    val enabled: Boolean = true,
    val order: Int = 0,
    val createdAt: String = "",
)

@Serializable
data class AdminAvatarListDto(
    val version: Int = 1,
    val items: List<AdminAvatarDto> = emptyList(),
)

/** `POST /api/v1/admin/avatars`：base64 上传（≤2 MB），后台表单用。 */
@Serializable
data class AdminAvatarCreateBody(
    val name: String = "",
    val mime: String = "image/png",
    /** 可带 `data:image/png;base64,` 前缀。 */
    val dataBase64: String = "",
)

/** `PATCH /api/v1/admin/avatars/{id}`。 */
@Serializable
data class AdminAvatarPatchBody(
    val name: String? = null,
    val enabled: Boolean? = null,
    val order: Int? = null,
)

// ---------------------------------------------------------------- 审计编辑 / 清空（P16）

/** `PATCH /api/v1/admin/audit/{id}` / `{id}` 为审计事件 id。 */
@Serializable
data class AdminAuditPatchBody(
    val detail: String? = null,
    val type: String? = null,
)

/** 清空审计的返回：删掉了多少条。 */
@Serializable
data class AdminClearResultDto(
    val removed: Int = 0,
)

/** 后台「宿舍审计」跨宿舍分页（P16）。 */
@Serializable
data class AdminDormEventListDto(
    val items: List<com.kernixdev.conest.server.store.StoredDormEvent> = emptyList(),
    val nextCursor: String? = null,
    val total: Int = 0,
)

/**
 * 「谁欠谁多少」（P16，客户端 `GET /expenses/debts`）。
 *
 * 只统计**未还**（`unsettled` + `pending`）且未作废的账单：把每笔账单按分摊人头拆开，
 * 每一条表示「from 该给 to 多少」。不分摊的账 = 其余成员各摊一份（与 App 的口径一致：
 * 账单页按人均分展示）。
 */
@Serializable
data class DebtItemDto(
    val fromMemberId: String = "",
    val fromName: String = "",
    val toMemberId: String = "",
    val toName: String = "",
    val currency: String = "CNY",
    val amountMinor: Long = 0L,
    val count: Int = 0,
)

@Serializable
data class DebtListDto(
    val items: List<DebtItemDto> = emptyList(),
)

/** 分摊里的一行：谁、应付多少分。 */
@Serializable
data class ExpenseSplitDto(
    val memberId: String = "",
    val memberName: String = "",
    val amountMinor: Long = 0L,
)

/** 一条账单（列表 / 详情 / 写操作的统一出参）。 */
@Serializable
data class ExpenseDto(
    val id: String = "",
    val amountMinor: Long = 0L,
    val currency: String = "CNY",
    val note: String = "",
    val payerId: String = "",
    val payerName: String = "",
    val occurredAt: String = "",
    val createdAt: String = "",
    val updatedAt: String = "",
    val version: Int = 1,
    val headHash: String? = null,
    val historyCount: Int = 0,
    val status: String = "active",
    val lastOp: String = "",
    val category: String = "",
    val splits: List<ExpenseSplitDto> = emptyList(),
    /** 还款状态（已还 / 未还 / 待确认）：P15 新增，不参与版本链。 */
    val settlement: ExpenseSettlementDto = ExpenseSettlementDto(),
    /** 凭据 / 小票等附件（P15 新增，不参与版本链；单笔最多 6 个、单个 ≤5 MB）。 */
    val attachments: List<ExpenseAttachmentDto> = emptyList(),
)

/**
 * 账单的还款状态（P15）。默认「未还」，付款人即垫付人。
 *
 * 流转：`unsettled` →（欠款人点「我已转账」并附凭据）`pending` →（付款人确认）`settled`；
 * 付款人也可以驳回回 `unsettled`。作废的账不参与结算。
 */
@Serializable
data class ExpenseSettlementDto(
    /** `unsettled` / `pending` / `settled`。 */
    val status: String = "unsettled",
    val settledAt: String? = null,
    val settledByEmail: String = "",
    val settledByName: String = "",
    /** 发起「我已还」的时间 / 人。 */
    val requestedAt: String? = null,
    val requestedByEmail: String = "",
    val requestedByName: String = "",
    /** 欠款人留言（「微信转了 87.9」之类）。 */
    val requestNote: String = "",
    /** 转账凭据（文件相对路径，可能为空）。 */
    val proofUrl: String? = null,
    val proofName: String = "",
    /** 付款人驳回的原因。 */
    val rejectReason: String = "",
    val rejectedAt: String? = null,
)

/** 账单附件（P15）：支付凭据 / 小票 / 截图。 */
@Serializable
data class ExpenseAttachmentDto(
    val id: String = "",
    val name: String = "",
    val mime: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    /** 相对路径（`/api/v1/files/xxx?sig=...`），客户端拼上自己的 baseUrl 即可显示。 */
    val url: String = "",
    val uploadedByEmail: String = "",
    val uploadedByName: String = "",
    val createdAt: String = "",
    /** 是否图片（客户端决定画缩略图还是文件条）。 */
    val isImage: Boolean = false,
)

// ---------------------------------------------------------------- 还款中心（主页「还款」）

/**
 * 还款中心的一条（`GET /api/v1/settlements/mine`）。
 *
 * `direction` 决定这条落在哪个分组，也决定按钮：
 * - `pay`：我该还的 → 客户端给「还款」按钮（提交申请）；
 * - `review`：我垫付、别人提交了申请 → 客户端给「确认收款 / 驳回」（**只有垫付人能审核**）；
 * - `waiting`：我提交的 → 只显示「等 XX 审核」。
 */
@Serializable
data class RepaymentItemDto(
    val expenseId: String = "",
    val note: String = "",
    val currency: String = "CNY",
    /** 账单总额。 */
    val amountMinor: Long = 0L,
    /** 我这一份（`pay` 有意义；其它方向为 0）。 */
    val myShareMinor: Long = 0L,
    val payerId: String = "",
    val payerName: String = "",
    /** 垫付人的收款码（没有就为空，客户端隐藏「看收款码」）。 */
    val payerPayQrUrl: String? = null,
    /** `unsettled` / `pending`。 */
    val status: String = "unsettled",
    /** `pay` / `review` / `waiting`。 */
    val direction: String = "pay",
    val occurredAt: String = "",
    val requestedAt: String? = null,
    val requestedByName: String = "",
    val requestNote: String = "",
    val proofUrl: String? = null,
    /** 上一次被驳回的原因（重新提交前给个上下文）。 */
    val rejectReason: String = "",
)

/** `GET /api/v1/settlements/mine` 响应：三个分组 + 「我还欠多少」。 */
@Serializable
data class RepaymentOverviewDto(
    val items: List<RepaymentItemDto> = emptyList(),
    /** 我该还的合计（按币种，不做汇率换算）。 */
    val owesTotals: List<CurrencyTotalDto> = emptyList(),
    val toPayCount: Int = 0,
    val toReviewCount: Int = 0,
    val waitingCount: Int = 0,
) {
    val toPay: List<RepaymentItemDto> get() = items.filter { it.direction == "pay" }
    val toReview: List<RepaymentItemDto> get() = items.filter { it.direction == "review" }
    val waiting: List<RepaymentItemDto> get() = items.filter { it.direction == "waiting" }
}

/** `GET /expenses` 响应：`occurredAt` 倒序，`nextCursor == null` 表示没有更多。 */
@Serializable
data class ExpenseListDto(
    val items: List<ExpenseDto> = emptyList(),
    val nextCursor: String? = null,
)

/** commit 的变更描述：`op` = create / edit / revoke / restore，`fields` 按字段名升序。 */
@Serializable
data class ExpenseChangeDto(
    val op: String = "create",
    val fields: List<String> = emptyList(),
)

/** commit 的快照（固定五项，`docs/expense-versions.md` §2.1）。 */
@Serializable
data class ExpenseSnapshotDto(
    val amountMinor: Long = 0L,
    val currency: String = "CNY",
    val note: String = "",
    val occurredAt: String = "",
    val payerId: String = "",
)

/** 一条版本历史（`GET /expenses/{id}/history`）。 */
@Serializable
data class ExpenseCommitDto(
    val version: Int = 0,
    val hash: String = "",
    val prevHash: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val createdAt: String = "",
    /** `user`（用户自己操作）/ `admin`（管理后台远程操作）。客户端据此显示「后台作废」。 */
    val origin: String = "user",
    /** 后台动作填写的原因；用户动作留空。 */
    val reason: String = "",
    val change: ExpenseChangeDto = ExpenseChangeDto(),
    val snapshot: ExpenseSnapshotDto = ExpenseSnapshotDto(),
)

/** 版本历史响应：默认 version 倒序，`order=asc` 升序。 */
@Serializable
data class ExpenseHistoryDto(
    val items: List<ExpenseCommitDto> = emptyList(),
    val nextCursor: String? = null,
)

/** `GET /expenses/{id}/verify` 响应。 */
@Serializable
data class ExpenseVerifyDto(
    val valid: Boolean = false,
    val checkedVersions: Int = 0,
    val brokenAtVersion: Int? = null,
)

/** 统计里的一行：某币种的合计与笔数。 */
@Serializable
data class CurrencyTotalDto(
    val currency: String = "",
    val totalMinor: Long = 0L,
    val count: Int = 0,
)

/** `GET /expenses/summary` 响应。 */
@Serializable
data class ExpenseSummaryDto(
    val period: String = "month",
    val start: String = "",
    val end: String = "",
    val totals: List<CurrencyTotalDto> = emptyList(),
    val fallback: Boolean = false,
    /** 同一区间内**还没还**的合计（P15：「我这个月还欠多少」）。 */
    val unsettledTotals: List<CurrencyTotalDto> = emptyList(),
    /** 同一区间内待付款人确认的笔数（P15）。 */
    val pendingCount: Int = 0,
    /** 同一区间内已还清的笔数（P15）。 */
    val settledCount: Int = 0,
)

/** `GET /schools/catalog` 响应。 */
@Serializable
data class SchoolCatalogDto(
    val version: Int = 1,
    val middleCount: Int = 0,
    val universityCount: Int = 0,
    val updatedAt: String? = null,
)

/** 学校名单里的一条（与 assets 同结构：`name / province / city / initial`）。 */
@Serializable
data class SchoolEntryDto(
    val name: String = "",
    val province: String = "",
    val city: String = "",
    val initial: String = "",
)

/**
 * `GET /api/v1/admin/schools/items` 响应：后台「学校名单」页真正把学校名列出来。
 *
 * - `type`：`middle` / `university`；
 * - `total`：这份名单的总条数；`matched`：命中关键字后的条数（没搜索时两者相等）；
 * - `nextCursor`：`idx:<offset>`，为空表示到底了。
 */
@Serializable
data class SchoolPageDto(
    val type: String = "university",
    val total: Int = 0,
    val matched: Int = 0,
    val items: List<SchoolEntryDto> = emptyList(),
    val nextCursor: String? = null,
)

// ============================================================================================
// 入参 DTO：只解析客户端真正会传的字段；缺失字段走默认值 → 由业务层给出准确错误码。
// ============================================================================================

/** `POST /auth/email/code`。 */
@Serializable
data class EmailCodeBody(
    val email: String = "",
    val purpose: String = "",
)

/** `POST /auth/register`。 */
@Serializable
data class RegisterBody(
    val email: String = "",
    val password: String = "",
    val code: String = "",
    val nickname: String = "",
)

/** `POST /auth/login`。 */
@Serializable
data class LoginBody(
    val email: String = "",
    val password: String = "",
    val code: String = "",
)

/** `POST /auth/refresh`。 */
@Serializable
data class RefreshBody(
    val refreshToken: String = "",
)

/** `PATCH /me`：`null` = 不修改（不是清空）。 */
@Serializable
data class UpdateMeBody(
    val nickname: String? = null,
    val avatarUrl: String? = null,
    val school: String? = null,
)

/** `POST /files/upload-ticket`。 */
@Serializable
data class UploadTicketBody(
    /** `avatar` / `pay_qr` / `expense_attachment`。 */
    val purpose: String = "",
    val contentType: String = "",
    val sizeBytes: Long = 0L,
    /** 原始文件名（展示用，也会用来兜底推断 MIME）。 */
    val name: String = "",
)

/** `POST /expenses/{id}/attachments`：把已上传的文件挂到账单上。 */
@Serializable
data class AttachFileBody(
    val fileId: String = "",
    val name: String = "",
    val mime: String = "",
    val sizeBytes: Long = 0L,
)

/** `POST /expenses/{id}/settle/request`：欠款人点「我已转账」。 */
@Serializable
data class SettleRequestBody(
    val proofFileId: String = "",
    val note: String = "",
)

/** `POST /expenses/{id}/settle/reject`：付款人驳回。 */
@Serializable
data class SettleRejectBody(
    val reason: String = "",
)

/** `PUT /me/pay-qr`：设置 / 清除我的收款码（`fileId` 空 = 清除）。 */
@Serializable
data class PayQrBody(
    val fileId: String = "",
)

/** `POST /dorms`。 */
@Serializable
data class CreateDormBody(
    val name: String = "",
)

/** `POST /dorms/join`。 */
@Serializable
data class JoinDormBody(
    val inviteCode: String = "",
)

/** `PATCH /dorms/current`：改宿舍名（只有宿舍长）。 */
@Serializable
data class RenameDormBody(
    val name: String = "",
)

/** `POST /dorms/current/leader`。 */
@Serializable
data class TransferLeaderBody(
    val memberId: String = "",
)

/** `PUT /dorms/current/term`。 */
@Serializable
data class UpdateTermBody(
    val name: String = "",
    val startDate: String = "",
    val endDate: String = "",
)

/** `POST /expenses`。`occurredAt` 缺省为服务端当前时间。 */
@Serializable
data class CreateExpenseBody(
    val amountMinor: Long = 0L,
    val currency: String = "CNY",
    val note: String = "",
    val payerId: String = "",
    val occurredAt: String = "",
    val category: String = "",
    val splitMemberIds: List<String> = emptyList(),
)

/**
 * `PATCH /expenses/{id}`：只带要改的字段。
 *
 * `null` = 不改；`note = ""` 与 `splitMemberIds = []` 是「显式清空/取消分摊」。
 */
@Serializable
data class UpdateExpenseBody(
    val expectedVersion: Int = -1,
    val amountMinor: Long? = null,
    val currency: String? = null,
    val note: String? = null,
    val payerId: String? = null,
    val occurredAt: String? = null,
    val category: String? = null,
    val splitMemberIds: List<String>? = null,
)

/** `POST /expenses/{id}/revoke` 与 `/restore` 共用：只需要 `expectedVersion`。 */
@Serializable
data class VersionBody(
    val expectedVersion: Int = -1,
)
