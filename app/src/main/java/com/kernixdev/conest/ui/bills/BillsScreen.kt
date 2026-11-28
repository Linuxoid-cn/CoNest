package com.kernixdev.conest.ui.bills

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kernixdev.conest.R
import com.kernixdev.conest.core.net.dto.DebtItemDto
import com.kernixdev.conest.core.net.dto.ExpenseDto
import com.kernixdev.conest.core.net.dto.TermDto
import com.kernixdev.conest.core.validation.ExpenseValidation
import com.kernixdev.conest.data.model.ExpenseCategory
import com.kernixdev.conest.data.model.SummaryPeriod
import com.kernixdev.conest.ui.common.AvatarBadge
import com.kernixdev.conest.ui.common.Pill
import com.kernixdev.conest.ui.common.SectionLabel
import com.kernixdev.conest.ui.common.StatusEmptyCard
import com.kernixdev.conest.ui.common.StatusErrorCard
import com.kernixdev.conest.ui.common.StatusHintCard
import com.kernixdev.conest.ui.dorm.DormUiState
import com.kernixdev.conest.ui.theme.AppShapes
import com.kernixdev.conest.ui.theme.ErrorRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.kernixdev.conest.ui.common.AppCard
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.icon.extended.Download
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 账单页（P5 + P6 + P7）：统计卡 + 倒序列表 + 触底自动翻页 + 新增入口。
 *
 * 三种前置态都分开处理，避免用「错误」表达「还没准备好」：
 * - 宿舍还没读出来 → 加载态；宿舍不存在 → 引导去创建/加入（记账的前提是宿舍）；
 * - 有宿舍但一条账都没有 → 空态引导记第一笔；
 * - 请求失败 → 错误态 + 重试。
 *
 * 统计跟着列表刷新：`term` 没配置时服务端回落到「本月」并给 `fallback`，
 * 这里提示用户去宿舍页设置学期。
 */
@Composable
fun BillsScreen(
    state: BillsUiState,
    dormState: DormUiState,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onAddExpense: () -> Unit,
    onOpenDorm: () -> Unit,
    onSelectPeriod: (SummaryPeriod) -> Unit,
    onOpenExpense: (String) -> Unit,
    onSetupTerm: () -> Unit,
    onSelectTerm: (String?) -> Unit = {},
    onSelectSettleFilter: (String?) -> Unit = {},
    onExportLoad: ((ExportPayload) -> Unit) -> Unit = {},
) {
    val scrollState = rememberScrollState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    /** 导出成功后的提示（例如「已导出前 500 条」），几秒后自动消失。 */
    var exportNotice by remember { mutableStateOf<String?>(null) }
    /** 导出失败的中文原因（读文件 / 分享失败等本地错误，接口错误走 `state.exportError`）。 */
    var exportLocalError by remember { mutableStateOf<String?>(null) }

    val exportFailedText = stringResource(R.string.bills_export_failed)
    val exportTruncatedText = stringResource(R.string.bills_export_truncated)
    val exportChooserText = stringResource(R.string.bills_export_chooser)
    val statusActiveText = stringResource(R.string.bills_export_status_active)
    val statusRevokedText = stringResource(R.string.bills_export_status_revoked)
    val settleSettledText = stringResource(R.string.bills_settle_settled)
    val settlePendingText = stringResource(R.string.bills_settle_pending)
    val settleUnsettledText = stringResource(R.string.bills_settle_unsettled)
    val dormName = dormState.dorm?.name.orEmpty()

    LaunchedEffect(exportNotice) {
        if (exportNotice != null) {
            delay(4_000)
            exportNotice = null
        }
    }

    // 触底自动翻页：滚动到距底部 AUTO_LOAD_THRESHOLD_PX 以内就加载下一页。
    // 用 snapshotFlow 而不是把 scrollState.value 当 LaunchedEffect 的 key：
    // 在组合期读 value 会让整个页面按像素重组，列表越长越卡（P7 实测踩过）。
    val latestHasMore by rememberUpdatedState(state.hasMore)
    val latestLoadingMore by rememberUpdatedState(state.loadingMore)
    val latestLoadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(scrollState) {
        snapshotFlow { scrollState.value to scrollState.maxValue }
            .collect { (value, max) ->
                val nearBottom = max > 0 && value >= max - AUTO_LOAD_THRESHOLD_PX
                if (nearBottom && latestHasMore && !latestLoadingMore) latestLoadMore()
            }
    }

    /** 导出：拉全量 → 生成 .xlsx → 写 cacheDir/exports → ACTION_SEND 分享。 */
    val startExport: () -> Unit = {
        if (!state.exporting) {
            exportNotice = null
            exportLocalError = null
            onExportLoad { payload ->
                scope.launch {
                    val built = withContext(Dispatchers.IO) {
                        runCatching {
                            val rows = payload.items.map { expense ->
                                val category = ExpenseCategory.fromApiValue(expense.category)
                                    ?.let { context.getString(it.labelRes) }
                                    .orEmpty()
                                BillExporter.rowOf(
                                    expense = expense,
                                    occurredAt = formatOccurredAt(expense.occurredAt),
                                    category = category,
                                    status = if (expense.isRevoked) statusRevokedText else statusActiveText,
                                    // P16：导出里也能看出「已还 / 未还 / 待确认」
                                    settleStatus = when {
                                        expense.isRevoked -> "—"
                                        expense.isSettled -> settleSettledText
                                        expense.isSettlePending -> settlePendingText
                                        else -> settleUnsettledText
                                    },
                                )
                            }
                            val bytes = BillExporter.buildWorkbook(rows)
                            BillExporter.saveToCache(
                                context = context,
                                fileName = BillExporter.fileNameOf(dormName),
                                bytes = bytes,
                            )
                        }
                    }
                    built.onSuccess { file ->
                        // 分享失败（没有可接收的应用等）不算致命：文件已经落在 cacheDir/exports 里
                        val shared = runCatching { BillExporter.share(context, file, exportChooserText) }
                        exportLocalError = shared.exceptionOrNull()?.let { exportFailedText }
                        if (payload.truncated) exportNotice = exportTruncatedText
                    }.onFailure { error ->
                        exportLocalError = exportFailedText + "：" + (error.message ?: "")
                    }
                }
            }
        }
    }

    Scaffold(containerColor = Color.Transparent,
        topBar = {
            SmallTopAppBar(color = Color.Transparent, 
                title = stringResource(R.string.bills_title),
                actions = {
                    if (dormState.hasDorm) {
                        // 导出放在「记一笔」左边：先导出查看，再记账
                        if (state.exporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                size = 20.dp,
                                strokeWidth = 2.dp,
                            )
                        } else {
                            IconButton(onClick = startExport) {
                                Icon(
                                    imageVector = MiuixIcons.Download,
                                    contentDescription = stringResource(R.string.bills_export_action),
                                )
                            }
                        }
                        IconButton(onClick = onAddExpense) {
                            Icon(
                                imageVector = MiuixIcons.Add,
                                contentDescription = stringResource(R.string.bills_add),
                            )
                        }
                    }
                },
            )
        },
        content = { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = paddingValues.calculateTopPadding())
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    dormState.loading && !dormState.hasDorm -> {
                        StatusHintCard(text = stringResource(R.string.dorm_loading))
                    }

                    !dormState.hasDorm -> {
                        StatusEmptyCard(
                            title = stringResource(R.string.bills_no_dorm_title),
                            body = stringResource(R.string.bills_no_dorm_body),
                            actionText = stringResource(R.string.bills_open_dorm),
                            onAction = onOpenDorm,
                        )
                    }

                    else -> {
                        SummaryCard(
                            summary = state.summary,
                            terms = dormState.terms,
                            onSelectPeriod = onSelectPeriod,
                            onSelectTerm = onSelectTerm,
                            onSetupTerm = onSetupTerm,
                        )

                        // P15：还款状态筛选（服务端过滤：全部 / 未还 / 待确认 / 已还）
                        SettleFilterRow(
                            selected = state.settleFilter,
                            onSelect = onSelectSettleFilter,
                        )

                        // P16：谁欠谁多少（未还账单按人头拆开）
                        if (state.debts.isNotEmpty()) {
                            DebtCard(items = state.debts)
                        }

                        // P16：离线时用的是本机缓存
                        if (state.fromCache) {
                            StatusHintCard(text = stringResource(R.string.bills_offline_cache))
                        }

                        // 导出结果提示：成功但被截断 / 本地写文件或分享失败
                        exportNotice?.let { notice ->
                            StatusHintCard(text = notice)
                        }
                        (exportLocalError ?: state.exportError?.let { exportFailedText + "：" + it })
                            ?.let { message ->
                                Text(
                                    text = message,
                                    color = ErrorRed,
                                )
                            }

                        when {
                            state.loading && state.items.isEmpty() -> {
                                StatusHintCard(text = stringResource(R.string.bills_loading))
                            }

                            state.error != null && state.items.isEmpty() -> {
                                StatusErrorCard(
                                    message = stringResource(R.string.bills_load_failed, state.error),
                                    onRetry = onRefresh,
                                )
                            }

                            state.items.isEmpty() -> {
                                StatusEmptyCard(
                                    title = stringResource(R.string.bills_empty_title),
                                    body = stringResource(R.string.bills_empty_body),
                                    actionText = stringResource(R.string.bills_add),
                                    onAction = onAddExpense,
                                )
                            }

                            else -> {
                                SectionLabel(
                                    text = stringResource(R.string.bills_list_section),
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                                ExpenseListCard(items = state.items, onOpenExpense = onOpenExpense)

                                state.error?.let { message ->
                                    Text(
                                        text = stringResource(R.string.bills_load_failed, message),
                                        color = ErrorRed,
                                    )
                                }

                                if (state.hasMore) {
                                    Text(
                                        text = if (state.loadingMore) {
                                            stringResource(R.string.bills_loading_more)
                                        } else {
                                            stringResource(R.string.bills_more_hint)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp),
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                            }
                        }
                    }
                }

                // 给悬浮的玻璃导航栏留出空间
                Spacer(modifier = Modifier.height(96.dp))
            }
        },
    )
}

/** 统计卡：周期切换 + 分币种合计（不做跨币种换算）；「学期」周期多一排学期胶囊。 */
@Composable
private fun SummaryCard(
    summary: SummaryUiState,
    terms: List<TermDto>,
    onSelectPeriod: (SummaryPeriod) -> Unit,
    onSelectTerm: (String?) -> Unit,
    onSetupTerm: () -> Unit,
) {
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.summary_title))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SummaryPeriod.entries.forEach { period ->
                    PeriodChip(
                        period = period,
                        selected = period == summary.period,
                        onClick = { onSelectPeriod(period) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 学期胶囊：来自 GET /dorms/current/terms，默认选 endDate 最晚的那份
            if (summary.period == SummaryPeriod.Term && terms.isNotEmpty()) {
                val selectedId = summary.selectedTermId
                    ?: terms.filter { it.configured }.maxByOrNull { it.endDate }?.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    terms.forEach { term ->
                        TermPill(
                            text = term.name.ifBlank { term.startDate },
                            selected = term.id == selectedId,
                            onClick = { onSelectTerm(term.id) },
                        )
                    }
                }
            }

            val data = summary.summary
            when {
                summary.loading && data == null -> Text(stringResource(R.string.summary_loading))

                summary.error != null && data == null -> Text(
                    text = stringResource(R.string.summary_error, summary.error),
                    color = ErrorRed,
                )

                data == null -> Unit

                else -> {
                    Text(
                        text = stringResource(R.string.summary_range, data.start, data.end),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    if (data.totals.isEmpty()) {
                        Text(
                            text = stringResource(R.string.summary_empty),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    } else {
                        data.totals.forEach { total ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Pill(text = total.currency)
                                Spacer(modifier = Modifier.weight(1f))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = ExpenseValidation.formatAmount(
                                            total.totalMinor,
                                            total.currency,
                                        ),
                                        style = TextStyle(
                                            fontSize = 22.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                    )
                                    Text(
                                        text = stringResource(R.string.summary_count, total.count),
                                        style = MiuixTheme.textStyles.footnote2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                            }
                        }
                    }
                    if (data.fallback) {
                        Text(
                            text = stringResource(R.string.summary_term_fallback),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        TextButton(
                            text = stringResource(R.string.summary_setup_term),
                            onClick = onSetupTerm,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    // P15：这个区间还欠多少（只统计未还的账）；全部还清时给一句绿色肯定
                    if (data.totals.isNotEmpty()) {
                        val unsettled = data.unsettledTotals
                        if (unsettled.isEmpty()) {
                            Text(
                                text = stringResource(R.string.summary_all_settled),
                                style = MiuixTheme.textStyles.footnote1,
                                color = SettledGreen,
                            )
                        } else {
                            Text(
                                text = stringResource(
                                    R.string.summary_unsettled,
                                    unsettled.joinToString(" + ") {
                                        ExpenseValidation.formatAmount(it.totalMinor, it.currency)
                                    },
                                ),
                                style = MiuixTheme.textStyles.footnote1,
                                color = PendingAmber,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * P15：还款状态筛选行 —— 全部 / 未还 / 待确认 / 已还。
 *
 * 过滤在服务端做（`GET /expenses?settle=`），所以列表、翻页、统计永远一致。
 */
@Composable
private fun SettleFilterRow(selected: String?, onSelect: (String?) -> Unit) {
    val options = listOf(
        null to stringResource(R.string.bills_settle_all),
        "unsettled" to stringResource(R.string.bills_settle_unsettled),
        "pending" to stringResource(R.string.bills_settle_pending),
        "settled" to stringResource(R.string.bills_settle_settled),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            val active = value == selected
            Surface(
                onClick = { onSelect(value) },
                shape = AppShapes.pill,
                color = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceContainer,
                contentColor = if (active) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
                border = if (active) null else BorderStroke(1.dp, MiuixTheme.colorScheme.outline),
            ) {
                Text(
                    text = label,
                    style = MiuixTheme.textStyles.footnote1,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@Composable
private fun PeriodChip(
    period: SummaryPeriod,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = AppShapes.control,
        color = if (selected) {
            MiuixTheme.colorScheme.primary
        } else {
            MiuixTheme.colorScheme.surfaceContainer
        },
        contentColor = if (selected) {
            MiuixTheme.colorScheme.onPrimary
        } else {
            MiuixTheme.colorScheme.onSurface
        },
        border = if (selected) null else BorderStroke(1.dp, MiuixTheme.colorScheme.outline),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(period.labelRes()))
        }
    }
}

@Composable
private fun TermPill(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = AppShapes.pill,
        color = if (selected) {
            MiuixTheme.colorScheme.primaryContainer
        } else {
            MiuixTheme.colorScheme.surfaceContainer
        },
        contentColor = if (selected) {
            MiuixTheme.colorScheme.onPrimaryContainer
        } else {
            MiuixTheme.colorScheme.onSurface
        },
        border = if (selected) null else BorderStroke(1.dp, MiuixTheme.colorScheme.outline),
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

private fun SummaryPeriod.labelRes(): Int = when (this) {
    SummaryPeriod.Day -> R.string.summary_period_day
    SummaryPeriod.Week -> R.string.summary_period_week
    SummaryPeriod.Month -> R.string.summary_period_month
    SummaryPeriod.Year -> R.string.summary_period_year
    SummaryPeriod.Term -> R.string.summary_period_term
}

/** 账单列表：一张卡里逐行排，行间用分隔线，避免每笔账一个卡片的视觉噪音。 */
@Composable
private fun ExpenseListCard(items: List<ExpenseDto>, onOpenExpense: (String) -> Unit) {
    AppCard {
        Column(modifier = Modifier.fillMaxWidth()) {
            items.forEachIndexed { index, expense ->
                if (index > 0) {
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                }
                ExpenseRow(expense = expense, onClick = { onOpenExpense(expense.id) })
            }
        }
    }
}

@Composable
private fun ExpenseRow(expense: ExpenseDto, onClick: () -> Unit) {
    val emptyNote = stringResource(R.string.bills_note_empty)
    val revoked = expense.isRevoked
    // 已作废：金额与说明一起变淡并加删除线，右侧给「作废」徽标；
    // 改过至少一版：右侧给「改」徽标（用户要的「右边显示改或者作废」）。
    val edited = !revoked && expense.historyCount > 1

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 列表不额外请求头像：先用付款人首字母，详情页再展开
        AvatarBadge(nickname = expense.payerName, avatarUrl = null, size = 40.dp)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CategoryPill(apiValue = expense.category)
                Text(
                    text = expense.note.ifBlank { emptyNote },
                    style = MiuixTheme.textStyles.body1,
                    color = if (revoked) {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    } else {
                        MiuixTheme.colorScheme.onBackground
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val meta = buildList {
                if (expense.splits.isNotEmpty()) {
                    add(stringResource(R.string.bills_row_split, expense.splits.size))
                }
                add(expense.payerName)
                add(formatOccurredAt(expense.occurredAt))
            }.joinToString(" · ")
            Text(
                text = meta,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = ExpenseValidation.formatAmount(expense.amountMinor, expense.currency),
                style = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
                color = if (revoked) MiuixTheme.colorScheme.onSurfaceVariantSummary else Color.Unspecified,
                textDecoration = if (revoked) TextDecoration.LineThrough else TextDecoration.None,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (edited) {
                    // 「改」用紫色容器（与「作废」同一档次：有底色、有颜色，不再灰扑扑）
                    StateBadge(
                        text = stringResource(R.string.bills_badge_edited),
                        containerColor = EditPurple.copy(alpha = 0.16f),
                        contentColor = EditPurple,
                    )
                }
                if (revoked) {
                    StateBadge(
                        text = stringResource(R.string.bills_badge_revoked),
                        containerColor = MiuixTheme.colorScheme.errorContainer,
                        contentColor = MiuixTheme.colorScheme.onErrorContainer,
                    )
                }
                // P15：还款状态（作废的账不显示，反正不用还了）
                if (!revoked && expense.isSettled) {
                    StateBadge(
                        text = stringResource(R.string.bills_badge_settled),
                        containerColor = SettledGreen.copy(alpha = 0.16f),
                        contentColor = SettledGreen,
                    )
                } else if (!revoked && expense.isSettlePending) {
                    StateBadge(
                        text = stringResource(R.string.bills_badge_pending),
                        containerColor = PendingAmber.copy(alpha = 0.18f),
                        contentColor = PendingAmber,
                    )
                }
            }
        }

        Icon(
            imageVector = MiuixIcons.ChevronForward,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

/**
 * P16：谁欠谁多少。
 *
 * 只列前 5 条（最多的那几笔），其余在详情页里看；每条是「A → B ¥x · n 笔」。
 */
@Composable
private fun DebtCard(items: List<DebtItemDto>) {
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.debts_title),
                style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
            )
            items.take(5).forEach { debt ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${debt.fromName} → ${debt.toName}",
                        style = MiuixTheme.textStyles.body2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = ExpenseValidation.formatAmount(debt.amountMinor, debt.currency),
                        style = MiuixTheme.textStyles.body2,
                        color = PendingAmber,
                    )
                    Text(
                        text = stringResource(R.string.debts_count, debt.count),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}

/** 距底部多远开始自动加载下一页（像素；约 1 个卡片高度）。 */
private const val AUTO_LOAD_THRESHOLD_PX = 600
