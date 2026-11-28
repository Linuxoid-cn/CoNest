package com.kernixdev.conest.ui.bills

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.net.dto.ExpenseCommitDto
import com.kernixdev.conest.core.net.dto.ExpenseDto
import com.kernixdev.conest.core.validation.ExpenseChain
import com.kernixdev.conest.core.validation.ExpenseChainResult
import com.kernixdev.conest.core.validation.ExpenseCommitEntry
import com.kernixdev.conest.core.validation.ExpenseCommitPayload
import com.kernixdev.conest.data.repository.ExpenseRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 账单详情页状态：详情 + 版本历史 + **本地链校验**结果。
 *
 * `chain.valid == false` 只作为提示（不阻断查看）：可能是服务端数据被动过，
 * 也可能是客户端 canonical 实现有 bug —— 按 `docs/expense-versions.md` §5.2 的约定只提示。
 */
data class ExpenseDetailUiState(
    val loading: Boolean = true,
    val expense: ExpenseDto? = null,
    val error: String? = null,
    val history: List<ExpenseCommitDto> = emptyList(),
    val historyLoading: Boolean = false,
    val historyError: String? = null,
    val chain: ExpenseChainResult? = null,
    val chainChecking: Boolean = false,
    /** 作废请求进行中（按钮禁点，避免重复写两版 revoke）。 */
    val revoking: Boolean = false,
    /** 撤销作废请求进行中。 */
    val restoring: Boolean = false,
    /** 作废/恢复失败的中文原因（例如「只有宿舍长可以作废账单」）。 */
    val actionError: String? = null,
)

/**
 * 账单详情 ViewModel：`GET /expenses/{id}` + `GET /expenses/{id}/history?order=asc`。
 *
 * 历史拉回来后在客户端按 `ExpenseChain` 重算整链（与服务端同一套 canonical 规则），
 * 第一个对不上的版本会被标出来（`brokenAtVersion`）。
 */
class ExpenseDetailViewModel(private val repository: ExpenseRepository) : ViewModel() {

    private val _state = MutableStateFlow(ExpenseDetailUiState())
    val state: StateFlow<ExpenseDetailUiState> = _state.asStateFlow()

    /** 当前打开的账单 id；实时推送（`expense.edited`）时用它静默重拉。 */
    private var currentId: String? = null

    fun load(id: String, quiet: Boolean = false) {
        currentId = id
        viewModelScope.launch {
            if (!quiet) _state.update { it.copy(loading = true, error = null) }
            when (val result = repository.detail(id)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(loading = false, expense = result.data, error = null) }
                    loadHistory(id)
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(loading = false, error = result.error.message)
                }
            }
        }
    }

    /** 实时通道触发：不闪加载态地重拉当前详情（页面没打开时什么都不做）。 */
    fun reloadCurrent() {
        currentId?.let { load(it, quiet = true) }
    }

    /**
     * 作废账单（`POST /expenses/{id}/revoke`）：不删除，只追加一版 `revoke` commit。
     *
     * 成功后立刻静默重拉详情与历史（新的一版会出现在「变更记录」顶部）；
     * 失败（3005 无权限 / 3006 已作废 / 3002 版本冲突）把中文原因留在 `actionError`。
     */
    fun revoke(id: String, expectedVersion: Int, onRevoked: () -> Unit = {}) {
        if (_state.value.revoking) return
        viewModelScope.launch {
            _state.update { it.copy(revoking = true, actionError = null) }
            when (val result = repository.revoke(id = id, expectedVersion = expectedVersion)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(revoking = false, expense = result.data) }
                    load(id, quiet = true)
                    // 列表与统计要跟着变（作废的账不再计入统计），由调用方决定怎么刷
                    onRevoked()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(revoking = false, actionError = result.error.message)
                }
            }
        }
    }

    fun clearActionError() = _state.update { it.copy(actionError = null) }

    /**
     * 撤销作废（`POST /expenses/{id}/restore`）：追加一版 `op = restore` 的 commit，账回到 `active`。
     *
     * 与作废对称：成功后静默重拉详情与历史（「恢复」会出现在变更记录顶部），
     * 失败（3005 / 1001 没作废 / 3002 版本冲突）把中文原因留在 `actionError`。
     */
    fun restore(id: String, expectedVersion: Int, onRestored: () -> Unit = {}) {
        if (_state.value.restoring) return
        viewModelScope.launch {
            _state.update { it.copy(restoring = true, actionError = null) }
            when (val result = repository.restore(id = id, expectedVersion = expectedVersion)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(restoring = false, expense = result.data) }
                    load(id, quiet = true)
                    onRestored()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(restoring = false, actionError = result.error.message)
                }
            }
        }
    }

    /** 离开详情页时清状态，避免下次打开先闪上一张账单。 */
    fun clear() {
        currentId = null
        _state.value = ExpenseDetailUiState()
    }

    private fun loadHistory(id: String) {
        viewModelScope.launch {
            _state.update { it.copy(historyLoading = true, historyError = null, chainChecking = true) }
            when (val result = repository.history(id, order = "asc")) {
                is ApiResult.Success -> {
                    val items = result.data.items
                    val chain = verifyLocally(id, items)
                    _state.update {
                        it.copy(
                            historyLoading = false,
                            history = items,
                            historyError = null,
                            chain = chain,
                            chainChecking = false,
                        )
                    }
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(
                        historyLoading = false,
                        historyError = result.error.message,
                        chainChecking = false,
                    )
                }
            }
        }
    }

    /**
     * 本地链校验：把历史（升序）逐版喂给 [ExpenseChain]，
     * 与服务端 `GET /expenses/{id}/verify` 用同一套 canonical 规则。
     */
    private fun verifyLocally(expenseId: String, items: List<ExpenseCommitDto>): ExpenseChainResult? {
        if (items.isEmpty()) return null
        val entries = items.map { commit ->
            ExpenseCommitEntry(payload = commit.toPayload(expenseId), hash = commit.hash)
        }
        return ExpenseChain.verify(expenseId, entries)
    }

    private fun ExpenseCommitDto.toPayload(expenseId: String): ExpenseCommitPayload = ExpenseCommitPayload(
        expenseId = expenseId,
        version = version,
        authorId = authorId,
        createdAt = createdAt,
        op = change.op,
        fields = change.fields,
        prevHash = prevHash,
        amountMinor = snapshot.amountMinor,
        currency = snapshot.currency,
        note = snapshot.note,
        occurredAt = snapshot.occurredAt,
        payerId = snapshot.payerId,
    )

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { ExpenseDetailViewModel(AppGraph.expenseRepository) }
        }
    }
}
