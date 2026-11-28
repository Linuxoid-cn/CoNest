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

/** `POST /auth/email/code` 响应：冷却秒数。 */
@Serializable
data class EmailCodeDto(
    val cooldownSeconds: Long = 60,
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
 */
@Serializable
data class DormDto(
    val id: String = "",
    val name: String = "",
    val inviteCode: String = "",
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

/** 学期配置（未配置时字段全是空串，`data` 不为 null）。 */
@Serializable
data class TermDto(
    val name: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val updatedAt: String? = null,
    val updatedBy: String? = null,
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
