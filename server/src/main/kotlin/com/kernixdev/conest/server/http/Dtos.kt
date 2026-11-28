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

/** 内置头像（stub：只固定 url，服务端没有静态资源）。 */
@Serializable
data class AvatarPresetDto(
    val id: String = "",
    val url: String = "",
)

/** `GET /avatars/presets` 响应。 */
@Serializable
data class AvatarPresetsDto(
    val items: List<AvatarPresetDto> = emptyList(),
)

/** `POST /files/upload-ticket` 响应（stub：模拟 OpenList 直传票据）。 */
@Serializable
data class UploadTicketDto(
    val uploadUrl: String = "",
    val method: String = "PUT",
    val headers: Map<String, String> = emptyMap(),
    val fileUrl: String = "",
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
)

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
)

/** `GET /schools/catalog` 响应。 */
@Serializable
data class SchoolCatalogDto(
    val version: Int = 1,
    val middleCount: Int = 0,
    val universityCount: Int = 0,
    val updatedAt: String? = null,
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
    val purpose: String = "",
    val contentType: String = "",
    val sizeBytes: Long = 0L,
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
