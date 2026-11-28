package com.kernixdev.conest.server.http

import com.kernixdev.conest.server.store.StoredAdminAudit
import com.kernixdev.conest.server.store.StoredMailCode
import com.kernixdev.conest.server.store.StoredMailLog
import kotlinx.serialization.Serializable

// ============================================================================================
// 运营后台扩展接口的出/入参（邮件系统 · 宿舍/用户管理 · 账单审计）
//
// 这些 DTO 只服务 `GET /` 那个原生管理后台，客户端（Android）不消费它们，
// 所以字段可以按后台页面需要来设计；命名仍与既有 DTO 保持一致（camelCase + 默认值）。
// ============================================================================================

// ---------------------------------------------------------------------------------------------
// 邮件系统
// ---------------------------------------------------------------------------------------------

/** 一条占位符说明（模板编辑器里点一下就插到光标处）。 */
@Serializable
data class AdminMailPlaceholderDto(
    val key: String = "",
    val desc: String = "",
)

/** `GET /api/v1/admin/mail` 的 `config` 段。密码只给「有没有配」，**不回传明文**。 */
@Serializable
data class AdminMailConfigDto(
    val enabled: Boolean = false,
    val host: String = "",
    val port: Int = 465,
    val security: String = "ssl",
    val username: String = "",
    val passwordSet: Boolean = false,
    val fromAddress: String = "",
    val fromName: String = "CoNest",
    val replyTo: String = "",
    val testMode: Boolean = true,
    val testTarget: String = "",
    val codeLength: Int = 6,
    val codeTtlSeconds: Long = 600,
    val cooldownSeconds: Long = 60,
    val dailyLimitPerEmail: Int = 10,
    val maxAttempts: Int = 5,
    val acceptUniversalCode: Boolean = false,
    val exposeCodeInResponse: Boolean = true,
    val updatedAt: String = "",
    /** `smtp`（真发）/ `capture`（只落日志）。 */
    val mode: String = "capture",
    /** 配置是否足够发起一次真实发送。 */
    val smtpReady: Boolean = false,
    /** 配置层面的提醒（不阻断保存）。 */
    val warnings: List<String> = emptyList(),
)

/** 模板编辑器需要的全部信息。 */
@Serializable
data class AdminMailTemplateDto(
    val subject: String = "",
    val text: String = "",
    val html: String = "",
    val updatedAt: String = "",
    val placeholders: List<AdminMailPlaceholderDto> = emptyList(),
    val unknownPlaceholders: List<String> = emptyList(),
)

/** 邮件系统的计数（邮箱页顶部四个小卡）。 */
@Serializable
data class AdminMailStatsDto(
    val activeCodes: Int = 0,
    val totalCodes: Int = 0,
    val issuedToday: Int = 0,
    val sentToday: Int = 0,
    val failedToday: Int = 0,
    val verifiedToday: Int = 0,
    val rejectedToday: Int = 0,
    val logCount: Int = 0,
    val lastIssuedAt: String? = null,
    val lastVerifiedAt: String? = null,
    val lastFailureAt: String? = null,
)

/** `GET /api/v1/admin/mail`：配置 + 模板 + 计数，一屏拿全。 */
@Serializable
data class AdminMailOverviewDto(
    val config: AdminMailConfigDto = AdminMailConfigDto(),
    val template: AdminMailTemplateDto = AdminMailTemplateDto(),
    val stats: AdminMailStatsDto = AdminMailStatsDto(),
    val kinds: List<String> = emptyList(),
)

/** `GET /api/v1/admin/mail/logs`：大框里的日志（`at` 倒序，游标 `idx:<offset>`）。 */
@Serializable
data class AdminMailLogListDto(
    val items: List<StoredMailLog> = emptyList(),
    val nextCursor: String? = null,
    val total: Int = 0,
)

/** `GET /api/v1/admin/mail/codes`：在途 / 最近的验证码。 */
@Serializable
data class AdminMailCodeListDto(
    val items: List<StoredMailCode> = emptyList(),
    val total: Int = 0,
)

/** `PUT /api/v1/admin/mail/config`：只带要改的字段；`password` 空串 = 保持原密码。 */
@Serializable
data class AdminMailConfigBody(
    val enabled: Boolean? = null,
    val host: String? = null,
    val port: Int? = null,
    val security: String? = null,
    val username: String? = null,
    val password: String? = null,
    val fromAddress: String? = null,
    val fromName: String? = null,
    val replyTo: String? = null,
    val testMode: Boolean? = null,
    val testTarget: String? = null,
    val codeLength: Int? = null,
    val codeTtlSeconds: Long? = null,
    val cooldownSeconds: Long? = null,
    val dailyLimitPerEmail: Int? = null,
    val maxAttempts: Int? = null,
    val acceptUniversalCode: Boolean? = null,
    val exposeCodeInResponse: Boolean? = null,
)

/** `PUT /api/v1/admin/mail/template`。 */
@Serializable
data class AdminMailTemplateBody(
    val subject: String? = null,
    val text: String? = null,
    val html: String? = null,
)

/** `POST /api/v1/admin/mail/preview`：纯渲染，不发信、不写日志。 */
@Serializable
data class AdminMailPreviewBody(
    val subject: String? = null,
    val text: String? = null,
    val html: String? = null,
)

@Serializable
data class AdminMailPreviewDto(
    val subject: String = "",
    val text: String = "",
    val html: String = "",
    val unknownPlaceholders: List<String> = emptyList(),
)

/** `POST /api/v1/admin/mail/test`：发一封测试信（走当前模板或自定义正文）。 */
@Serializable
data class AdminMailTestBody(
    val target: String = "",
    val purpose: String = "manual",
    val subject: String? = null,
    val text: String? = null,
    val html: String? = null,
    /** true = 用当前模板渲染；false = 只用 [subject] / [text] / [html]。 */
    val useTemplate: Boolean = true,
)

/** 测试发送结果。 */
@Serializable
data class AdminMailSendResultDto(
    val ok: Boolean = false,
    val channel: String = "",
    val deliveredTo: String = "",
    val message: String = "",
    val durationMs: Long = 0,
    val code: String? = null,
)

/** `POST /api/v1/admin/mail/code`：管理员替某人手动签发验证码（可选发送）。 */
@Serializable
data class AdminMailIssueBody(
    val email: String = "",
    val purpose: String = "register",
    val send: Boolean = true,
)

// ---------------------------------------------------------------------------------------------
// 宿舍 / 用户管理（写操作）
// ---------------------------------------------------------------------------------------------

/** `POST /api/v1/admin/dorms`：后台建宿舍，可直接指定宿舍长（已有账号）。 */
@Serializable
data class AdminCreateDormBody(
    val name: String = "",
    val leaderEmail: String = "",
    val note: String = "",
)

/** `PATCH /api/v1/admin/dorms/{id}`：改名 / 归档（归档 = 解散，账单与审计保留）。 */
@Serializable
data class AdminPatchDormBody(
    val name: String? = null,
    val archived: Boolean? = null,
    val note: String? = null,
)

/** `POST /api/v1/admin/dorms/{id}/members`：把用户加进宿舍；[move] = 先从原宿舍移出。 */
@Serializable
data class AdminAddMemberBody(
    val email: String = "",
    val move: Boolean = true,
)

/** `POST /api/v1/admin/dorms/{id}/leader`。 */
@Serializable
data class AdminTransferLeaderBody(
    val memberId: String = "",
)

/** `POST /api/v1/admin/dorms/{id}/invite`：`ttlSeconds = null` = 永久；`rotate = true` 同时换新码。 */
@Serializable
data class AdminInviteBody(
    val ttlSeconds: Long? = null,
    val rotate: Boolean = false,
)

/** 宿舍成员（后台详情页）。 */
@Serializable
data class AdminDormMemberDto(
    val userId: String = "",
    val email: String = "",
    val nickname: String = "",
    val avatarUrl: String? = null,
    val joinedAt: String = "",
    val isLeader: Boolean = false,
    val disabled: Boolean = false,
)

/** `GET /api/v1/admin/dorms/{id}`：宿舍详情（成员 / 学期 / 账单规模 / 链状态）。 */
@Serializable
data class AdminDormDetailDto(
    val id: String = "",
    val uid: String = "",
    val name: String = "",
    val inviteCode: String = "",
    val inviteExpiresAt: String? = null,
    val createdAt: String = "",
    val archived: Boolean = false,
    val archivedAt: String? = null,
    val note: String = "",
    val leaderId: String = "",
    val leaderName: String = "",
    val members: List<AdminDormMemberDto> = emptyList(),
    val terms: List<TermDto> = emptyList(),
    val billCount: Int = 0,
    val activeBillCount: Int = 0,
    val revokedBillCount: Int = 0,
    val commitCount: Int = 0,
    val adminPatchCount: Int = 0,
    val totalByCurrency: List<CurrencyTotalDto> = emptyList(),
    val chainOk: Boolean = true,
    val chainBrokenAt: Int? = null,
)

/** 后台建号（客户端没有这个入口，给运营补账号用）。 */
@Serializable
data class AdminCreateUserBody(
    val email: String = "",
    val nickname: String = "",
    val password: String = "",
    val school: String? = null,
    val dormId: String? = null,
)

/** `PATCH /api/v1/admin/users/{id}`：昵称 / 学校 / 禁用（`null` = 不改）。 */
@Serializable
data class AdminPatchUserBody(
    val nickname: String? = null,
    val school: String? = null,
    val disabled: Boolean? = null,
)

/** `POST /api/v1/admin/users/{id}/password`。 */
@Serializable
data class AdminResetPasswordBody(
    val password: String = "",
)

/** `POST /api/v1/admin/users/{id}/dorm`：`dormId = null` / 空串 = 移出宿舍。 */
@Serializable
data class AdminMoveUserBody(
    val dormId: String? = null,
)

/** `GET /api/v1/admin/users/{id}`：账号详情 + 所属宿舍 + 账单规模。 */
@Serializable
data class AdminUserDetailDto(
    val id: String = "",
    val email: String = "",
    val nickname: String = "",
    val school: String? = null,
    val avatarUrl: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
    val disabled: Boolean = false,
    val disabledAt: String? = null,
    val dormId: String? = null,
    val dormUid: String? = null,
    val dormName: String? = null,
    val isLeader: Boolean = false,
    val billCount: Int = 0,
    val commitCount: Int = 0,
    val lastLoginAt: String? = null,
)

// ---------------------------------------------------------------------------------------------
// 账单审计（按宿舍分组的账单 + commits，可修改并打「改过」标签）
// ---------------------------------------------------------------------------------------------

/** 一条 commit（后台视角：多了来源 / 原因 / 是否被重写）。 */
@Serializable
data class AdminBillCommitDto(
    val version: Int = 0,
    val hash: String = "",
    val prevHash: String = "",
    val authorId: String = "",
    val authorName: String = "",
    /** `client`（宿舍长在 App 里操作）/ `admin`（运营后台操作）。 */
    val origin: String = "client",
    /** 后台操作的说明（为什么改）。 */
    val reason: String = "",
    /** 该版本的快照是否被后台重写并重算过链（链仍然自洽，但不是原始值）。 */
    val rewritten: Boolean = false,
    val createdAt: String = "",
    val op: String = "",
    val fields: List<String> = emptyList(),
    val snapshot: ExpenseSnapshotDto = ExpenseSnapshotDto(),
)

/** 后台账单（列表用不到 [commits]，详情/单条查询才有）。 */
@Serializable
data class AdminBillDto(
    val id: String = "",
    val dormId: String = "",
    val dormUid: String = "",
    val dormName: String = "",
    val amountMinor: Long = 0,
    val currency: String = "CNY",
    val note: String = "",
    val payerId: String = "",
    val payerName: String = "",
    val occurredAt: String = "",
    val createdAt: String = "",
    val updatedAt: String = "",
    val version: Int = 1,
    val headHash: String = "",
    val status: String = "active",
    val lastOp: String = "",
    val category: String = "",
    val splits: List<ExpenseSplitDto> = emptyList(),
    val tags: List<String> = emptyList(),
    val historyCount: Int = 0,
    val adminPatchCount: Int = 0,
    val adminEditedAt: String? = null,
    val adminEditedBy: String = "",
    /** 「是否修改过」标签：客户端改过（version > 1）或后台动过（adminPatchCount > 0）都为 true。 */
    val modified: Boolean = false,
    val commits: List<AdminBillCommitDto> = emptyList(),
    val verifyValid: Boolean = true,
    val verifyBrokenAt: Int? = null,
)

@Serializable
data class AdminBillListDto(
    val items: List<AdminBillDto> = emptyList(),
    val nextCursor: String? = null,
    val total: Int = 0,
)

/** `GET /api/v1/admin/ledger` 里一个宿舍的汇总。 */
@Serializable
data class AdminLedgerDormDto(
    val dormId: String = "",
    val dormUid: String = "",
    val dormName: String = "",
    val archived: Boolean = false,
    val memberCount: Int = 0,
    val billCount: Int = 0,
    val activeBillCount: Int = 0,
    val revokedBillCount: Int = 0,
    val commitCount: Int = 0,
    val adminPatchCount: Int = 0,
    val modifiedBillCount: Int = 0,
    val totalByCurrency: List<CurrencyTotalDto> = emptyList(),
    val chainOk: Boolean = true,
    val chainBrokenAt: Int? = null,
    val lastActivityAt: String? = null,
)

/** `GET /api/v1/admin/ledger`：按宿舍分组的账单审计总览。 */
@Serializable
data class AdminLedgerDto(
    val dorms: List<AdminLedgerDormDto> = emptyList(),
    val totals: List<CurrencyTotalDto> = emptyList(),
    val billCount: Int = 0,
    val commitCount: Int = 0,
    val adminPatchCount: Int = 0,
    val generatedAt: String = "",
)

/** `PATCH /api/v1/admin/expenses/{id}`：后台改账（追加一版 `admin_edit` commit，链保持自洽）。 */
@Serializable
data class AdminPatchBillBody(
    val expectedVersion: Int = -1,
    val amountMinor: Long? = null,
    val currency: String? = null,
    val note: String? = null,
    val occurredAt: String? = null,
    val payerId: String? = null,
    val category: String? = null,
    val status: String? = null,
    val splitMemberIds: List<String>? = null,
    val tags: List<String>? = null,
    val reason: String = "",
)

/** `POST /api/v1/admin/expenses/{id}/rewrite`：重写某一版 commit 的快照并重算整链（危险操作）。 */
@Serializable
data class AdminRewriteCommitBody(
    val version: Int = 0,
    val amountMinor: Long? = null,
    val currency: String? = null,
    val note: String? = null,
    val occurredAt: String? = null,
    val payerId: String? = null,
    val reason: String = "",
)

/** `POST /api/v1/admin/expenses/{id}/revoke|restore`：只需要一个理由。 */
@Serializable
data class AdminBillActionBody(
    val reason: String = "",
)

/** `POST /api/v1/admin/expenses/{id}/tags`：只改标签（不动版本链）。 */
@Serializable
data class AdminBillTagsBody(
    val tags: List<String> = emptyList(),
    val reason: String = "",
)

/** 写操作的统一回执。 */
@Serializable
data class AdminActionResultDto(
    val ok: Boolean = true,
    val message: String = "ok",
    val id: String = "",
    val version: Int = 0,
)

/** `GET /api/v1/admin/audit-ops`：运营后台自己的操作留痕（与宿舍审计分开存）。 */
@Serializable
data class AdminOpsAuditListDto(
    val items: List<StoredAdminAudit> = emptyList(),
    val nextCursor: String? = null,
    val total: Int = 0,
)
