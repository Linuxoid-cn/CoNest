package com.kernixdev.conest.ui.bills

import com.kernixdev.conest.core.net.dto.DormMemberDto
import com.kernixdev.conest.core.net.dto.ExpenseDto
import com.kernixdev.conest.core.net.dto.ExpenseSummaryDto
import com.kernixdev.conest.data.model.SummaryPeriod

/** 统计卡状态：周期 + 最近一次结果（`term` 未配置时服务端回落本月并标 `fallback`）。 */
data class SummaryUiState(
    val period: SummaryPeriod = SummaryPeriod.Month,
    val loading: Boolean = false,
    val summary: ExpenseSummaryDto? = null,
    val error: String? = null,
)

/** 账单列表状态：加载中 / 有数据（分页）/ 空 / 失败 + 顶部统计卡。 */
data class BillsUiState(
    val loading: Boolean = true,
    val items: List<ExpenseDto> = emptyList(),
    val nextCursor: String? = null,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val summary: SummaryUiState = SummaryUiState(),
) {
    val isEmpty: Boolean get() = !loading && error == null && items.isEmpty()
    val hasMore: Boolean get() = nextCursor != null
}

/** 新增/编辑账单页状态：付款人来源（本宿舍成员）+ 提交态。 */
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
