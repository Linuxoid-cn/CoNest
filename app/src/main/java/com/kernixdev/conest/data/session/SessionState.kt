package com.kernixdev.conest.data.session

import com.kernixdev.conest.core.net.dto.MeDto

/** 会话状态：决定根路由去登录页还是主界面。 */
sealed interface SessionState {

    /** 启动中：正在读本地令牌 / 校验登录态。 */
    data object Loading : SessionState

    /** 未登录（没有令牌，或令牌已失效）。 */
    data object LoggedOut : SessionState

    /** 已登录，[user] 是最近一次拿到的用户资料。 */
    data class LoggedIn(val user: MeDto) : SessionState
}
