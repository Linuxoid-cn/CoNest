package com.kernixdev.conest.ui.repayment

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.net.dto.RepaymentOverviewDto
import com.kernixdev.conest.data.repository.ExpenseRepository
import com.kernixdev.conest.data.repository.FileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 还款中心状态（主页卡片 + 还款页共用）。
 *
 * `busyExpenseId` 记住正在操作的那一笔：按钮只在那一张卡上转圈，
 * 不会因为「批量刷新」把整页都变成加载态。
 */
data class RepaymentUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val overview: RepaymentOverviewDto = RepaymentOverviewDto(),
    /** 正在提交 / 审核的那笔账单 id（null = 空闲）。 */
    val busyExpenseId: String? = null,
    /** 成功后的轻提示（操作完刷新数据）。 */
    val notice: String? = null,
    /** 失败原因（服务端中文原话，例如「只有垫付人能审核还款申请」）。 */
    val actionError: String? = null,
) {
    val isEmpty: Boolean get() = overview.items.isEmpty()
}

/**
 * 还款中心 ViewModel：`GET /settlements/mine` + 三个动作。
 *
 * 口径（与服务端一致）：
 * - 普通成员提交还款申请（可附转账截图 + 留言）；
 * - **只有垫付人能审核**（确认收款 → 已还；驳回 → 回到未还并留原因）；
 * - 审核完立刻重拉概览，调用方再顺手刷新账单列表/详情。
 */
class RepaymentViewModel(
    private val repository: ExpenseRepository,
    private val files: FileRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(RepaymentUiState())
    val state: StateFlow<RepaymentUiState> = _state.asStateFlow()

    /** 拉概览；[quiet] = 不显示加载态（重进主页、审核完刷新用）。 */
    fun refresh(quiet: Boolean = false) {
        viewModelScope.launch {
            if (!quiet) _state.update { it.copy(loading = true, error = null) }
            when (val result = repository.repayments()) {
                is ApiResult.Success -> _state.update {
                    it.copy(loading = false, error = null, overview = result.data)
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(loading = false, error = result.error.message)
                }
            }
        }
    }

    /**
     * 提交还款申请：可附一张转账截图（先走直传拿 `fileId`），再标记待审核。
     *
     * 成功后重拉概览并回调（账单列表 / 详情需要跟着变）。
     */
    fun requestSettle(
        expenseId: String,
        proofBytes: ByteArray?,
        proofName: String,
        proofMime: String,
        note: String,
        onDone: () -> Unit = {},
    ) {
        if (_state.value.busyExpenseId != null) return
        viewModelScope.launch {
            _state.update { it.copy(busyExpenseId = expenseId, actionError = null, notice = null) }
            var proofFileId = ""
            if (proofBytes != null && proofBytes.isNotEmpty()) {
                when (val uploaded = files.upload(proofBytes, proofName, proofMime, purpose = "expense_attachment")) {
                    is ApiResult.Success -> proofFileId = uploaded.data.fileId
                    is ApiResult.Failure -> {
                        _state.update { it.copy(busyExpenseId = null, actionError = uploaded.error.message) }
                        return@launch
                    }
                }
            }
            when (val result = repository.requestSettle(expenseId, proofFileId, note)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(
                            busyExpenseId = null,
                            notice = "还款申请已提交，等垫付人审核",
                        )
                    }
                    refresh(quiet = true)
                    onDone()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(busyExpenseId = null, actionError = result.error.message)
                }
            }
        }
    }

    /** 垫付人审核通过 → 账单标记已还清。 */
    fun confirm(expenseId: String, onDone: () -> Unit = {}) {
        if (_state.value.busyExpenseId != null) return
        viewModelScope.launch {
            _state.update { it.copy(busyExpenseId = expenseId, actionError = null, notice = null) }
            when (val result = repository.confirmSettle(expenseId)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(busyExpenseId = null, notice = "已确认收款，账单标记已还清") }
                    refresh(quiet = true)
                    onDone()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(busyExpenseId = null, actionError = result.error.message)
                }
            }
        }
    }

    /** 垫付人驳回 → 回到未还，附原因。 */
    fun reject(expenseId: String, reason: String, onDone: () -> Unit = {}) {
        if (_state.value.busyExpenseId != null) return
        viewModelScope.launch {
            _state.update { it.copy(busyExpenseId = expenseId, actionError = null, notice = null) }
            when (val result = repository.rejectSettle(expenseId, reason)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(busyExpenseId = null, notice = "已驳回，账单回到未还") }
                    refresh(quiet = true)
                    onDone()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(busyExpenseId = null, actionError = result.error.message)
                }
            }
        }
    }

    fun clearNotice() = _state.update { it.copy(notice = null, actionError = null) }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                RepaymentViewModel(AppGraph.expenseRepository, AppGraph.fileRepository)
            }
        }
    }
}
