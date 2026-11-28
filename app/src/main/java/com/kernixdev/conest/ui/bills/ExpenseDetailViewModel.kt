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
import com.kernixdev.conest.data.repository.FileRepository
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
    /** P15：凭据上传中（头像/收款码/凭据共用同一套直传）。 */
    val uploading: Boolean = false,
    /** P15：还款状态请求进行中（我已转账 / 确认 / 驳回）。 */
    val settling: Boolean = false,
    /** P15：还款相关的失败原因（与作废/恢复分开，避免串行覆盖）。 */
    val settleError: String? = null,
    /** P15：还款操作成功后的轻提示（3 秒自动消失）。 */
    val settleNotice: String? = null,
)

/**
 * 账单详情 ViewModel：`GET /expenses/{id}` + `GET /expenses/{id}/history?order=asc`。
 *
 * 历史拉回来后在客户端按 `ExpenseChain` 重算整链（与服务端同一套 canonical 规则），
 * 第一个对不上的版本会被标出来（`brokenAtVersion`）。
 */
class ExpenseDetailViewModel(
    private val repository: ExpenseRepository,
    private val files: FileRepository,
) : ViewModel() {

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

    // ------------------------------------------------------------------ P15：凭据附件

    /**
     * 上传并挂一个凭据（图片 / 小票 / 任意 ≤5 MB 文件）。
     *
     * 两步：`POST /files/upload-ticket` + `PUT /files/{id}` 拿到 `fileId`，
     * 再 `POST /expenses/{id}/attachments` 挂到账单上。成功后静默重拉详情。
     */
    fun attachFile(bytes: ByteArray, name: String, mime: String) {
        val id = currentId ?: return
        if (_state.value.uploading) return
        viewModelScope.launch {
            _state.update { it.copy(uploading = true, settleError = null) }
            when (val uploaded = files.upload(bytes, name, mime, purpose = "expense_attachment")) {
                is ApiResult.Success -> {
                    when (
                        val result = repository.attach(
                            id = id,
                            fileId = uploaded.data.fileId,
                            name = name,
                            mime = mime,
                            sizeBytes = bytes.size.toLong(),
                        )
                    ) {
                        is ApiResult.Success -> {
                            _state.update {
                                it.copy(uploading = false, expense = result.data, settleNotice = "凭据已添加")
                            }
                            loadHistory(id)
                        }

                        is ApiResult.Failure -> _state.update {
                            it.copy(uploading = false, settleError = result.error.message)
                        }
                    }
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(uploading = false, settleError = uploaded.error.message)
                }
            }
        }
    }

    /** 删除一个凭据（上传者本人或宿舍长；服务端会再校验一次）。 */
    fun removeAttachment(attachmentId: String) {
        val id = currentId ?: return
        viewModelScope.launch {
            when (val result = repository.detach(id = id, attachmentId = attachmentId)) {
                is ApiResult.Success -> _state.update { it.copy(expense = result.data, settleNotice = "凭据已删除") }
                is ApiResult.Failure -> _state.update { it.copy(settleError = result.error.message) }
            }
        }
    }

    // ------------------------------------------------------------------ P15：还款状态

    /**
     * 「我已转账」：把状态推到 `pending`，等付款人确认。
     *
     * [proofBytes] 非空时先上传（可附转账截图），再标记；`note` 是给付款人看的留言。
     */
    fun requestSettle(proofBytes: ByteArray?, proofName: String, proofMime: String, note: String) {
        val id = currentId ?: return
        if (_state.value.settling) return
        viewModelScope.launch {
            _state.update { it.copy(settling = true, settleError = null) }
            var proofFileId = ""
            if (proofBytes != null && proofBytes.isNotEmpty()) {
                when (val uploaded = files.upload(proofBytes, proofName, proofMime, purpose = "expense_attachment")) {
                    is ApiResult.Success -> proofFileId = uploaded.data.fileId
                    is ApiResult.Failure -> {
                        _state.update { it.copy(settling = false, settleError = uploaded.error.message) }
                        return@launch
                    }
                }
            }
            when (val result = repository.requestSettle(id = id, proofFileId = proofFileId, note = note)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(settling = false, expense = result.data, settleNotice = "已标记「我已转账」，等付款人确认")
                    }
                    loadHistory(id)
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(settling = false, settleError = result.error.message)
                }
            }
        }
    }

    /** 付款人 / 宿舍长确认收到钱 → `settled`。 */
    fun confirmSettle() {
        val id = currentId ?: return
        if (_state.value.settling) return
        viewModelScope.launch {
            _state.update { it.copy(settling = true, settleError = null) }
            when (val result = repository.confirmSettle(id)) {
                is ApiResult.Success -> _state.update {
                    it.copy(settling = false, expense = result.data, settleNotice = "已确认收款，账单标记已还清")
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(settling = false, settleError = result.error.message)
                }
            }
        }
    }

    /** 付款人驳回还款（回到未还，附原因）。 */
    fun rejectSettle(reason: String) {
        val id = currentId ?: return
        if (_state.value.settling) return
        viewModelScope.launch {
            _state.update { it.copy(settling = true, settleError = null) }
            when (val result = repository.rejectSettle(id, reason)) {
                is ApiResult.Success -> _state.update {
                    it.copy(settling = false, expense = result.data, settleNotice = "已驳回，账单回到未还")
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(settling = false, settleError = result.error.message)
                }
            }
        }
    }

    fun clearNotice() = _state.update { it.copy(settleNotice = null, settleError = null) }

    /** P16：一键催收（写宿舍审计；服务端没有推送通道，对方下次打开就能看到）。 */
    fun remind() {
        val id = currentId ?: return
        if (_state.value.settling) return
        viewModelScope.launch {
            _state.update { it.copy(settling = true, settleError = null) }
            when (val result = repository.remind(id)) {
                is ApiResult.Success -> _state.update {
                    it.copy(settling = false, settleNotice = "已提醒：对方下次打开就能看到")
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(settling = false, settleError = result.error.message)
                }
            }
        }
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
            initializer {
                ExpenseDetailViewModel(AppGraph.expenseRepository, AppGraph.fileRepository)
            }
        }
    }
}
