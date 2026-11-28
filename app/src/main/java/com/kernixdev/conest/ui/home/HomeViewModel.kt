package com.kernixdev.conest.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.data.repository.MeRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 主页 ViewModel：发起一次 `GET /me`，把结果转成 [HomeUiState]。
 *
 * 这里就是 P0 的验收点：Mock 模式下拿假数据，切真实后端时这一层一行都不用改。
 */
class HomeViewModel(private val repository: MeRepository) : ViewModel() {

    private val _state = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = HomeUiState.Loading
            _state.value = when (val result = repository.currentUser()) {
                is ApiResult.Success -> HomeUiState.Ready(result.data)
                is ApiResult.Failure -> HomeUiState.Failed(result.error.message)
            }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { HomeViewModel(AppGraph.meRepository) }
        }
    }
}
