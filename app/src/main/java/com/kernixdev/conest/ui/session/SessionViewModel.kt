package com.kernixdev.conest.ui.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.data.repository.AuthRepository
import com.kernixdev.conest.data.session.SessionState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 全局会话：启动时恢复登录态，提供登出。
 * 根路由只认这一份状态，登录/注册成功后会自动切到主界面。
 */
class SessionViewModel(private val authRepository: AuthRepository) : ViewModel() {

    val session: StateFlow<SessionState> = authRepository.session

    init {
        authRepository.bootstrap()
    }

    fun logout() {
        viewModelScope.launch { authRepository.logout() }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { SessionViewModel(AppGraph.authRepository) }
        }
    }
}
