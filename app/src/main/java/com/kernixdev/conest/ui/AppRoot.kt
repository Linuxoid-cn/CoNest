package com.kernixdev.conest.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kernixdev.conest.R
import com.kernixdev.conest.data.session.SessionState
import com.kernixdev.conest.ui.auth.AuthScreen
import com.kernixdev.conest.ui.session.SessionViewModel
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text

/**
 * 根组合：只做「会话 → 页面」的路由，不写业务逻辑。
 *
 * - Loading：读本地令牌 / 校验登录态 → 启动占位页
 * - LoggedOut：登录 / 注册页
 * - LoggedIn：主界面（三 Tab）
 *
 * 没引入 Navigation 库（约束：架构保持简单）。P3/P5 需要在主界面内部再跳页时，
 * 在 [MainScreen] 里加自己的页面栈即可。
 */
@Composable
fun AppRoot(
    sessionViewModel: SessionViewModel = viewModel(factory = SessionViewModel.Factory),
) {
    val session by sessionViewModel.session.collectAsStateWithLifecycle()

    when (session) {
        SessionState.Loading -> SplashScreen()
        SessionState.LoggedOut -> AuthScreen()
        is SessionState.LoggedIn -> {
            val loggedIn = session as SessionState.LoggedIn
            MainScreen(
                user = loggedIn.user,
                onLogout = sessionViewModel::logout,
            )
        }
    }
}

/** 启动占位：等一次本地令牌读取 + `/me` 校验，通常几十毫秒。 */
@Composable
private fun SplashScreen() {
    Scaffold { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = stringResource(R.string.app_name))
        }
    }
}
