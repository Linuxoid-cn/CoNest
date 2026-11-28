package com.kernixdev.conest.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.core.net.dto.MeDto
import com.kernixdev.conest.data.model.SchoolType
import com.kernixdev.conest.data.realtime.RealtimeEventType
import com.kernixdev.conest.ui.bills.BillsScreen
import com.kernixdev.conest.ui.dorm.DormDetailScreen
import com.kernixdev.conest.ui.dorm.DormSetupScreen
import com.kernixdev.conest.ui.dorm.DormViewModel
import com.kernixdev.conest.ui.home.HomeScreen
import com.kernixdev.conest.ui.home.HomeViewModel
import com.kernixdev.conest.ui.navigation.MainTab
import com.kernixdev.conest.ui.profile.ProfileScreen
import com.kernixdev.conest.ui.profile.ProfileViewModel
import com.kernixdev.conest.ui.school.SchoolListScreen
import com.kernixdev.conest.ui.school.SchoolTypeScreen
import com.kernixdev.conest.ui.theme.AppTheme
import com.kernixdev.conest.ui.theme.GlassSupport
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 主界面内部的页面栈（宿舍 + 选校）。 */
private enum class MainPage {
    Tabs,
    DormSetup,
    DormDetail,
    SchoolType,
    SchoolList,
}

/**
 * 应用主界面：内容区 + 悬浮的液态玻璃胶囊导航栏。
 *
 * 内容层用 [layerBackdrop] 记录背景作为采样源，导航栏自身不参与采样，避免自采样。
 * 宿舍与选校页面覆盖在 Tab 之上（不显示导航栏），返回键逐级退回。
 * 学校挂在个人资料上：选校从「我的」进入，选完写回 `PATCH /me`。
 */
@Composable
fun MainScreen(
    user: MeDto,
    onLogout: () -> Unit,
    homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory),
    dormViewModel: DormViewModel = viewModel(factory = DormViewModel.Factory),
    profileViewModel: ProfileViewModel = viewModel(factory = ProfileViewModel.Factory),
) {
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var page by rememberSaveable { mutableStateOf(MainPage.Tabs) }
    var schoolTypeName by rememberSaveable { mutableStateOf<String?>(null) }
    val backdrop = rememberLayerBackdrop()
    val homeState by homeViewModel.state.collectAsStateWithLifecycle()
    val dormState by dormViewModel.state.collectAsStateWithLifecycle()

    // 换账号（退出后重新登录）时，这两个 ViewModel 是 Activity 作用域的旧实例，
    // 必须按用户 id 重新拉一次，否则首页自检与宿舍状态会停留在上一个账号。
    // 首帧不重复请求（ViewModel 的 init 已经拉过一次）。
    var lastUserId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(user.id) {
        if (lastUserId != null && lastUserId != user.id) {
            homeViewModel.refresh()
            dormViewModel.refresh()
        }
        lastUserId = user.id
    }

    // 实时通道：进入主界面即连接，离开（登出/销毁）断开。
    val realtime = AppGraph.realtime
    DisposableEffect(user.id) {
        realtime.connect()
        onDispose { realtime.disconnect() }
    }
    LaunchedEffect(user.id) {
        realtime.events.collect { event ->
            when (event.type) {
                // 有人加入：成员列表要刷，宿舍的 memberCount 也在变，一起拉
                RealtimeEventType.MEMBER_JOINED -> {
                    dormViewModel.refresh()
                    dormViewModel.refreshMembers()
                }

                RealtimeEventType.MEMBER_UPDATED -> dormViewModel.refreshMembers()
                RealtimeEventType.DORM_UPDATED -> dormViewModel.refresh()
            }
        }
    }

    BackHandler(enabled = page != MainPage.Tabs) {
        page = when (page) {
            MainPage.SchoolList -> MainPage.SchoolType
            MainPage.SchoolType -> MainPage.Tabs
            else -> MainPage.Tabs
        }
    }

    when (page) {
        MainPage.Tabs -> MainScaffold(
            selectedIndex = selectedTab,
            onSelect = { selectedTab = it },
            backdrop = backdrop,
        ) { index ->
            when (MainTab.entries[index]) {
                MainTab.Home -> HomeScreen(
                    state = homeState,
                    dormState = dormState,
                    onRetry = homeViewModel::refresh,
                    onOpenDorm = {
                        page = if (dormState.hasDorm) MainPage.DormDetail else MainPage.DormSetup
                    },
                    onRefreshDorm = dormViewModel::refresh,
                )

                MainTab.Bills -> BillsScreen()
                MainTab.Profile -> ProfileScreen(
                    user = user,
                    onLogout = onLogout,
                    onPickSchool = { page = MainPage.SchoolType },
                    viewModel = profileViewModel,
                )
            }
        }

        MainPage.DormSetup -> DormSetupScreen(
            state = dormState,
            onBack = {
                dormViewModel.clearFormError()
                page = MainPage.Tabs
            },
            onCreate = { name ->
                dormViewModel.createDorm(name) { page = MainPage.DormDetail }
            },
            onJoin = { code ->
                dormViewModel.joinDorm(code) { page = MainPage.DormDetail }
            },
        )

        MainPage.DormDetail -> {
            LaunchedEffect(Unit) { dormViewModel.loadMembers() }
            DormDetailScreen(
                state = dormState,
                onBack = { page = MainPage.Tabs },
            )
        }

        MainPage.SchoolType -> SchoolTypeScreen(
            onPick = { type ->
                schoolTypeName = type.name
                page = MainPage.SchoolList
            },
            onBack = { page = MainPage.Tabs },
        )

        MainPage.SchoolList -> {
            val type = schoolTypeName?.let { runCatching { SchoolType.valueOf(it) }.getOrNull() }
            if (type == null) {
                // 状态丢失（例如进程恢复）时退回上一步，避免空页面
                LaunchedEffect(Unit) { page = MainPage.SchoolType }
            } else {
                SchoolListScreen(
                    type = type,
                    selectedName = user.school,
                    onPick = { school ->
                        profileViewModel.setSchool(school.name) { page = MainPage.Tabs }
                    },
                    onBack = { page = MainPage.SchoolType },
                )
            }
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
