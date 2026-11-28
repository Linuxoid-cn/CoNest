package com.kernixdev.conest.core.net.dto

import com.kernixdev.conest.core.validation.ExpenseValidation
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
    /** P15：还款状态（已还 / 待确认 / 未还），不参与版本链。 */
    val settlement: ExpenseSettlementDto = ExpenseSettlementDto(),
    /** P15：支付凭据等附件（单笔最多 6 个、单个 ≤5 MB）。 */
    val attachments: List<ExpenseAttachmentDto> = emptyList(),
) {
    val isRevoked: Boolean get() = status == "revoked"

    /** 已还清。 */
    val isSettled: Boolean get() = settlement.status == "settled"

    /** 有人点了「我已转账」，等付款人确认。 */
    val isSettlePending: Boolean get() = settlement.status == "pending"

    /** 还没还（作废的账不用还，不算在内）。 */
    val isUnsettled: Boolean get() = settlement.status == "unsettled" && !isRevoked
}

/**
 * 还款状态（P15）。
 *
 * 流转：`unsettled` →（欠款人「我已转账」+ 凭据）`pending` →（付款人确认）`settled`；
 * 付款人也可以驳回回到 `unsettled`。作废的账不参与结算。
 */
@Serializable
data class ExpenseSettlementDto(
    val status: String = "unsettled",
    val settledAt: String? = null,
    val settledByEmail: String = "",
    val settledByName: String = "",
    val requestedAt: String? = null,
    val requestedByEmail: String = "",
    val requestedByName: String = "",
    val requestNote: String = "",
    /** 转账凭据（相对路径，带签名，可直接给 Coil）。 */
    val proofUrl: String? = null,
    val proofName: String = "",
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
    /** 相对路径（`/api/v1/files/xxx?sig=...`），显示前拼 baseUrl。 */
    val url: String = "",
    val uploadedByEmail: String = "",
    val uploadedByName: String = "",
    val createdAt: String = "",
    val isImage: Boolean = false,
)

/** `POST /expenses/{id}/attachments`：把已上传的文件挂到账单上。 */
@Serializable
data class AttachFileRequest(
    val fileId: String,
    val name: String = "",
    val mime: String = "",
    val sizeBytes: Long = 0L,
)

/** `POST /expenses/{id}/settle/request`：欠款人点「我已转账」。 */
@Serializable
data class SettleRequestRequest(
    val proofFileId: String = "",
    val note: String = "",
)

/** `POST /expenses/{id}/settle/reject`：付款人驳回。 */
@Serializable
data class SettleRejectRequest(
    val reason: String = "",
)

/** P16：「谁欠谁多少」的一条（未还账单按分摊人头拆开）。 */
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

// ---------------------------------------------------------------- 还款中心（主页「还款」）

/**
 * 还款中心的一条（`GET /settlements/mine`）。
 *
 * `direction` 决定落哪个分组、给什么按钮：
 * - `pay`：我该还的 → 「还款」（提交还款申请）；
 * - `review`：我垫付、别人提交了申请 → 「确认收款 / 驳回」（**只有垫付人能审核**）；
 * - `waiting`：我提交的 → 只显示「等 XX 审核」。
 */
@Serializable
data class RepaymentItemDto(
    val expenseId: String = "",
    val note: String = "",
    val currency: String = "CNY",
    val amountMinor: Long = 0L,
    /** 我这一份（`pay` 才有意义）。 */
    val myShareMinor: Long = 0L,
    val payerId: String = "",
    val payerName: String = "",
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
    val rejectReason: String = "",
) {
    val isReview: Boolean get() = direction == "review"
    val isWaiting: Boolean get() = direction == "waiting"

    /** 还款按钮上显示的金额：我该还的那一份。 */
    val amountText: String
        get() = ExpenseValidation.formatAmount(
            if (myShareMinor > 0) myShareMinor else amountMinor,
            currency,
        )
}

/** `GET /settlements/mine` 响应：三个分组 + 「我还欠多少」。 */
@Serializable
data class RepaymentOverviewDto(
    val items: List<RepaymentItemDto> = emptyList(),
    val owesTotals: List<CurrencyTotalDto> = emptyList(),
    val toPayCount: Int = 0,
    val toReviewCount: Int = 0,
    val waitingCount: Int = 0,
) {
    val toPay: List<RepaymentItemDto> get() = items.filter { it.direction == "pay" }
    val toReview: List<RepaymentItemDto> get() = items.filter { it.direction == "review" }
    val waiting: List<RepaymentItemDto> get() = items.filter { it.direction == "waiting" }

    /** 「我还欠 ¥12.34」；全都还清时返回空串。 */
    val owesText: String
        get() = owesTotals.joinToString(" + ") {
            ExpenseValidation.formatAmount(it.totalMinor, it.currency)
        }
}



/** `GET /expenses/debts` 响应。 */
@Serializable
data class DebtListDto(
    val items: List<DebtItemDto> = emptyList(),
)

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

/**
 * 一条版本历史（`GET /expenses/{id}/history`，`docs/api.md` §6.5）。
 *
 * `change.op` 除了用户动作（`create` / `edit` / `revoke` / `restore`），
 * 还可能是**后台动作**（`admin_edit` / `admin_revoke` / `admin_restore`）。
 * 界面按动作语义（含后缀）显示，不要按 op 全字面匹配 —— 否则后台作废会被显示成「改」。
 *
 * `origin = "admin"` 表示这一版由管理后台写入（`reason` 是后台填的原因）。
 */
@Serializable
data class ExpenseCommitDto(
    val version: Int = 0,
    val hash: String = "",
    val prevHash: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val createdAt: String = "",
    /** `user` / `admin`；老服务端没有这个字段时为空串。 */
    val origin: String = "",
    /** 后台动作的原因（用户动作留空）。 */
    val reason: String = "",
    val change: ExpenseChangeDto = ExpenseChangeDto(),
    val snapshot: ExpenseSnapshotDto = ExpenseSnapshotDto(),
) {
    /** 这一版是管理后台写的（远程改 / 远程作废）。 */
    val isAdminAction: Boolean get() = origin == "admin" || change.op.startsWith("admin_")
}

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
    /** P15：「这个区间还欠多少」（只统计未还的账）。 */
    val unsettledTotals: List<CurrencyTotalDto> = emptyList(),
    /** P15：待付款人确认的笔数。 */
    val pendingCount: Int = 0,
    /** P15：已还清的笔数。 */
    val settledCount: Int = 0,
)
