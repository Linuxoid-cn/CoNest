package com.kernixdev.conest.ui.bills

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.net.dto.ExpenseDto
import com.kernixdev.conest.core.validation.ExpenseValidation
import com.kernixdev.conest.data.local.OfflineCache
import com.kernixdev.conest.data.local.PendingExpense
import com.kernixdev.conest.data.model.SummaryPeriod
import com.kernixdev.conest.data.repository.DormRepository
import com.kernixdev.conest.data.repository.ExpenseRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.util.UUID

/**
 * 账单 ViewModel（P5 / P6）：列表 + 分页 + 统计 + 新增 + 编辑。
 *
 * - 列表：进主界面拉一次首屏，实时通道推 `expense.created/edited` 时静默再拉；
 * - 统计：按 `SummaryPeriod` 拉 `GET /expenses/summary`，列表或账目变化后跟着刷新；
 * - 新增：付款人从 `GET /dorms/current/members` 取，金额提交时才转整数「分」；
 * - 编辑：只把**变化过的字段** + `expectedVersion` 交给 `PATCH`，版本冲突由服务端返回 `3002`；
 * - 成功后回调让调用方决定页面跳转（ViewModel 不碰导航）。
 */
class BillsViewModel(
    private val repository: ExpenseRepository,
    private val dormRepository: DormRepository,
    private val offlineCache: OfflineCache,
) : ViewModel() {

    private val _state = MutableStateFlow(BillsUiState())
    val state: StateFlow<BillsUiState> = _state.asStateFlow()

    private val _editor = MutableStateFlow(ExpenseEditorUiState())
    val editor: StateFlow<ExpenseEditorUiState> = _editor.asStateFlow()

    /**
     * 幂等键：一次「填写 → 提交」期间保持不变。
     * 弱网下重试同一个 key，服务端只会落一条账；成功后换新 key。
     */
    private var draftKey: String = UUID.randomUUID().toString()

    /** 当前绑定（正在为其加载数据）的用户 id，用于识别换账号。 */
    private var boundUserId: String? = null

    /** 待发队列是否正在补发（避免重入）。 */
    private var pendingFlushing = false

    /**
     * 绑定当前登录用户并加载列表 + 统计。
     *
     * ViewModel 是 Activity 作用域的：退出登录再登录会复用同一个实例，
     * 所以必须按 `user.id` 判断——换了账号先清空上一个账号的账（否则会串数据），
     * 同一账号重复调用则直接返回（避免重复请求）。
     */
    fun bindUser(userId: String) {
        if (boundUserId == userId) return
        boundUserId = userId
        _state.value = BillsUiState()
        _editor.value = ExpenseEditorUiState()
        draftKey = UUID.randomUUID().toString()
        refresh()
    }

    // ------------------------------------------------------------------ 列表

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            when (val result = repository.list(settle = _state.value.settleFilter)) {
                is ApiResult.Success -> _state.update {
                    it.copy(
                        loading = false,
                        items = result.data.items,
                        nextCursor = result.data.nextCursor,
                        error = null,
                        fromCache = false,
                    )
                }.also { offlineCache.writeExpenses(result.data.items) }

                is ApiResult.Failure -> {
                    // P16：离线兜底 —— 用上一次成功的缓存渲染，并标 fromCache
                    val cached = offlineCache.readExpenses()
                    if (cached.isNotEmpty()) {
                        _state.update {
                            it.copy(loading = false, items = cached, error = result.error.message, fromCache = true)
                        }
                    } else {
                        _state.update { it.copy(loading = false, error = result.error.message) }
                    }
                }
            }
        }
        // 先补发离线队列，再拉列表（补发成功后列表里就能看到）
        flushPending()
        loadSummary()
        loadDebts()
    }

    /** P16：拉「谁欠谁多少」（失败静默，不影响主列表）。 */
    fun loadDebts() {
        viewModelScope.launch {
            when (val result = repository.debts()) {
                is ApiResult.Success -> _state.update { it.copy(debts = result.data.items) }
                is ApiResult.Failure -> Unit
            }
        }
    }

    /** 实时推送触发的静默刷新：不闪加载态；失败保持现状，不打断浏览。 */
    fun refreshQuietly() {
        viewModelScope.launch {
            when (val result = repository.list(settle = _state.value.settleFilter)) {
                is ApiResult.Success -> _state.update {
                    it.copy(items = result.data.items, nextCursor = result.data.nextCursor, error = null)
                }

                is ApiResult.Failure -> Unit
            }
        }
        loadSummary()
    }

    /**
     * P15：切换「全部 / 未还 / 待确认 / 已还」。
     *
     * 过滤交给服务端（`GET /expenses?settle=`），所以翻页、统计与列表永远同一口径。
     */
    fun selectSettleFilter(filter: String?) {
        if (_state.value.settleFilter == filter) return
        _state.update { it.copy(settleFilter = filter, items = emptyList(), nextCursor = null) }
        refresh()
    }

    fun loadMore() {
        val cursor = _state.value.nextCursor ?: return
        val current = _state.value
        if (current.loading || current.loadingMore) return
        viewModelScope.launch {
            _state.update { it.copy(loadingMore = true) }
            when (val result = repository.list(cursor = cursor, settle = current.settleFilter)) {
                is ApiResult.Success -> _state.update { latest ->
                    // 翻页期间可能有实时新增，按 id 去重，避免同一账出现两次
                    val seen = latest.items.mapTo(mutableSetOf()) { it.id }
                    latest.copy(
                        loadingMore = false,
                        items = latest.items + result.data.items.filter { seen.add(it.id) },
                        nextCursor = result.data.nextCursor,
                        error = null,
                    )
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(loadingMore = false, error = result.error.message)
                }
            }
        }
    }

    // ------------------------------------------------------------------ 统计

    fun selectPeriod(period: SummaryPeriod) {
        if (_state.value.summary.period == period) return
        _state.update { it.copy(summary = it.summary.copy(period = period, selectedTermId = null)) }
        loadSummary()
    }

    /**
     * 选中某个学期（只在「学期」周期下出现）：立刻按 `period=term&termId=...` 重算。
     *
     * `termId == null` 表示回到「当前学期」（服务端取 `endDate` 最晚的那份）。
     */
    fun selectTerm(termId: String?) {
        if (_state.value.summary.period != SummaryPeriod.Term) return
        if (_state.value.summary.selectedTermId == termId) return
        _state.update { it.copy(summary = it.summary.copy(selectedTermId = termId)) }
        loadSummary()
    }

    private fun loadSummary() {
        val current = _state.value.summary
        val period = current.period
        // 只有「学期」周期才带 termId；其它周期间服务端会忽略，这里也一并不传
        val termId = current.selectedTermId.takeIf { period == SummaryPeriod.Term }
        viewModelScope.launch {
            _state.update { it.copy(summary = it.summary.copy(loading = true, error = null)) }
            when (val result = repository.summary(period = period, termId = termId)) {
                is ApiResult.Success -> _state.update { latest ->
                    // 期间用户可能又切了周期/学期：只接受当前选择对应的结果
                    if (latest.summary.period != period || latest.summary.selectedTermId != termId) {
                        latest
                    } else {
                        latest.copy(
                            summary = latest.summary.copy(
                                loading = false,
                                summary = result.data,
                                error = null,
                            ),
                        )
                    }
                }

                is ApiResult.Failure -> _state.update { latest ->
                    if (latest.summary.period != period || latest.summary.selectedTermId != termId) {
                        latest
                    } else {
                        latest.copy(
                            summary = latest.summary.copy(loading = false, error = result.error.message),
                        )
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ 新增 / 编辑

    /** 进新增/编辑页时拉付款人候选（本宿舍成员）。 */
    fun loadEditor(currentUserId: String) {
        _editor.update { it.copy(formError = null, submitting = false) }
        viewModelScope.launch {
            _editor.update { it.copy(payersLoading = true, payersError = null) }
            when (val result = dormRepository.members()) {
                is ApiResult.Success -> {
                    val members = result.data
                    _editor.update {
                        it.copy(
                            payersLoading = false,
                            payers = members,
                            payersError = null,
                            // P15：默认由**宿舍长垫付**；没有标记（老服务端）就退回当前用户 / 第一位成员
                            defaultPayerId = members.firstOrNull { member -> member.isLeader }?.id
                                ?: members.firstOrNull { member -> member.id == currentUserId }?.id
                                ?: members.firstOrNull()?.id,
                        )
                    }
                }

                is ApiResult.Failure -> _editor.update {
                    it.copy(payersLoading = false, payersError = result.error.message)
                }
            }
        }
    }

    /**
     * 记一笔。
     *
     * P16：网络失败时把草稿**存进待发队列**（复用同一个 `Idempotency-Key`），
     * 下一次 `refresh()` 会先补发再拉列表；界面提示「已暂存」而不是干巴巴报错。
     */
    fun submit(draft: ExpenseDraft, onCreated: () -> Unit) {
        if (_editor.value.submitting) return
        val checked = checkDraft(draft) ?: return
        // occurredAt 用设备时区的时间戳：用户「刚记的账」就是此刻，服务端按 tz 切分日期
        val occurredAt = OffsetDateTime.now().toString()
        val key = draftKey
        viewModelScope.launch {
            _editor.update { it.copy(submitting = true, formError = null) }
            when (val result = repository.create(
                amountMinor = checked.amountMinor,
                currency = draft.currency,
                note = checked.note,
                payerId = checked.payerId,
                occurredAt = occurredAt,
                idempotencyKey = key,
                category = checked.category,
                splitMemberIds = checked.splitMemberIds,
            )) {
                is ApiResult.Success -> {
                    draftKey = UUID.randomUUID().toString()
                    _editor.update { it.copy(submitting = false, formError = null) }
                    refresh()
                    onCreated()
                }

                is ApiResult.Failure -> {
                    val offline = result.error is com.kernixdev.conest.core.net.ApiError.Network
                    if (offline) {
                        offlineCache.enqueue(
                            PendingExpense(
                                idempotencyKey = key,
                                amountMinor = checked.amountMinor,
                                currency = draft.currency,
                                note = checked.note,
                                payerId = checked.payerId,
                                occurredAt = occurredAt,
                                category = checked.category,
                                splitMemberIds = checked.splitMemberIds,
                                createdAt = occurredAt,
                            ),
                        )
                        draftKey = UUID.randomUUID().toString()
                        _editor.update {
                            it.copy(
                                submitting = false,
                                formError = "网络不可用：这笔账已暂存在本机，联网后自动补发",
                            )
                        }
                    } else {
                        _editor.update { it.copy(submitting = false, formError = result.error.message) }
                    }
                }
            }
        }
    }

    /** P16：把待发队列补发掉（在 [refresh] 里自动调用；失败就留着下次再试）。 */
    private fun flushPending() {
        if (pendingFlushing) return
        pendingFlushing = true
        viewModelScope.launch {
            try {
                offlineCache.readQueue().forEach { pending ->
                    when (repository.create(
                        amountMinor = pending.amountMinor,
                        currency = pending.currency,
                        note = pending.note,
                        payerId = pending.payerId,
                        occurredAt = pending.occurredAt,
                        idempotencyKey = pending.idempotencyKey,
                        category = pending.category,
                        splitMemberIds = pending.splitMemberIds,
                    )) {
                        is ApiResult.Success -> offlineCache.removePending(pending.idempotencyKey)
                        is ApiResult.Failure -> Unit
                    }
                }
            } finally {
                pendingFlushing = false
            }
        }
    }

    /**
     * 编辑保存：只提交变化过的字段 + `expectedVersion`。
     *
     * 什么都没改就直接返回（服务端也不会写新 commit）；
     * 版本冲突时服务端返回 `3002`，这里把 message 交给表单，调用方刷新详情。
     */
    fun updateExpense(
        expense: ExpenseDto,
        draft: ExpenseDraft,
        onUpdated: () -> Unit,
    ) {
        if (_editor.value.submitting) return
        val checked = checkDraft(draft) ?: return

        val patchAmount = checked.amountMinor.takeIf { it != expense.amountMinor }
        val patchCurrency = draft.currency.takeIf { it != expense.currency }
        val patchNote = checked.note.takeIf { it != expense.note }
        val patchPayer = checked.payerId.takeIf { it != expense.payerId }
        val patchCategory = checked.category.takeIf { it != expense.category }
        val currentSplits = expense.splits.map { it.memberId }
        val patchSplits = checked.splitMemberIds.takeIf { it.sorted() != currentSplits.sorted() }

        if (patchAmount == null && patchCurrency == null && patchNote == null &&
            patchPayer == null && patchCategory == null && patchSplits == null
        ) {
            onUpdated()
            return
        }

        viewModelScope.launch {
            _editor.update { it.copy(submitting = true, formError = null) }
            when (val result = repository.update(
                id = expense.id,
                expectedVersion = expense.version,
                amountMinor = patchAmount,
                currency = patchCurrency,
                note = patchNote,
                payerId = patchPayer,
                category = patchCategory,
                splitMemberIds = patchSplits,
            )) {
                is ApiResult.Success -> {
                    _editor.update { it.copy(submitting = false, formError = null) }
                    refresh()
                    onUpdated()
                }

                is ApiResult.Failure -> _editor.update {
                    it.copy(submitting = false, formError = result.error.message)
                }
            }
        }
    }

    fun clearFormError() = _editor.update { it.copy(formError = null) }

    // ------------------------------------------------------------------ 导出

    /**
     * 拉整宿舍的账单用于导出（`GET /expenses` 自动翻页）。
     *
     * - 每页 [BillExporter.PAGE_SIZE] 条（契约 `limit` 上限 100）；
     * - 到 [BillExporter.MAX_ROWS] 条就停，并把 `truncated = true` 交给界面提示「已导出前 500 条」；
     * - 失败时把中文原因写进 `exportError`，不抛异常给界面。
     */
    fun loadAllForExport(onDone: (ExportPayload) -> Unit) {
        if (_state.value.exporting) return
        viewModelScope.launch {
            _state.update { it.copy(exporting = true, exportError = null) }
            val collected = mutableListOf<ExpenseDto>()
            val seen = mutableSetOf<String>()
            var cursor: String? = null
            var truncated = false
            while (true) {
                when (val result = repository.list(limit = BillExporter.PAGE_SIZE, cursor = cursor)) {
                    is ApiResult.Success -> {
                        // 翻页期间可能有实时新增，按 id 去重
                        result.data.items.forEach { item ->
                            if (seen.add(item.id)) collected += item
                        }
                        cursor = result.data.nextCursor
                        if (collected.size >= BillExporter.MAX_ROWS) {
                            truncated = cursor != null || result.data.items.isNotEmpty()
                            break
                        }
                        if (cursor == null) break
                    }

                    is ApiResult.Failure -> {
                        _state.update { it.copy(exporting = false, exportError = result.error.message) }
                        return@launch
                    }
                }
            }
            _state.update { it.copy(exporting = false, exportError = null) }
            onDone(ExportPayload(collected.take(BillExporter.MAX_ROWS), truncated))
        }
    }

    fun clearExportError() = _state.update { it.copy(exportError = null) }

    // ------------------------------------------------------------------ 内部

    /** 校验通过后的落库值（金额已转分、说明已 trim、付款人/类别/分摊已确定）。 */
    private data class CheckedDraft(
        val amountMinor: Long,
        val note: String,
        val payerId: String,
        val category: String,
        val splitMemberIds: List<String>,
    )

    /** 表单校验：不通过就把中文原因写进 `formError` 并返回 `null`。 */
    private fun checkDraft(draft: ExpenseDraft): CheckedDraft? {
        val amountMinor = ExpenseValidation.parseAmountToMinor(draft.amountText)
        if (amountMinor == null) {
            setFormError("请输入正确的金额，最多两位小数")
            return null
        }
        ExpenseValidation.amountError(amountMinor)?.let { setFormError(it); return null }
        ExpenseValidation.currencyError(draft.currency)?.let { setFormError(it); return null }
        ExpenseValidation.categoryError(draft.category)?.let { setFormError(it); return null }

        val note = draft.note.trim()
        ExpenseValidation.noteError(note)?.let { setFormError(it); return null }

        val payerId = draft.payerId.ifBlank { _editor.value.defaultPayerId.orEmpty() }
        if (payerId.isEmpty() || _editor.value.payers.none { it.id == payerId }) {
            setFormError("请选择本宿舍的付款人")
            return null
        }

        // 分摊成员必须都是本宿舍成员（服务端还会再校验一次，返回 3004）
        val memberIds = _editor.value.payers.mapTo(mutableSetOf()) { it.id }
        val splits = draft.splitMemberIds.distinct()
        if (splits.any { it !in memberIds }) {
            setFormError("分摊名单里有不属于本宿舍的成员")
            return null
        }
        return CheckedDraft(
            amountMinor = amountMinor,
            note = note,
            payerId = payerId,
            category = draft.category,
            splitMemberIds = splits,
        )
    }

    private fun setFormError(message: String) = _editor.update { it.copy(formError = message) }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                BillsViewModel(AppGraph.expenseRepository, AppGraph.dormRepository, AppGraph.offlineCache)
            }
        }
    }
}
