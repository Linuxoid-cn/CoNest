package com.kernixdev.conest.ui.dorm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.data.repository.DormRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 宿舍 ViewModel：进入主界面即拉 `GET /dorms/current`，并提供创建 / 加入。
 *
 * 成功后通过回调让调用方决定跳哪个页面（详情或返回主页），ViewModel 不碰导航。
 */
class DormViewModel(private val repository: DormRepository) : ViewModel() {

    private val _state = MutableStateFlow(DormUiState())
    val state: StateFlow<DormUiState> = _state.asStateFlow()

    init {
        refresh()
    }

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

    companion object {
        private const val DORM_NAME_MAX = 20
        private const val INVITE_LENGTH = 6

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { DormViewModel(AppGraph.dormRepository) }
        }
    }
}
