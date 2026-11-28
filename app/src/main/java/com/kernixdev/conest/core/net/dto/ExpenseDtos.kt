package com.kernixdev.conest.core.net.dto

import kotlinx.serialization.Serializable

/**
 * 一条账单（`docs/api.md` §6.1）。
 *
 * 金额是整数「分」，时间 ISO-8601 带时区；`version` / `headHash` 是版本链的头，
 * 客户端**只读**；`historyCount` 是版本数（列表与详情都填，用来在列表右侧判断要显示「改」还是「作废」）。
 *
 * 账单**不做物理删除**：`status = revoked` 表示已作废，历史版本与版本链一律保留；
 * `lastOp` 是最后一版的动作（`create` / `edit` / `revoke`）。
 *
 * `category` 与 `splits`（类别、分摊）是账单的展示元数据：它们**不参与版本链哈希**
 * （链只覆盖金额/币种/说明/时间/付款人五项快照），变更会记在 commit 的 `change.fields` 里。
 */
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
    /** `active` / `revoked`。 */
    val status: String = "active",
    /** 最后一版的动作：`create` / `edit` / `revoke`；空串表示客户端旧数据未知。 */
    val lastOp: String = "",
    /** 类别 apiValue（见 `ExpenseCategory`）；空串 = 未分类。 */
    val category: String = "",
    /** 分摊明细（每人应付）；空列表 = 不分摊。 */
    val splits: List<ExpenseSplitDto> = emptyList(),
) {
    val isRevoked: Boolean get() = status == "revoked"
}

/** 分摊里的一行：谁、应付多少（整数「分」）。 */
@Serializable
data class ExpenseSplitDto(
    val memberId: String = "",
    val memberName: String = "",
    val amountMinor: Long = 0L,
)

/** `GET /expenses` 响应：按 `occurredAt` 倒序；`nextCursor == null` 表示没有更多。 */
@Serializable
data class ExpenseListDto(
    val items: List<ExpenseDto> = emptyList(),
    val nextCursor: String? = null,
)

/**
 * `POST /expenses` 请求。
 *
 * 客户端只提交「账是什么」，`version` / hash / 作者一律由服务端生成
 * （见 `docs/expense-versions.md` §4）。
 *
 * `splitMemberIds` 为参与分摊的成员 id：空列表 = 不分摊；服务端按人数均分（余数从前往后各 +1 分）。
 */
@Serializable
data class CreateExpenseRequest(
    val amountMinor: Long,
    val currency: String,
    val note: String = "",
    val payerId: String,
    val occurredAt: String,
    val category: String = "",
    val splitMemberIds: List<String> = emptyList(),
)

/**
 * `PATCH /expenses/{id}` 请求（`docs/api.md` §6.4）。
 *
 * 只传要改的字段；`null` / 缺省 = 不修改。
 * 清空 `note` 用**空字符串**表达（kotlinx.serialization 无法区分「缺省」与「显式 null」，
 * 空串在服务端 trim 后等价于空说明，已在 `docs/api.md` §6.4 注明）。
 * 清空分摊用**空列表**（同样与「缺省」区分：传了空列表才算「不再分摊」）。
 */
@Serializable
data class UpdateExpenseRequest(
    val expectedVersion: Int,
    val amountMinor: Long? = null,
    val currency: String? = null,
    val note: String? = null,
    val payerId: String? = null,
    val occurredAt: String? = null,
    val category: String? = null,
    val splitMemberIds: List<String>? = null,
)

/** `POST /expenses/{id}/revoke` 请求：作废一笔账（写一版 `revoke` commit，不删历史）。 */
@Serializable
data class RevokeExpenseRequest(
    val expectedVersion: Int,
)

/**
 * `POST /expenses/{id}/restore` 请求：撤销作废（写一版 `restore` commit，历史全保留）。
 *
 * 恢复后 `status` 回到 `active`、`lastOp = restore`；列表徽标因为「改过」显示「改」。
 */
@Serializable
data class RestoreExpenseRequest(
    val expectedVersion: Int,
)

/** commit 的变更描述：`op` = `create` / `edit` / `revoke`，`fields` 按字段名升序。 */
@Serializable
data class ExpenseChangeDto(
    val op: String = "create",
    val fields: List<String> = emptyList(),
)

/** commit 的快照（固定五项，见 `docs/expense-versions.md` §2.1）。 */
@Serializable
data class ExpenseSnapshotDto(
    val amountMinor: Long = 0L,
    val currency: String = "CNY",
    val note: String = "",
    val occurredAt: String = "",
    val payerId: String = "",
)

/** 一条版本历史（`GET /expenses/{id}/history`，`docs/api.md` §6.5）。 */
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

/** `GET /expenses/{id}/history` 响应：默认 `version` 倒序，`order=asc` 时升序。 */
@Serializable
data class ExpenseHistoryDto(
    val items: List<ExpenseCommitDto> = emptyList(),
    val nextCursor: String? = null,
)

/** `GET /expenses/{id}/verify` 响应（`docs/api.md` §6.6）。 */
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

/**
 * `GET /expenses/summary` 响应（`docs/api.md` §6.7）。
 *
 * `start` / `end` 是本地日历日（含首尾）；`fallback = true` 表示 `term`
 * 没有学期配置、回落成了「本月」。已作废的账不计入统计。
 */
@Serializable
data class ExpenseSummaryDto(
    val period: String = "month",
    val start: String = "",
    val end: String = "",
    val totals: List<CurrencyTotalDto> = emptyList(),
    val fallback: Boolean = false,
)
