package com.kernixdev.conest.data.repository

import com.kernixdev.conest.core.net.ApiError
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.net.ConestApi
import com.kernixdev.conest.core.net.apiCall
import com.kernixdev.conest.core.net.dto.AttachFileRequest
import com.kernixdev.conest.core.net.dto.CreateExpenseRequest
import com.kernixdev.conest.core.net.dto.DebtListDto
import com.kernixdev.conest.core.net.dto.ExpenseDto
import com.kernixdev.conest.core.net.dto.ExpenseHistoryDto
import com.kernixdev.conest.core.net.dto.ExpenseListDto
import com.kernixdev.conest.core.net.dto.ExpenseSummaryDto
import com.kernixdev.conest.core.net.dto.ExpenseVerifyDto
import com.kernixdev.conest.core.net.dto.RepaymentOverviewDto
import com.kernixdev.conest.core.net.dto.RestoreExpenseRequest
import com.kernixdev.conest.core.net.dto.RevokeExpenseRequest
import com.kernixdev.conest.core.net.dto.SettleRejectRequest
import com.kernixdev.conest.core.net.dto.SettleRequestRequest
import com.kernixdev.conest.core.net.dto.UpdateExpenseRequest
import com.kernixdev.conest.data.model.SummaryPeriod
import java.time.ZoneId
import java.util.UUID

/**
 * 账单仓库：列表 / 详情 / 新增 / 编辑 / 历史 / 链校验 / 统计。
 *
 * 约定：
 * - `tz` 默认取设备时区，服务端据此切分日期；列表展示由客户端按设备时区渲染。
 * - `GET /expenses` 在「还没加入宿舍」时返回业务码 2003，这里翻译成空页，
 *   让 UI 用「先去建宿舍」的引导而不是错误态。
 * - 新增带 `Idempotency-Key`：同一个 key 重试不会写两条账。
 * - 编辑只传**变化的字段** + `expectedVersion`；版本冲突返回 `3002`，由调用方刷新后重试。
 */
class ExpenseRepository(private val api: ConestApi) {

    /**
     * 账单列表。
     *
     * @param settle P15：`unsettled` / `pending` / `settled`，null = 全部
     */
    suspend fun list(
        limit: Int = DEFAULT_LIMIT,
        cursor: String? = null,
        tz: String = ZoneId.systemDefault().id,
        settle: String? = null,
    ): ApiResult<ExpenseListDto> =
        when (
            val result = apiCall {
                api.expenses(limit = limit, cursor = cursor, tz = tz, settle = settle)
            }
        ) {
            is ApiResult.Success -> result
            is ApiResult.Failure -> {
                val code = (result.error as? ApiError.Business)?.code
                if (code == CODE_NO_DORM) ApiResult.Success(ExpenseListDto()) else result
            }
        }

    suspend fun detail(id: String): ApiResult<ExpenseDto> = apiCall { api.expenseDetail(id) }

    suspend fun create(
        amountMinor: Long,
        currency: String,
        note: String,
        payerId: String,
        occurredAt: String,
        idempotencyKey: String = UUID.randomUUID().toString(),
        category: String = "",
        splitMemberIds: List<String> = emptyList(),
    ): ApiResult<ExpenseDto> = apiCall {
        api.createExpense(
            idempotencyKey = idempotencyKey,
            body = CreateExpenseRequest(
                amountMinor = amountMinor,
                currency = currency,
                note = note,
                payerId = payerId,
                occurredAt = occurredAt,
                category = category,
                splitMemberIds = splitMemberIds,
            ),
        )
    }

    /**
     * 只传要改的字段：`null` = 不改；清空说明传空串、清空分摊传空列表（见 `docs/api.md` §6.4）。
     */
    suspend fun update(
        id: String,
        expectedVersion: Int,
        amountMinor: Long? = null,
        currency: String? = null,
        note: String? = null,
        payerId: String? = null,
        occurredAt: String? = null,
        category: String? = null,
        splitMemberIds: List<String>? = null,
    ): ApiResult<ExpenseDto> = apiCall {
        api.updateExpense(
            id = id,
            body = UpdateExpenseRequest(
                expectedVersion = expectedVersion,
                amountMinor = amountMinor,
                currency = currency,
                note = note,
                payerId = payerId,
                occurredAt = occurredAt,
                category = category,
                splitMemberIds = splitMemberIds,
            ),
        )
    }

    /** 作废（不删除）：写一版 `revoke` commit，历史和版本链保留。 */
    suspend fun revoke(id: String, expectedVersion: Int): ApiResult<ExpenseDto> = apiCall {
        api.revokeExpense(id = id, body = RevokeExpenseRequest(expectedVersion = expectedVersion))
    }

    /** 撤销作废：写一版 `restore` commit，账回到 `active`，历史里作废/恢复两条都在。 */
    suspend fun restore(id: String, expectedVersion: Int): ApiResult<ExpenseDto> = apiCall {
        api.restoreExpense(id = id, body = RestoreExpenseRequest(expectedVersion = expectedVersion))
    }

    /** 版本历史；`order = "asc"` 时升序（本地链校验要用升序）。 */
    suspend fun history(
        id: String,
        limit: Int = HISTORY_LIMIT,
        cursor: String? = null,
        order: String? = null,
    ): ApiResult<ExpenseHistoryDto> =
        apiCall { api.expenseHistory(id = id, limit = limit, cursor = cursor, order = order) }

    suspend fun verify(id: String): ApiResult<ExpenseVerifyDto> = apiCall { api.verifyExpense(id) }

    // ------------------------------------------------------------------ P15：凭据与还款

    /** 把已上传的文件挂成凭据（单笔最多 6 个、单个 ≤5 MB）。 */
    suspend fun attach(
        id: String,
        fileId: String,
        name: String,
        mime: String,
        sizeBytes: Long,
    ): ApiResult<ExpenseDto> = apiCall {
        api.attachFile(
            id = id,
            body = AttachFileRequest(fileId = fileId, name = name, mime = mime, sizeBytes = sizeBytes),
        )
    }

    /** 删除凭据（上传者本人或宿舍长）。 */
    suspend fun detach(id: String, attachmentId: String): ApiResult<ExpenseDto> =
        apiCall { api.detachFile(id = id, attachmentId = attachmentId) }

    /** 「我已转账」：标记待付款人确认（可附凭据与留言）。 */
    suspend fun requestSettle(id: String, proofFileId: String = "", note: String = ""): ApiResult<ExpenseDto> =
        apiCall { api.requestSettle(id = id, body = SettleRequestRequest(proofFileId = proofFileId, note = note)) }

    /** 付款人 / 宿舍长确认收到钱。 */
    suspend fun confirmSettle(id: String): ApiResult<ExpenseDto> = apiCall { api.confirmSettle(id) }

    /** 付款人驳回（回到未还）。 */
    suspend fun rejectSettle(id: String, reason: String = ""): ApiResult<ExpenseDto> =
        apiCall { api.rejectSettle(id = id, body = SettleRejectRequest(reason = reason)) }

    /** P16：谁欠谁多少。 */
    suspend fun debts(): ApiResult<DebtListDto> = apiCall { api.debts() }

    /**
     * 还款中心：我该还的 / 等我审核的 / 我提交的（服务端算好「我这一份」与合计）。
     *
     * 还没加入宿舍（2003）时返回空概览，让主页不会因为没宿舍而报错。
     */
    suspend fun repayments(): ApiResult<RepaymentOverviewDto> =
        when (val result = apiCall { api.repayments() }) {
            is ApiResult.Success -> result
            is ApiResult.Failure -> {
                val code = (result.error as? ApiError.Business)?.code
                if (code == CODE_NO_DORM) ApiResult.Success(RepaymentOverviewDto()) else result
            }
        }

    /** P16：一键催收。 */
    suspend fun remind(id: String): ApiResult<ExpenseDto> = apiCall { api.remind(id) }

    /**
     * 统计：`period=term` 时可指定 `termId`（不传 = 当前学期 = `endDate` 最晚的那份）。
     */
    suspend fun summary(
        period: SummaryPeriod,
        tz: String = ZoneId.systemDefault().id,
        termId: String? = null,
    ): ApiResult<ExpenseSummaryDto> =
        apiCall {
            api.expenseSummary(
                period = period.apiValue,
                tz = tz,
                termId = termId?.takeIf { it.isNotBlank() },
            )
        }

    private companion object {
        const val CODE_NO_DORM = 2003

        /** 首屏 20 条：够看，翻页也不至于太多。 */
        const val DEFAULT_LIMIT = 20

        /** 历史一次拉 100 版：够做本地链校验，也不至于把响应撑大。 */
        const val HISTORY_LIMIT = 100
    }
}
