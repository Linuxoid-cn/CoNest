package com.kernixdev.conest.ui.dorm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.validation.InviteTtl
import com.kernixdev.conest.core.validation.TermValidation
import com.kernixdev.conest.data.repository.DormRepository
import com.kernixdev.conest.data.repository.MeRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 宿舍 ViewModel：拉 `GET /dorms/current`，并提供创建 / 加入、成员、**多学期**（P10）、
 * 邀请码有效期（P10）、管理日志（P10）与被移出记录（P10）。
 *
 * 成功后通过回调让调用方决定跳哪个页面（详情或返回主页），ViewModel 不碰导航。
 *
 * 首次加载与换账号后的重载都由 [com.kernixdev.conest.ui.MainScreen] 的
 * `LaunchedEffect(user.id)` 触发：本 ViewModel 是 Activity 作用域的，
 * 退出登录再登录会复用实例，只有这里主动重拉才不会串账号。
 */
class DormViewModel(
    private val repository: DormRepository,
    private val meRepository: MeRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(DormUiState())
    val state: StateFlow<DormUiState> = _state.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, loadError = null) }
            when (val result = repository.current()) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(loading = false, dorm = result.data, loadError = null)
                    }
                    // 「没有宿舍」时顺手拉一次「我被移出的宿舍」，空态里才能显示红色提示卡
                    if (result.data == null) loadRemoved() else clearRemoved()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(loading = false, loadError = result.error.message)
                }
            }
        }
    }

    fun createDorm(name: String, onCreated: () -> Unit) {
        if (_state.value.submitting) return
        val trimmed = name.trim()
        val error = when {
            trimmed.isEmpty() -> "请输入宿舍名"
            trimmed.length > DORM_NAME_MAX -> "宿舍名最多 20 个字符"
            else -> null
        }
        if (error != null) {
            _state.update { it.copy(formError = error) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(submitting = true, formError = null) }
            when (val result = repository.create(trimmed)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(submitting = false, dorm = result.data) }
                    clearRemoved()
                    onCreated()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(submitting = false, formError = result.error.message)
                }
            }
        }
    }

    fun joinDorm(inviteCode: String, onJoined: () -> Unit) {
        if (_state.value.submitting) return
        val code = inviteCode.trim().uppercase()
        if (code.length != INVITE_LENGTH) {
            _state.update { it.copy(formError = "邀请码为 6 位大写字母或数字") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(submitting = true, formError = null) }
            when (val result = repository.join(code)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(submitting = false, dorm = result.data) }
                    clearRemoved()
                    onJoined()
                }

                // 2004（邀请码已过期）也走这里：服务端的中文提示直接展示在表单下方
                is ApiResult.Failure -> _state.update {
                    it.copy(submitting = false, formError = result.error.message)
                }
            }
        }
    }

    fun clearFormError() = _state.update { it.copy(formError = null) }

    // ------------------------------------------------------------------ 成员

    /** 进入宿舍详情时拉一次成员列表（带 loading 态）。 */
    fun loadMembers() {
        if (_state.value.dorm == null) return
        viewModelScope.launch {
            _state.update { it.copy(membersLoading = true, membersError = null) }
            when (val result = repository.members()) {
                is ApiResult.Success -> _state.update {
                    it.copy(membersLoading = false, members = result.data, membersError = null)
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(membersLoading = false, membersError = result.error.message)
                }
            }
        }
    }

    /** 实时推送触发的静默刷新：不显示 loading，失败也不打断页面。 */
    fun refreshMembers() {
        if (_state.value.dorm == null) return
        viewModelScope.launch {
            when (val result = repository.members()) {
                is ApiResult.Success -> _state.update {
                    it.copy(members = result.data, membersError = null)
                }

                is ApiResult.Failure -> Unit
            }
        }
    }

    // ------------------------------------------------------------------ 宿舍长

    /**
     * 转让宿舍长（只有现任宿舍长能调）。
     *
     * 成功后 `GET /dorms/current` 会返回 `role = member`，界面上的「编辑/作废」入口会自动收起；
     * 这里顺便刷新成员列表，让「宿舍长」徽标立刻换人。
     */
    fun transferLeader(memberId: String, onDone: () -> Unit = {}) {
        if (_state.value.leaderTransferring) return
        viewModelScope.launch {
            _state.update { it.copy(leaderTransferring = true, manageError = null) }
            when (val result = repository.transferLeader(memberId)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(leaderTransferring = false, dorm = result.data, manageError = null)
                    }
                    refreshMembers()
                    refreshAudit()
                    onDone()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(leaderTransferring = false, manageError = result.error.message)
                }
            }
        }
    }

    /** 改宿舍名（只有宿舍长可改；成功后界面上的房名立刻更新）。 */
    fun renameDorm(name: String, onDone: () -> Unit = {}) {
        if (_state.value.renaming) return
        val trimmed = name.trim()
        val error = when {
            trimmed.isEmpty() -> "请输入宿舍名"
            trimmed.length > DORM_NAME_MAX -> "宿舍名最多 20 个字符"
            else -> null
        }
        if (error != null) {
            _state.update { it.copy(manageError = error) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(renaming = true, manageError = null) }
            when (val result = repository.rename(trimmed)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(renaming = false, dorm = result.data, manageError = null) }
                    refreshAudit()
                    onDone()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(renaming = false, manageError = result.error.message)
                }
            }
        }
    }

    /**
     * 移除成员（只有宿舍长可调，且不能移除自己）。
     *
     * 被移除者的历史账单与版本链保留（金额/付款人仍是当时的记录），只是他不再属于本宿舍。
     */
    fun removeMember(memberId: String, onDone: () -> Unit = {}) {
        if (_state.value.removingMember) return
        viewModelScope.launch {
            _state.update { it.copy(removingMember = true, manageError = null) }
            when (val result = repository.removeMember(memberId)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(removingMember = false, dorm = result.data, manageError = null) }
                    refreshMembers()
                    refreshAudit()
                    // 账单里的付款人/分摊人清单可能变了，让详情与列表都按新成员表刷新
                    onDone()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(removingMember = false, manageError = result.error.message)
                }
            }
        }
    }

    fun clearManageError() = _state.update { it.copy(manageError = null) }

    // ------------------------------------------------------------ 邀请码有效期

    /**
     * 设置邀请码有效期（只有宿舍长可调）：`ttlSeconds = null` = 永久。
     *
     * 客户端先按 [InviteTtl] 校验（≤ 10 年），服务端还会再校验一次（1001）。
     */
    fun setInviteTtl(ttlSeconds: Long?, onDone: () -> Unit = {}) {
        if (_state.value.inviteSaving) return
        InviteTtl.errorOf(ttlSeconds)?.let { message ->
            _state.update { it.copy(manageError = message) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(inviteSaving = true, manageError = null) }
            when (val result = repository.updateInviteTtl(ttlSeconds)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(inviteSaving = false, dorm = result.data, manageError = null) }
                    refreshAudit()
                    onDone()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(inviteSaving = false, manageError = result.error.message)
                }
            }
        }
    }

    // ------------------------------------------------------------------ 学期

    /** 进宿舍详情时拉学期列表（与成员列表一起）。 */
    fun loadTerms() {
        if (_state.value.dorm == null) return
        viewModelScope.launch {
            _state.update { it.copy(termsLoading = true, termsError = null) }
            when (val result = repository.terms()) {
                is ApiResult.Success -> _state.update {
                    it.copy(termsLoading = false, terms = result.data, termsError = null)
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(termsLoading = false, termsError = result.error.message)
                }
            }
        }
    }

    /** 新增学期（只有宿舍长可写）：校验在 [TermValidation]，服务端再校验一次。 */
    fun createTerm(
        name: String,
        startDate: String,
        endDate: String,
        onSaved: () -> Unit = {},
    ) {
        if (_state.value.termsSaving) return
        val trimmedName = name.trim()
        termInputError(trimmedName, startDate, endDate)?.let { message ->
            _state.update { it.copy(termFormError = message) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(termsSaving = true, termFormError = null) }
            when (val result = repository.createTerm(trimmedName, startDate, endDate)) {
                is ApiResult.Success -> {
                    _state.update { latest ->
                        latest.copy(
                            termsSaving = false,
                            terms = (latest.terms + result.data)
                                .distinctBy { it.id }
                                .sortedBy { it.startDate },
                            termFormError = null,
                        )
                    }
                    refreshAudit()
                    onSaved()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(termsSaving = false, termFormError = result.error.message)
                }
            }
        }
    }

    /** 修改学期（只有宿舍长可写）。 */
    fun updateTerm(
        id: String,
        name: String,
        startDate: String,
        endDate: String,
        onSaved: () -> Unit = {},
    ) {
        if (_state.value.termsSaving) return
        val trimmedName = name.trim()
        termInputError(trimmedName, startDate, endDate)?.let { message ->
            _state.update { it.copy(termFormError = message) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(termsSaving = true, termFormError = null) }
            when (val result = repository.updateTermFields(id, trimmedName, startDate, endDate)) {
                is ApiResult.Success -> {
                    _state.update { latest ->
                        latest.copy(
                            termsSaving = false,
                            terms = latest.terms
                                .map { if (it.id == id) result.data else it }
                                .sortedBy { it.startDate },
                            termFormError = null,
                        )
                    }
                    refreshAudit()
                    onSaved()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(termsSaving = false, termFormError = result.error.message)
                }
            }
        }
    }

    /** 删除学期（二次确认由界面负责）。 */
    fun deleteTerm(id: String, onDone: () -> Unit = {}) {
        if (_state.value.termsSaving) return
        viewModelScope.launch {
            _state.update { it.copy(termsSaving = true, termFormError = null) }
            when (val result = repository.deleteTerm(id)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(termsSaving = false, terms = result.data, termFormError = null)
                    }
                    refreshAudit()
                    onDone()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(termsSaving = false, termFormError = result.error.message)
                }
            }
        }
    }

    fun clearTermFormError() = _state.update { it.copy(termFormError = null) }

    // -------------------------------------------------------------- 管理日志

    /** 进宿舍详情时拉第一页管理日志（只读）。 */
    fun loadAudit() {
        if (_state.value.dorm == null) return
        viewModelScope.launch {
            _state.update { it.copy(auditLoading = true, auditError = null) }
            when (val result = repository.audit()) {
                is ApiResult.Success -> _state.update {
                    it.copy(
                        auditLoading = false,
                        audit = result.data.items,
                        auditNextCursor = result.data.nextCursor,
                        auditError = null,
                    )
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(auditLoading = false, auditError = result.error.message)
                }
            }
        }
    }

    /** 触底加载下一页（不闪加载态，只在底部提示）。 */
    fun loadMoreAudit() {
        val cursor = _state.value.auditNextCursor ?: return
        val current = _state.value
        if (current.auditLoading || current.auditLoadingMore) return
        viewModelScope.launch {
            _state.update { it.copy(auditLoadingMore = true) }
            when (val result = repository.audit(cursor = cursor)) {
                is ApiResult.Success -> _state.update { latest ->
                    // 翻页期间可能有新事件写进来：按 id 去重
                    val seen = latest.audit.mapTo(mutableSetOf()) { it.id }
                    latest.copy(
                        auditLoadingMore = false,
                        audit = latest.audit + result.data.items.filter { seen.add(it.id) },
                        auditNextCursor = result.data.nextCursor,
                        auditError = null,
                    )
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(auditLoadingMore = false, auditError = result.error.message)
                }
            }
        }
    }

    /** 宿舍写操作成功后静默刷新第一页日志（不闪加载态）。 */
    private fun refreshAudit() {
        if (_state.value.dorm == null) return
        viewModelScope.launch {
            when (val result = repository.audit()) {
                is ApiResult.Success -> _state.update {
                    it.copy(audit = result.data.items, auditNextCursor = result.data.nextCursor, auditError = null)
                }

                is ApiResult.Failure -> Unit
            }
        }
    }

    // -------------------------------------------------------------- 被移出记录

    /** `GET /me/removed`：宿舍空态里的「你已被移出 X」提示卡。 */
    fun loadRemoved() {
        viewModelScope.launch {
            _state.update { it.copy(removedLoading = true) }
            // 与宿舍信息并行拉，两个接口互不依赖
            val removed = async { meRepository.removedFrom() }
            when (val result = removed.await()) {
                is ApiResult.Success -> _state.update {
                    it.copy(removedLoading = false, removed = result.data)
                }

                // 提示卡是「加分项」：拉不到就当没有，不打断空态里的创建/加入
                is ApiResult.Failure -> _state.update {
                    it.copy(removedLoading = false, removed = emptyList())
                }
            }
        }
    }

    private fun clearRemoved() = _state.update { it.copy(removed = emptyList(), removedLoading = false) }

    /** 学期表单的本地校验（空名称 / 超长 / 区间非法）。 */
    private fun termInputError(name: String, startDate: String, endDate: String): String? = when {
        name.isEmpty() -> "请输入学期名称"
        name.length > TERM_NAME_MAX -> "学期名称最多 20 个字符"
        else -> TermValidation.rangeError(startDate, endDate)
    }

    companion object {
        private const val DORM_NAME_MAX = 20
        private const val INVITE_LENGTH = 6
        private const val TERM_NAME_MAX = 20

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { DormViewModel(AppGraph.dormRepository, AppGraph.meRepository) }
        }
    }
}
