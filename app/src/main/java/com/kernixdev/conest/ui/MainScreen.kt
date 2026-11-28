package com.kernixdev.conest.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import com.kernixdev.conest.R
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.core.net.dto.ExpenseDto
import com.kernixdev.conest.core.net.dto.MeDto
import com.kernixdev.conest.core.validation.ExpenseValidation
import com.kernixdev.conest.data.model.SchoolType
import com.kernixdev.conest.data.realtime.RealtimeEventType
import com.kernixdev.conest.ui.bills.BillsScreen
import com.kernixdev.conest.ui.bills.BillsViewModel
import com.kernixdev.conest.ui.bills.ExpenseDetailScreen
import com.kernixdev.conest.ui.bills.ExpenseDetailViewModel
import com.kernixdev.conest.ui.bills.ExpenseDraft
import com.kernixdev.conest.ui.bills.ExpenseEditorScreen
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
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 主界面内部的页面栈（宿舍 + 选校 + 记账详情/编辑）。 */
private enum class MainPage {
    Tabs,
    DormSetup,
    DormDetail,
    SchoolType,
    SchoolList,
    ExpenseDetail,
    ExpenseEditor,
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
    billsViewModel: BillsViewModel = viewModel(factory = BillsViewModel.Factory),
    detailViewModel: ExpenseDetailViewModel = viewModel(factory = ExpenseDetailViewModel.Factory),
) {
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var page by rememberSaveable { mutableStateOf(MainPage.Tabs) }
    var schoolTypeName by rememberSaveable { mutableStateOf<String?>(null) }

    /** 正在查看的账单 id（详情页）。 */
    var selectedExpenseId by rememberSaveable { mutableStateOf<String?>(null) }

    /** 非空 = 进「编辑账单」而不是「记一笔」。 */
    var editingExpenseId by rememberSaveable { mutableStateOf<String?>(null) }

    val backdrop = rememberLayerBackdrop()
    val homeState by homeViewModel.state.collectAsStateWithLifecycle()
    val dormState by dormViewModel.state.collectAsStateWithLifecycle()
    val billsState by billsViewModel.state.collectAsStateWithLifecycle()
    val editorState by billsViewModel.editor.collectAsStateWithLifecycle()
    val detailState by detailViewModel.state.collectAsStateWithLifecycle()

    // 换账号（退出后重新登录）时，这三个 ViewModel 是 Activity 作用域的旧实例，
    // 必须按用户 id 重新拉一次，否则首页自检 / 宿舍 / 账单会停留在上一个账号。
    // 不能只在「id 变了」时刷新：退出登录会让 MainScreen 离开组合，
    // 再登录时 remember 状态已丢失，首帧就是最需要重载的时刻。
    LaunchedEffect(user.id) {
        homeViewModel.refresh()
        dormViewModel.refresh()
        billsViewModel.bindUser(user.id)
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
                RealtimeEventType.DORM_UPDATED -> {
                    dormViewModel.refresh()
                    dormViewModel.loadTerm()
                }
                // 别人记了账/改了账：列表与统计静默重拉；详情页开着的话也要按 id 重拉
                RealtimeEventType.EXPENSE_CREATED,
                RealtimeEventType.EXPENSE_EDITED,
                -> {
                    billsViewModel.refreshQuietly()
                    detailViewModel.reloadCurrent()
                }
            }
        }
    }

    BackHandler(enabled = page != MainPage.Tabs) {
        page = when (page) {
            MainPage.SchoolList -> MainPage.SchoolType
            MainPage.SchoolType -> MainPage.Tabs
            MainPage.ExpenseDetail -> {
                detailViewModel.clear()
                MainPage.Tabs
            }

            MainPage.ExpenseEditor -> {
                billsViewModel.clearFormError()
                if (editingExpenseId != null) {
                    editingExpenseId = null
                    MainPage.ExpenseDetail
                } else {
                    MainPage.Tabs
                }
            }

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

                MainTab.Bills -> BillsScreen(
                    state = billsState,
                    dormState = dormState,
                    onRefresh = billsViewModel::refresh,
                    onLoadMore = billsViewModel::loadMore,
                    onAddExpense = {
                        editingExpenseId = null
                        page = MainPage.ExpenseEditor
                    },
                    onOpenDorm = {
                        page = if (dormState.hasDorm) MainPage.DormDetail else MainPage.DormSetup
                    },
                    onSelectPeriod = billsViewModel::selectPeriod,
                    onOpenExpense = { expenseId ->
                        selectedExpenseId = expenseId
                        page = MainPage.ExpenseDetail
                    },
                    onSetupTerm = { page = MainPage.DormDetail },
                )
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
            LaunchedEffect(Unit) {
                dormViewModel.loadMembers()
                dormViewModel.loadTerm()
            }
            DormDetailScreen(
                state = dormState,
                onBack = { page = MainPage.Tabs },
                onSaveTerm = { name, startDate, endDate ->
                    dormViewModel.saveTerm(name, startDate, endDate) {
                        // 学期变了：账单页的 term 统计要重算
                        billsViewModel.refresh()
                    }
                },
                onTransferLeader = { memberId ->
                    dormViewModel.transferLeader(memberId) {
                        // 转让后自己的改账权限消失：账单页与详情页都要按新身份重算
                        billsViewModel.refresh()
                        detailViewModel.reloadCurrent()
                    }
                },
                onRename = { name ->
                    dormViewModel.renameDorm(name) { billsViewModel.refresh() }
                },
                onRemoveMember = { memberId ->
                    // 成员变了：付款人/分摊候选与统计都要重算
                    dormViewModel.removeMember(memberId) {
                        billsViewModel.refresh()
                        detailViewModel.reloadCurrent()
                    }
                },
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

        MainPage.ExpenseDetail -> {
            val expenseId = selectedExpenseId
            if (expenseId == null) {
                // 状态丢失（进程恢复）时退回账单页，避免空页面
                LaunchedEffect(Unit) { page = MainPage.Tabs }
            } else {
                LaunchedEffect(Unit) { detailViewModel.load(expenseId) }
                ExpenseDetailScreen(
                    state = detailState,
                    // 只有宿舍长能改/作废；普通成员只读（服务端同样会拦，返回 3005）
                    canManage = dormState.isLeader,
                    onBack = {
                        detailViewModel.clear()
                        page = MainPage.Tabs
                    },
                    onEdit = {
                        editingExpenseId = expenseId
                        page = MainPage.ExpenseEditor
                    },
                    onRevoke = {
                        detailState.expense?.let { expense ->
                            detailViewModel.revoke(expense.id, expense.version) {
                                // 作废后列表要显示「作废」徽标，统计要把它排除
                                billsViewModel.refreshQuietly()
                            }
                        }
                    },
                    onRestore = {
                        detailState.expense?.let { expense ->
                            detailViewModel.restore(expense.id, expense.version) {
                                // 撤销作废后统计要把它加回来，列表徽标变成「改」
                                billsViewModel.refreshQuietly()
                            }
                        }
                    },
                    onRefresh = { detailViewModel.load(expenseId) },
                )
            }
        }

        MainPage.ExpenseEditor -> {
            // 编辑模式：详情还没加载（例如进程恢复）时先拉一次，避免误把「编辑」当「新增」
            val editing = editingExpenseId?.let { editorId ->
                detailState.expense?.takeIf { it.id == editorId }
            }
            if (editingExpenseId != null && editing == null) {
                LaunchedEffect(editingExpenseId) {
                    editingExpenseId?.let { detailViewModel.load(it) }
                }
                PageLoading(
                    title = stringResource(R.string.expense_edit_title),
                    onBack = {
                        editingExpenseId = null
                        page = MainPage.ExpenseDetail
                    },
                )
            } else {
                // 付款人候选来自本宿舍成员，进页拉一次
                LaunchedEffect(Unit) { billsViewModel.loadEditor(user.id) }
                ExpenseEditorScreen(
                    state = editorState,
                    initial = editing?.toDraft(),
                    isEditing = editing != null,
                    onBack = {
                        billsViewModel.clearFormError()
                        page = if (editing != null) {
                            editingExpenseId = null
                            MainPage.ExpenseDetail
                        } else {
                            MainPage.Tabs
                        }
                    },
                    onSave = { draft ->
                        if (editing != null) {
                            billsViewModel.updateExpense(editing, draft) {
                                // 回到详情：详情页的 LaunchedEffect 会按 id 重拉版本/历史/校验
                                editingExpenseId = null
                                page = MainPage.ExpenseDetail
                            }
                        } else {
                            billsViewModel.submit(draft) {
                                // 保存成功回到账单页（Tab 仍停在「账单」）
                                selectedTab = MainTab.Bills.ordinal
                                page = MainPage.Tabs
                            }
                        }
                    },
                )
            }
        }
    }
}

/** 编辑页的兜底占位：详情还没拉回来时用，避免把「编辑」当成「新增」。 */
@Composable
private fun PageLoading(title: String, onBack: () -> Unit) {
    Scaffold(topBar = { SmallTopAppBar(title = title) }) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(stringResource(R.string.expense_detail_loading))
            TextButton(
                text = stringResource(R.string.action_back),
                onClick = onBack,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/** 详情 → 编辑页的初值：金额按「分 → 元」还原成两位小数；类别与分摊照抄当前账单。 */
private fun ExpenseDto.toDraft(): ExpenseDraft = ExpenseDraft(
    amountText = ExpenseValidation.formatAmountInput(amountMinor),
    currency = currency,
    note = note,
    payerId = payerId,
    category = category,
    splitMemberIds = splits.map { it.memberId },
)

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
