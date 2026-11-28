package com.kernixdev.conest.data.repository

import com.kernixdev.conest.core.net.ApiError
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.net.AuthApi
import com.kernixdev.conest.core.net.ConestApi
import com.kernixdev.conest.core.net.TokenStore
import com.kernixdev.conest.core.net.apiCall
import com.kernixdev.conest.core.net.apiCallUnit
import com.kernixdev.conest.core.net.dto.AuthSessionDto
import com.kernixdev.conest.core.net.dto.EmailCodeRequest
import com.kernixdev.conest.core.net.dto.LoginRequest
import com.kernixdev.conest.core.net.dto.MeDto
import com.kernixdev.conest.core.net.dto.RegisterRequest
import com.kernixdev.conest.core.net.toAuthTokens
import com.kernixdev.conest.data.session.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 认证仓库：注册 / 登录 / 验证码 / 登出 / 启动登录态恢复。
 *
 * - 令牌落盘交给 [TokenStore]，这里只管「什么时候写、什么时候清」。
 * - [session] 是全局唯一登录态，根路由与「我的」页都读它。
 * - `TokenAuthenticator` 刷新失败会清空令牌，这里观察到清空就把界面切回登录页。
 */
class AuthRepository(
    private val authApi: AuthApi,
    private val conestApi: ConestApi,
    private val tokenStore: TokenStore,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {

    private val _session = MutableStateFlow<SessionState>(SessionState.Loading)
    val session: StateFlow<SessionState> = _session.asStateFlow()

    private var bootstrapped = false

    init {
        scope.launch {
            tokenStore.tokens.collect { tokens ->
                if (tokens == null && _session.value is SessionState.LoggedIn) {
                    _session.value = SessionState.LoggedOut
                }
            }
        }
    }

    /**
     * 启动时恢复登录态：有令牌就调一次 `GET /me` 验证；没令牌直接进登录页。
     * 重复调用无副作用（AppRoot 重组不会重复打接口）。
     */
    fun bootstrap() {
        if (bootstrapped) return
        bootstrapped = true
        scope.launch {
            val tokens = tokenStore.load()
            if (tokens == null) {
                _session.value = SessionState.LoggedOut
                return@launch
            }
            when (val result = apiCall { conestApi.getMe() }) {
                is ApiResult.Success -> _session.value = SessionState.LoggedIn(result.data)
                is ApiResult.Failure -> {
                    // 401 已由 TokenAuthenticator 处理过，这里兜底（网络失败也算一次失败，但不清令牌）
                    if (result.error is ApiError.Business || result.error is ApiError.Http) {
                        tokenStore.clear()
                        _session.value = SessionState.LoggedOut
                    } else {
                        _session.value = SessionState.LoggedOut
                    }
                }
            }
        }
    }

    /** 发送邮箱验证码，返回冷却秒数。 */
    suspend fun requestEmailCode(email: String, purpose: String): ApiResult<Long> =
        when (val result = apiCall { authApi.sendEmailCode(EmailCodeRequest(email.trim(), purpose)) }) {
            is ApiResult.Success -> ApiResult.Success(result.data.cooldownSeconds)
            is ApiResult.Failure -> result
        }

    suspend fun register(
        email: String,
        password: String,
        code: String,
        nickname: String,
    ): ApiResult<MeDto> {
        val result = apiCall {
            authApi.register(
                RegisterRequest(
                    email = email.trim(),
                    password = password,
                    code = code.trim(),
                    nickname = nickname.trim(),
                ),
            )
        }
        return when (result) {
            is ApiResult.Success -> applySession(result.data)
            is ApiResult.Failure -> result
        }
    }

    suspend fun login(email: String, password: String, code: String): ApiResult<MeDto> {
        val result = apiCall {
            authApi.login(LoginRequest(email = email.trim(), password = password, code = code.trim()))
        }
        return when (result) {
            is ApiResult.Success -> applySession(result.data)
            is ApiResult.Failure -> result
        }
    }

    suspend fun logout() {
        if (tokenStore.current != null) {
            // 服务端吊销失败也让本地退出，不然用户会卡在登录态
            apiCallUnit { authApi.logout() }
        }
        tokenStore.clear()
        _session.value = SessionState.LoggedOut
    }

    /** 资料页改完昵称/头像后同步一次会话，避免主界面还显示旧资料。 */
    fun updateUser(user: MeDto) {
        if (_session.value is SessionState.LoggedIn) {
            _session.value = SessionState.LoggedIn(user)
        }
    }

    private suspend fun applySession(session: AuthSessionDto): ApiResult<MeDto> {
        val user = session.user
            ?: return ApiResult.Failure(ApiError.Unexpected("登录响应缺少用户信息"))
        tokenStore.save(session.toAuthTokens())
        _session.value = SessionState.LoggedIn(user)
        return ApiResult.Success(user)
    }
}
