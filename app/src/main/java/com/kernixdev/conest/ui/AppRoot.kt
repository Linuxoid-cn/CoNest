package com.kernixdev.conest.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * 应用级路由。P0 只有主界面（底部三 Tab 由 [MainScreen] 自己管理）。
 *
 * 后续扩展位置：
 * - P1 认证：Splash / Login / Register
 * - P3 宿舍：CreateDorm / JoinDorm
 * - P5 记账：ExpenseEditor / ExpenseDetail
 */
enum class AppRoute {
    Main,
}

/**
 * 根组合：只负责应用级路由，不写业务逻辑。
 * 没引入 Navigation 库（约束：架构保持简单），用 `rememberSaveable` + `BackHandler` 管够。
 */
@Composable
fun AppRoot() {
    var route by rememberSaveable { mutableStateOf(AppRoute.Main) }

    BackHandler(enabled = route != AppRoute.Main) {
        route = AppRoute.Main
    }

    when (route) {
        AppRoute.Main -> MainScreen()
    }
}
