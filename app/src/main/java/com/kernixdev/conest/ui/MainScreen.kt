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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kernixdev.conest.R
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.core.i18n.AppPrefs
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.net.dto.ExpenseDto
import com.kernixdev.conest.core.net.dto.MeDto
import com.kernixdev.conest.core.validation.ExpenseValidation
import com.kernixdev.conest.data.model.SchoolType
import com.kernixdev.conest.data.realtime.RealtimeEvent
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
import com.kernixdev.conest.ui.notify.NotificationHelper
import com.kernixdev.conest.ui.profile.ProfileScreen
import com.kernixdev.conest.ui.profile.ProfileViewModel
import com.kernixdev.conest.ui.repayment.RepaymentScreen
import com.kernixdev.conest.ui.repayment.RepaymentViewModel
import com.kernixdev.conest.ui.school.SchoolListScreen
import com.kernixdev.conest.ui.school.SchoolTypeScreen
import com.kernixdev.conest.ui.settings.SettingsScreen
import com.kernixdev.conest.ui.theme.AmbientBackdrop
import com.kernixdev.conest.ui.theme.AppTheme
import com.kernixdev.conest.ui.theme.GlassSupport
import com.kernixdev.conest.ui.common.openInBrowser
import com.kernixdev.conest.ui.update.UpdateDialog
import com.kernixdev.conest.ui.update.UpdateViewModel
import kotlinx.coroutines.delay
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 主界面内部的页面栈（宿舍 + 选校 + 记账详情/编辑 + 还款 + 设置）。 */
private enum class MainPage {
    Tabs,
    DormSetup,
    DormDetail,
    SchoolType,
    SchoolList,
    ExpenseDetail,
    ExpenseEditor,
    Repayment,
    Settings,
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
    repaymentViewModel: RepaymentViewModel = viewModel(factory = RepaymentViewModel.Factory),
    updateViewModel: UpdateViewModel = viewModel(factory = UpdateViewModel.Factory),
) {
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var page by rememberSaveable { mutableStateOf(MainPage.Tabs) }
    var schoolTypeName by rememberSaveable { mutableStateOf<String?>(null) }

    /** 正在查看的账单 id（详情页）。 */
    var selectedExpenseId by rememberSaveable { mutableStateOf<String?>(null) }

    /** 详情页是从哪进来的：从还款页点进去的，返回要回还款页而不是首页。 */
    var detailOrigin by rememberSaveable { mutableStateOf(MainPage.Tabs) }

    /** 非空 = 进「编辑账单」而不是「记一笔」。 */
    var editingExpenseId by rememberSaveable { mutableStateOf<String?>(null) }

    val backdrop = rememberLayerBackdrop()
    val homeState by homeViewModel.state.collectAsStateWithLifecycle()
    val dormState by dormViewModel.state.collectAsStateWithLifecycle()
    val billsState by billsViewModel.state.collectAsStateWithLifecycle()
    val editorState by billsViewModel.editor.collectAsStateWithLifecycle()
    val detailState by detailViewModel.state.collectAsStateWithLifecycle()
    val repaymentState by repaymentViewModel.state.collectAsStateWithLifecycle()
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()

    /** 更新包下载页打不开（没有浏览器 / 链接非法）时，弹窗里给一行提示。 */
    var updateLinkError by remember { mutableStateOf(false) }

    // 换账号（退出后重新登录）时，这三个 ViewModel 是 Activity 作用域的旧实例，
    // 必须按用户 id 重新拉一次，否则首页自检 / 宿舍 / 账单会停留在上一个账号。
    // 不能只在「id 变了」时刷新：退出登录会让 MainScreen 离开组合，
    // 再登录时 remember 状态已丢失，首帧就是最需要重载的时刻。
    LaunchedEffect(user.id) {
        homeViewModel.refresh()
        dormViewModel.refresh()
        billsViewModel.bindUser(user.id)
        repaymentViewModel.refresh()
    }


    // 实时通道：进入主界面即连接，离开（登出/销毁）断开。
    val realtime = AppGraph.realtime
    DisposableEffect(user.id) {
        realtime.connect()
        onDispose { realtime.disconnect() }
    }

    // ------------------------------------------------------------------ 通知
    // 本地通知（不接 FCM）：实时事件先到就由实时分支发；实时通道不可用（例如服务端 WS 还是 501）
    // 时靠轮询兜底。两者共用一个「已通知过的账单 id」集合，同一笔账只会响一次。
    val context = LocalContext.current
    val notificationHelper = remember { NotificationHelper(context) }
    val notifiedExpenseIds = remember { LinkedHashSet<String>() }

    // 进主界面查一次更新（设置页里可以关掉「启动时检查更新」）。
    // 失败保持安静：更新检查不该在首页弹错误，设置页里点「检查更新」才给回执。
    LaunchedEffect(user.id) {
        if (AppPrefs.autoCheckUpdate(context)) updateViewModel.check(manual = false)
    }

    LaunchedEffect(user.id) { notificationHelper.ensureChannels() }

    LaunchedEffect(user.id) {
        realtime.events.collect { event ->
            when (event.type) {
                // 有人加入：成员列表要刷，宿舍的 memberCount 也在变，一起拉
                RealtimeEventType.MEMBER_JOINED -> {
                    dormViewModel.refresh()
                    dormViewModel.refreshMembers()
                    notificationHelper.notifyMember(event.memberNickname())
                }

                RealtimeEventType.MEMBER_UPDATED -> dormViewModel.refreshMembers()
                RealtimeEventType.DORM_UPDATED -> {
                    dormViewModel.refresh()
                    dormViewModel.loadTerms()
                }
                // 别人记了账/改了账：列表与统计静默重拉；详情页开着的话也要按 id 重拉
                RealtimeEventType.EXPENSE_CREATED,
                RealtimeEventType.EXPENSE_EDITED,
                -> {
                    billsViewModel.refreshQuietly()
                    detailViewModel.reloadCurrent()

                    if (event.type == RealtimeEventType.EXPENSE_CREATED) {
                        val expense = event.expensePayload()
                        if (expense != null && expense.id.isNotBlank()) {
                            // 只提醒「别人记的账」；actorId 缺失（老服务端 / Mock 之外的实现）时无法区分，
                            // 退化为「不区分自己，前台事件也发通知」，并在代码注释里写明这个取舍。
                            val fromOthers = expense.actorId.isBlank() || expense.actorId != user.id
                            if (fromOthers && notifiedExpenseIds.add(expense.id)) {
                                notificationHelper.notifyExpense(
                                    note = expense.note,
                                    amountText = ExpenseValidation.formatAmount(
                                        expense.amountMinor,
                                        expense.currency.ifBlank { "CNY" },
                                    ),
                                    payerName = expense.payerName,
                                )
                                trimNotified(notifiedExpenseIds)
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * 轮询兜底 + **变更检测**：实时通道不可用（服务端 WS 仍是 501）时，
     * 这里就是「别人改了账 / 管理后台远程作废」传达到客户端的唯一通路。
     *
     * 每 [POLL_INTERVAL_MS] 拉一次最新 [POLL_PAGE_SIZE] 条，算一个指纹
     * `id:version:status`：指纹变了就静默重拉列表与统计、并刷新开着的详情页。
     * 所以后台作废一笔账后，客户端最迟一个轮询周期就会显示「作废」，
     * 不再需要用户手动下拉刷新（旧实现只比较「有没有新 id」，改账与作废永远发现不了）。
     */
    LaunchedEffect(user.id) {
        var baselineCaptured = false
        var lastFingerprint: String? = null
        while (true) {
            delay(POLL_INTERVAL_MS)
            when (val result = AppGraph.expenseRepository.list(limit = POLL_PAGE_SIZE)) {
                is ApiResult.Success -> {
                    val items = result.data.items
                    val fingerprint = items.joinToString("|") { "${it.id}:${it.version}:${it.status}" }
                    if (lastFingerprint != null && fingerprint != lastFingerprint) {
                        billsViewModel.refreshQuietly()
                        detailViewModel.reloadCurrent()
                    }
                    lastFingerprint = fingerprint

                    if (!baselineCaptured) {
                        // 首次只记基线：进入应用不该被历史账单轰炸
                        items.forEach { notifiedExpenseIds.add(it.id) }
                        baselineCaptured = true
                    } else {
                        items.asReversed().forEach { expense ->
                            if (notifiedExpenseIds.add(expense.id) && expense.payerId != user.id) {
                                notificationHelper.notifyExpense(
                                    note = expense.note,
                                    amountText = ExpenseValidation.formatAmount(
                                        expense.amountMinor,
                                        expense.currency,
                                    ),
                                    payerName = expense.payerName,
                                )
                            }
                        }
                        trimNotified(notifiedExpenseIds)
                    }
                }

                is ApiResult.Failure -> Unit
            }
        }
    }

    /**
     * 回到前台立刻同步一次。
     *
     * 用户被管理员远程作废了账，通常是「切出去看后台、再切回 App」——
     * 这一个观察者让那次切换本身就是一次刷新，不用等轮询，也不用下拉。
     */
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, user.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                billsViewModel.refreshQuietly()
                detailViewModel.reloadCurrent()
                repaymentViewModel.refresh(quiet = true)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    /**
     * 被移出宿舍：`GET /dorms/current` 变成「没有宿舍」且 `/me/removed` 有记录时推一条系统通知。
     *
     * 「有宿舍 → 没宿舍」这个转变本身由 `DormViewModel.refresh` 触发的 `loadRemoved()` 提供数据，
     * 这里只按 `removedAt` 去重（同一条移除记录只通知一次）。
     */
    var notifiedRemovalAt by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(dormState.hasDorm, dormState.loading, dormState.removed) {
        val removed = dormState.removed.firstOrNull() ?: return@LaunchedEffect
        if (dormState.hasDorm || dormState.loading) return@LaunchedEffect
        if (removed.removedAt == notifiedRemovalAt) return@LaunchedEffect
        notifiedRemovalAt = removed.removedAt
        notificationHelper.notifyRemoved(removed.dormName)
    }

    BackHandler(enabled = page != MainPage.Tabs) {
        page = when (page) {
            MainPage.SchoolList -> MainPage.SchoolType
            MainPage.SchoolType -> MainPage.Tabs
            MainPage.ExpenseDetail -> {
                detailViewModel.clear()
                detailOrigin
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

    // 所有页面共用一层渐变柔光底：各页自己的 Scaffold 都是透明的，底子只在这里画一次
    Box(modifier = Modifier.fillMaxSize()) {
        AmbientBackdrop()
        when (page) {
            MainPage.Tabs -> MainScaffold(
            selectedIndex = selectedTab,
            onSelect = { index ->
                val changed = index != selectedTab
                selectedTab = index
                // 切回「账单」tab 时静默同步一次：别人/后台刚改过的账立刻反映出来
                if (changed && MainTab.entries[index] == MainTab.Bills) billsViewModel.refreshQuietly()
            },
            backdrop = backdrop,
        ) { index ->
            when (MainTab.entries[index]) {
                MainTab.Home -> HomeScreen(
                    state = homeState,
                    dormState = dormState,
                    repayment = repaymentState,
                    update = updateState,
                    currentVersionCode = updateViewModel.currentVersionCode,
                    currentVersionName = updateViewModel.currentVersionName,
                    onCheckUpdate = { updateViewModel.check(manual = true) },
                    onRetry = homeViewModel::refresh,
                    onOpenDorm = {
                        page = if (dormState.hasDorm) MainPage.DormDetail else MainPage.DormSetup
                    },
                    onRefreshDorm = dormViewModel::refresh,
                    onOpenRepayment = {
                        repaymentViewModel.refresh(quiet = true)
                        page = MainPage.Repayment
                    },
                    onViewOrders = {
                        selectedTab = MainTab.Bills.ordinal
                        billsViewModel.refreshQuietly()
                    },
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
                        detailOrigin = MainPage.Tabs
                        selectedExpenseId = expenseId
                        page = MainPage.ExpenseDetail
                    },
                    onSetupTerm = { page = MainPage.DormDetail },
                    onSelectTerm = billsViewModel::selectTerm,
                    // P15：全部 / 未还 / 待确认 / 已还
                    onSelectSettleFilter = billsViewModel::selectSettleFilter,
                    // 导出的「拉全量」交给 ViewModel，写文件与分享留在屏幕层（那里有 Context）
                    onExportLoad = billsViewModel::loadAllForExport,
                )
                MainTab.Profile -> ProfileScreen(
                    user = user,
                    onLogout = onLogout,
                    onPickSchool = { page = MainPage.SchoolType },
                    onOpenSettings = { page = MainPage.Settings },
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
                dormViewModel.loadTerms()
                dormViewModel.loadAudit()
            }
            DormDetailScreen(
                state = dormState,
                onBack = { page = MainPage.Tabs },
                onCreateTerm = { name, startDate, endDate ->
                    dormViewModel.createTerm(name, startDate, endDate) {
                        // 学期变了：账单页的 term 统计要重算（当前学期可能就是这一份）
                        billsViewModel.refresh()
                    }
                },
                onUpdateTerm = { id, name, startDate, endDate ->
                    dormViewModel.updateTerm(id, name, startDate, endDate) {
                        billsViewModel.refresh()
                    }
                },
                onDeleteTerm = { id ->
                    dormViewModel.deleteTerm(id) { billsViewModel.refresh() }
                },
                onSetInviteTtl = { ttl ->
                    dormViewModel.setInviteTtl(ttl)
                },
                onLoadMoreAudit = dormViewModel::loadMoreAudit,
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
                LaunchedEffect(Unit) {
                    detailViewModel.load(expenseId)
                    // P15：详情页要显示垫付人的收款码 / 谁是宿舍长，顺手把成员拉一次
                    dormViewModel.refreshMembers()
                }
                ExpenseDetailScreen(
                    state = detailState,
                    // 只有宿舍长能改/作废；普通成员只读（服务端同样会拦，返回 3005）
                    canManage = dormState.isLeader,
                    members = dormState.members,
                    currentUserId = user.id,
                    onBack = {
                        detailViewModel.clear()
                        page = detailOrigin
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
                    // ---- P15：凭据与还款
                    onAttach = { bytes, name, mime -> detailViewModel.attachFile(bytes, name, mime) },
                    onRemoveAttachment = detailViewModel::removeAttachment,
                    onRequestSettle = { bytes, name, mime, note ->
                        detailViewModel.requestSettle(bytes, name, mime, note)
                        billsViewModel.refreshQuietly()
                        repaymentViewModel.refresh(quiet = true)
                    },
                    onConfirmSettle = {
                        detailViewModel.confirmSettle()
                        billsViewModel.refreshQuietly()
                        repaymentViewModel.refresh(quiet = true)
                    },
                    onRejectSettle = { reason ->
                        detailViewModel.rejectSettle(reason)
                        billsViewModel.refreshQuietly()
                        repaymentViewModel.refresh(quiet = true)
                    },
                    onRemind = { detailViewModel.remind() },
                )
            }
        }

        MainPage.Repayment -> {
            // 进来就静默拉一次：主页卡片上的数字可能已经旧了
            LaunchedEffect(Unit) { repaymentViewModel.refresh(quiet = true) }
            RepaymentScreen(
                state = repaymentState,
                onBack = { page = MainPage.Tabs },
                onViewOrders = {
                    page = MainPage.Tabs
                    selectedTab = MainTab.Bills.ordinal
                    billsViewModel.refreshQuietly()
                },
                onRefresh = { repaymentViewModel.refresh() },
                onRequestSettle = { expenseId, bytes, name, mime, note ->
                    repaymentViewModel.requestSettle(expenseId, bytes, name, mime, note) {
                        billsViewModel.refreshQuietly()
                        detailViewModel.reloadCurrent()
                    }
                },
                onConfirm = { expenseId ->
                    repaymentViewModel.confirm(expenseId) {
                        billsViewModel.refreshQuietly()
                        detailViewModel.reloadCurrent()
                    }
                },
                onReject = { expenseId, reason ->
                    repaymentViewModel.reject(expenseId, reason) {
                        billsViewModel.refreshQuietly()
                        detailViewModel.reloadCurrent()
                    }
                },
                onClearNotice = repaymentViewModel::clearNotice,
                onOpenExpense = { expenseId ->
                    detailOrigin = MainPage.Repayment
                    selectedExpenseId = expenseId
                    page = MainPage.ExpenseDetail
                    detailViewModel.load(expenseId)
                },
            )
        }

        MainPage.Settings -> SettingsScreen(
            update = updateState,
            currentVersionName = updateViewModel.currentVersionName,
            currentVersionCode = updateViewModel.currentVersionCode,
            onBack = { page = MainPage.Tabs },
            onCheckUpdate = { updateViewModel.check(manual = true) },
        )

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

        // ---------------------------------------------------------- 更新弹窗
        // 盖在所有页面之上：强制更新时没有「稍后」，点外部/返回键也关不掉。
        val forcedUpdate = updateState.forced(updateViewModel.currentVersionCode)
        val latest = updateState.info
        if (latest != null && updateState.dialogVisible(updateViewModel.currentVersionCode)) {
            UpdateDialog(
                info = latest,
                forced = forcedUpdate,
                currentVersionName = updateViewModel.currentVersionName,
                linkError = updateLinkError,
                onDownload = {
                    // 下载交给系统浏览器：APK 直链和 GitHub Release 页都能开
                    updateLinkError = !openInBrowser(context, latest.downloadUrl)
                },
                onLater = if (forcedUpdate) null else updateViewModel::dismiss,
            )
        }
    }
}

/** 编辑页的兜底占位：详情还没拉回来时用，避免把「编辑」当成「新增」。 */
@Composable
private fun PageLoading(title: String, onBack: () -> Unit) {
    Scaffold(containerColor = Color.Transparent, topBar = { SmallTopAppBar(color = Color.Transparent, title = title) }) { paddingValues ->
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

/** `expense.created` 事件里的最小账单载荷（`docs/api.md` §7.2）。 */
private data class ExpenseEventPayload(
    val id: String,
    val amountMinor: Long,
    val currency: String,
    val note: String,
    val payerId: String,
    val payerName: String,
    val actorId: String,
)

/** 从实时事件里取 `data.expense`；取不到（老服务端只发 type）返回 `null`。 */
private fun RealtimeEvent.expensePayload(): ExpenseEventPayload? {
    val obj = data?.jsonObject?.get("expense")?.jsonObject ?: return null
    fun text(key: String): String = obj[key]?.jsonPrimitive?.contentOrNull.orEmpty()
    return ExpenseEventPayload(
        id = text("id"),
        amountMinor = obj["amountMinor"]?.jsonPrimitive?.longOrNull ?: 0L,
        currency = text("currency").ifBlank { "CNY" },
        note = text("note"),
        payerId = text("payerId"),
        payerName = text("payerName"),
        actorId = text("actorId"),
    )
}

/** 从 `member.joined` 事件里取昵称（`data.member.nickname`）。 */
private fun RealtimeEvent.memberNickname(): String? =
    data?.jsonObject?.get("member")?.jsonObject?.get("nickname")?.jsonPrimitive?.contentOrNull

/** 已通知账单 id 只保留最近 [MAX_NOTIFIED_IDS] 个：内存里的去重集合不能无限长。 */
private fun trimNotified(ids: LinkedHashSet<String>) {
    while (ids.size > MAX_NOTIFIED_IDS) {
        val oldest = ids.firstOrNull() ?: return
        ids.remove(oldest)
    }
}

/** 轮询间隔：实时通道不可用时的兜底同步节奏（后台作废最迟这么久就会在客户端显示）。 */
private const val POLL_INTERVAL_MS = 12_000L

/** 轮询只拉最新 20 条：够判断「有没有新账」。 */
private const val POLL_PAGE_SIZE = 20

/** 已通知 id 的保留上限。 */
private const val MAX_NOTIFIED_IDS = 50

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
        // 内容层：底层渐变由 MainScreen 统一绘制，这里只负责玻璃导航栏的背景采样
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop),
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
