package com.kernixdev.conest.ui.dorm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.validation.TermValidation
import com.kernixdev.conest.data.repository.DormRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 宿舍 ViewModel：拉 `GET /dorms/current`，并提供创建 / 加入与成员列表。
 *
 * 成功后通过回调让调用方决定跳哪个页面（详情或返回主页），ViewModel 不碰导航。
 *
 * 首次加载与换账号后的重载都由 [com.kernixdev.conest.ui.MainScreen] 的
 * `LaunchedEffect(user.id)` 触发：本 ViewModel 是 Activity 作用域的，
 * 退出登录再登录会复用实例，只有这里主动重拉才不会串账号。
 */
class DormViewModel(private val repository: DormRepository) : ViewModel() {

    private val _state = MutableStateFlow(DormUiState())
    val state: StateFlow<DormUiState> = _state.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, loadError = null) }
            when (val result = repository.current()) {
                is ApiResult.Success -> _state.update {
                    it.copy(loading = false, dorm = result.data, loadError = null)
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
                    onJoined()
                }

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

    // ------------------------------------------------------------------ 学期

    /** 进宿舍详情时拉学期配置（与成员列表一起）。 */
    fun loadTerm() {
        if (_state.value.dorm == null) return
        viewModelScope.launch {
            _state.update { it.copy(termLoading = true, termError = null) }
            when (val result = repository.term()) {
                is ApiResult.Success -> _state.update {
                    it.copy(termLoading = false, term = result.data, termError = null)
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(termLoading = false, termError = result.error.message)
                }
            }
        }
    }

    /** 保存学期区间：校验在 `TermValidation`，服务端再校验一次。 */
    fun saveTerm(name: String, startDate: String, endDate: String, onSaved: () -> Unit) {
        if (_state.value.termSaving) return
        TermValidation.rangeError(startDate, endDate)?.let { message ->
            _state.update { it.copy(termFormError = message) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(termSaving = true, termFormError = null) }
            when (val result = repository.updateTerm(name, startDate, endDate)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(termSaving = false, term = result.data, termError = null)
                    }
                    onSaved()
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(termSaving = false, termFormError = result.error.message)
                }
            }
        }
    }

    fun clearTermFormError() = _state.update { it.copy(termFormError = null) }

    companion object {
        private const val DORM_NAME_MAX = 20
        private const val INVITE_LENGTH = 6

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { DormViewModel(AppGraph.dormRepository) }
        }
    }
}
