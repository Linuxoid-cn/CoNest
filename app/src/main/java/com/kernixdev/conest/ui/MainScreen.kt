package com.kernixdev.conest.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kernixdev.conest.core.net.dto.MeDto
import com.kernixdev.conest.ui.bills.BillsScreen
import com.kernixdev.conest.ui.home.HomeScreen
import com.kernixdev.conest.ui.home.HomeViewModel
import com.kernixdev.conest.ui.navigation.MainTab
import com.kernixdev.conest.ui.profile.ProfileScreen
import com.kernixdev.conest.ui.theme.AppTheme
import com.kernixdev.conest.ui.theme.GlassSupport
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 应用主界面：内容区 + 悬浮的液态玻璃胶囊导航栏。
 *
 * 内容层用 [layerBackdrop] 记录背景作为采样源，导航栏自身不参与采样，避免自采样。
 * [user] 是当前登录用户，[onLogout] 由「我的」页的退出登录按钮触发。
 */
@Composable
fun MainScreen(
    user: MeDto,
    onLogout: () -> Unit,
    homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory),
) {
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    val backdrop = rememberLayerBackdrop()
    val homeState by homeViewModel.state.collectAsStateWithLifecycle()

    MainScaffold(
        selectedIndex = selectedTab,
        onSelect = { selectedTab = it },
        backdrop = backdrop,
    ) { index ->
        when (MainTab.entries[index]) {
            MainTab.Home -> HomeScreen(
                state = homeState,
                onRetry = homeViewModel::refresh,
            )

            MainTab.Bills -> BillsScreen()
            MainTab.Profile -> ProfileScreen(
                user = user,
                onLogout = onLogout,
            )
        }
    }
}

/**
 * 无状态外壳：负责背景采样层与玻璃导航栏的布局，页面内容由 [content] 注入。
 */
@Composable
private fun MainScaffold(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    backdrop: LayerBackdrop,
    content: @Composable (Int) -> Unit,
) {
    val tabs = MainTab.entries

    Box(modifier = Modifier.fillMaxSize()) {
        // 内容层：记录背景供玻璃导航栏采样
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .background(MiuixTheme.colorScheme.background),
        ) {
            Crossfade(targetState = selectedIndex, label = "main-tab") { index ->
                content(index)
            }
        }

        // 液态玻璃胶囊导航栏（默认形状即四角 50% 的胶囊）
        GlassNavigationBar(
            items = tabs.map { tab ->
                GlassNavigationItem(
                    icon = tab.icon,
                    label = stringResource(tab.labelRes),
                )
            },
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            // 玻璃着色器不可用时传 null：导航栏退回主题纯色填充，不会崩
            backdrop = backdrop.takeIf { GlassSupport.isAvailable },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 24.dp),
        )
    }
}

@Preview
@Composable
private fun MainScaffoldPreview() {
    AppTheme {
        val backdrop = rememberLayerBackdrop()
        MainScaffold(
            selectedIndex = 0,
            onSelect = {},
            backdrop = backdrop,
        ) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp)) {
                Text("主页占位内容")
            }
        }
    }
}
