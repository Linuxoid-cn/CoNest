package com.kernixdev.conest.ui.bills

import com.kernixdev.conest.core.net.dto.DebtItemDto
import com.kernixdev.conest.core.net.dto.DormMemberDto
import com.kernixdev.conest.core.net.dto.ExpenseDto
import com.kernixdev.conest.core.net.dto.ExpenseSummaryDto
import com.kernixdev.conest.data.model.SummaryPeriod

/**
 * 统计卡状态：周期 + 最近一次结果（`term` 未配置时服务端回落本月并标 `fallback`）。
 *
 * P10 起「学期」周期可以指定学期：`selectedTermId == null` 表示用「当前学期」
 * （`endDate` 最晚的那份），与不传 `termId` 时的服务端行为一致。
 */
data class SummaryUiState(
    val period: SummaryPeriod = SummaryPeriod.Month,
    val selectedTermId: String? = null,
    val loading: Boolean = false,
    val summary: ExpenseSummaryDto? = null,
    val error: String? = null,
)

/** 账单列表状态：加载中 / 有数据（分页）/ 空 / 失败 + 顶部统计卡 + 导出态。 */
data class BillsUiState(
    val loading: Boolean = true,
    val items: List<ExpenseDto> = emptyList(),
    val nextCursor: String? = null,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val summary: SummaryUiState = SummaryUiState(),
    /** Excel 导出进行中（顶栏图标换成加载态，避免连点重复拉全量）。 */
    val exporting: Boolean = false,
    /** 导出失败的中文原因。 */
    val exportError: String? = null,
    /**
     * P15 还款筛选：`null` = 全部 / `unsettled` = 未还 / `pending` = 待确认 / `settled` = 已还。
     *
     * 服务端过滤（`GET /expenses?settle=`），所以翻页与统计口径一致。
     */
    val settleFilter: String? = null,
    /** P16：谁欠谁多少（未还账单按人头拆）。 */
    val debts: List<DebtItemDto> = emptyList(),
    /** P16：离线时用的是本地缓存（顶部给一条提示）。 */
    val fromCache: Boolean = false,
) {
    val isEmpty: Boolean get() = !loading && error == null && items.isEmpty()
    val hasMore: Boolean get() = nextCursor != null
}

/**
 * 导出的输入：整宿舍的账单（最多 [BillExporter.MAX_ROWS] 条）+ 是否被截断。
 *
 * ViewModel 只负责「拉全量」，写文件与分享留在界面层（那里才有 Context）。
 */
data class ExportPayload(
    val items: List<ExpenseDto> = emptyList(),
    val truncated: Boolean = false,
)

/**
 * 新增/编辑账单页状态：付款人来源（本宿舍成员）+ 提交态。
 */
data class ExpenseEditorUiState(
    val payers: List<DormMemberDto> = emptyList(),
    val payersLoading: Boolean = false,
    val payersError: String? = null,
    /** 默认付款人：当前用户是本宿舍成员时就是自己，否则取第一位成员。 */
    val defaultPayerId: String? = null,
    val submitting: Boolean = false,
    val formError: String? = null,
)

/**
 * 新增/编辑账单的表单草稿（页面本地状态，提交时才交给 ViewModel 校验）。
 *
 * `amountText` 是界面上的「元」文本，提交前才转成整数「分」，避免浮点误差。
 * `category` 是类别 apiValue（空串 = 未分类）；`splitMemberIds` 是参与分摊的成员 id
 * （空列表 = 不分摊，整笔由付款人承担）。
 */
data class ExpenseDraft(
    val amountText: String = "",
    val currency: String = "CNY",
    val note: String = "",
    val payerId: String = "",
    val category: String = "",
    val splitMemberIds: List<String> = emptyList(),
)
