package com.kernixdev.conest.ui.bills

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kernixdev.conest.R
import com.kernixdev.conest.core.validation.ExpenseValidation
import com.kernixdev.conest.data.model.ExpenseCategory
import com.kernixdev.conest.ui.common.AvatarBadge
import com.kernixdev.conest.ui.common.SectionLabel
import com.kernixdev.conest.ui.theme.ErrorRed
import com.kernixdev.conest.ui.common.AppCard
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.RadioButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 新增 / 编辑账单页（P5 → P9）：币种 + 大字金额 + 类别 + 说明 + 付款人 + **分摊**。
 *
 * - 金额输入只允许「最多 9 位整数 + 至多 2 位小数」，提交时才转整数「分」；
 * - 类别五选一（水电费/房租/日用品/吃饭/其他），新建时默认「其他」，编辑时保留原值；
 * - 分摊：勾选参与分账的室友（新建时默认全选），按人数均分，下方实时显示「每人多少」；
 * - 付款人**必须**是本宿舍成员（候选来自 `GET /dorms/current/members`），默认选自己；
 * - 编辑模式用 [initial] 预填，提交时由 ViewModel 只把变化过的字段交给 `PATCH`；
 * - 保存按钮固定在底部，避免长列表里找按钮。
 */
@Suppress("DEPRECATION")
@Composable
fun ExpenseEditorScreen(
    state: ExpenseEditorUiState,
    onBack: () -> Unit,
    onSave: (ExpenseDraft) -> Unit,
    initial: ExpenseDraft? = null,
    isEditing: Boolean = false,
) {
    var amountText by rememberSaveable { mutableStateOf(initial?.amountText.orEmpty()) }
    var currency by rememberSaveable {
        mutableStateOf(initial?.currency ?: ExpenseValidation.currencies.first())
    }
    var note by rememberSaveable { mutableStateOf(initial?.note.orEmpty()) }
    var payerId by rememberSaveable { mutableStateOf(initial?.payerId.orEmpty()) }
    var category by rememberSaveable {
        mutableStateOf(initial?.category?.takeIf { it.isNotBlank() } ?: ExpenseCategory.Other.apiValue)
    }
    var selectedSplits by rememberSaveable {
        mutableStateOf(initial?.splitMemberIds ?: emptyList<String>())
    }
    // 新建时等成员拉回来再默认全选；编辑时以账单原有分摊为准，不再覆盖用户的选择。
    var splitsInitialized by rememberSaveable { mutableStateOf(isEditing) }
    LaunchedEffect(state.payers, isEditing) {
        if (!splitsInitialized && state.payers.isNotEmpty()) {
            selectedSplits = state.payers.map { it.id }
            splitsInitialized = true
        }
    }

    // 用户没主动选过付款人时，用 ViewModel 算出的默认值（自己 → 第一位成员）
    val selectedPayerId = payerId.ifBlank { state.defaultPayerId.orEmpty() }

    val amountMinor = ExpenseValidation.parseAmountToMinor(amountText)
    val splitPreview = splitPreviewText(amountMinor, selectedSplits.size, currency)

    Scaffold(containerColor = Color.Transparent,
        topBar = {
            SmallTopAppBar(color = Color.Transparent, 
                title = stringResource(
                    if (isEditing) R.string.expense_edit_title else R.string.expense_new_title,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = MiuixIcons.Back,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
            )
        },
        bottomBar = {
            Box(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Button(
                    onClick = {
                        onSave(
                            ExpenseDraft(
                                amountText = amountText,
                                currency = currency,
                                note = note,
                                payerId = selectedPayerId,
                                category = category,
                                splitMemberIds = selectedSplits,
                            ),
                        )
                    },
                    enabled = !state.submitting,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Text(
                        text = if (state.submitting) {
                            stringResource(R.string.expense_saving)
                        } else {
                            stringResource(R.string.expense_save)
                        },
                    )
                }
            }
        },
        content = { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = paddingValues.calculateTopPadding())
                    .verticalScroll(rememberScrollState())
                    // 底部按钮是固定栏：内容要留出它的高度，否则最后一行分摊成员会被遮住
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = 14.dp,
                        bottom = paddingValues.calculateBottomPadding() + 16.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 金额 + 币种
                AppCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ExpenseValidation.currencies.forEach { code ->
                                CurrencyChip(
                                    code = code,
                                    selected = code == currency,
                                    onClick = { currency = code },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        // 币种符号与金额：用 Row 自己排，不用 TextField 的 leadingIcon —
                        // 图标槽会把符号顶到最左边、与数字基线错位（用户反馈：歪、贴边）
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 2.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = ExpenseValidation.symbolOf(currency),
                                style = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.SemiBold),
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier
                                    .padding(start = 12.dp, bottom = 14.dp),
                            )
                            TextField(
                                value = amountText,
                                onValueChange = { amountText = sanitizeAmountInput(it) },
                                label = stringResource(R.string.expense_amount_label),
                                useLabelAsPlaceholder = true,
                                singleLine = true,
                                textStyle = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.SemiBold),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = ImeAction.Next,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // 类别（水电费这些）
                AppCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SectionLabel(stringResource(R.string.expense_category_label))
                        CategoryChips(
                            selected = category,
                            onSelect = { category = it },
                        )
                    }
                }

                // 说明
                AppCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SectionLabel(stringResource(R.string.expense_note_label))
                        TextField(
                            value = note,
                            onValueChange = { note = it.take(ExpenseValidation.NOTE_MAX) },
                            label = stringResource(R.string.expense_note_label),
                            useLabelAsPlaceholder = true,
                            maxLines = 3,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        )
                        Text(
                            text = stringResource(R.string.expense_note_hint),
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }

                // 付款人
                AppCard {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp)) {
                            SectionLabel(stringResource(R.string.expense_payer_label))
                        }
                        when {
                            state.payersLoading && state.payers.isEmpty() -> PayerPlaceholder(
                                text = stringResource(R.string.expense_payer_loading),
                            )

                            state.payersError != null && state.payers.isEmpty() -> PayerPlaceholder(
                                text = stringResource(R.string.expense_payer_error, state.payersError),
                                error = true,
                            )

                            state.payers.isEmpty() -> PayerPlaceholder(
                                text = stringResource(R.string.expense_payer_empty),
                            )

                            else -> {
                                state.payers.forEachIndexed { index, member ->
                                    if (index > 0) {
                                        HorizontalDivider(modifier = Modifier.padding(horizontal = 18.dp))
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { payerId = member.id }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(
                                            selected = member.id == selectedPayerId,
                                            onClick = { payerId = member.id },
                                        )
                                        AvatarBadge(
                                            nickname = member.nickname,
                                            avatarUrl = member.avatarUrl,
                                            size = 32.dp,
                                        )
                                        Text(
                                            text = member.nickname,
                                            style = MiuixTheme.textStyles.body1,
                                        )
                                    }
                                }
                            }
                        }
                        Box(modifier = Modifier.height(10.dp))
                    }
                }

                // 分摊
                AppCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SectionLabel(stringResource(R.string.expense_split_label))
                            Box(modifier = Modifier.weight(1f))
                            TextButton(
                                text = stringResource(R.string.expense_split_all),
                                onClick = { selectedSplits = state.payers.map { it.id } },
                            )
                            TextButton(
                                text = stringResource(R.string.expense_split_none),
                                onClick = { selectedSplits = emptyList() },
                            )
                        }

                        Text(
                            text = if (selectedSplits.isEmpty()) {
                                stringResource(R.string.expense_split_empty)
                            } else {
                                splitPreview
                            },
                            modifier = Modifier.padding(horizontal = 18.dp),
                            style = MiuixTheme.textStyles.footnote1,
                            color = if (selectedSplits.isEmpty()) {
                                MiuixTheme.colorScheme.onSurfaceVariantSummary
                            } else {
                                MiuixTheme.colorScheme.primary
                            },
                        )

                        when {
                            state.payersLoading && state.payers.isEmpty() -> PayerPlaceholder(
                                text = stringResource(R.string.expense_payer_loading),
                            )

                            state.payers.isEmpty() -> PayerPlaceholder(
                                text = stringResource(R.string.expense_payer_empty),
                            )

                            else -> {
                                state.payers.forEachIndexed { index, member ->
                                    if (index > 0) {
                                        HorizontalDivider(modifier = Modifier.padding(horizontal = 18.dp))
                                    }
                                    SplitMemberRow(
                                        nickname = member.nickname,
                                        avatarUrl = member.avatarUrl,
                                        selected = member.id in selectedSplits,
                                        onToggle = {
                                            selectedSplits = if (member.id in selectedSplits) {
                                                selectedSplits - member.id
                                            } else {
                                                selectedSplits + member.id
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        Text(
                            text = stringResource(R.string.expense_split_hint),
                            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 2.dp),
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }

                state.formError?.let { message ->
                    Text(
                        text = message,
                        style = MiuixTheme.textStyles.body2,
                        color = ErrorRed,
                    )
                }
            }
        },
    )
}

/** 「每人 X」预览：金额没填或没勾人时给引导文案，避免显示 ¥0.00。 */
@Composable
private fun splitPreviewText(amountMinor: Long?, count: Int, currency: String): String {
    if (count <= 0 || amountMinor == null || amountMinor <= 0L) return ""
    val shares = ExpenseValidation.splitShares(amountMinor, count).distinct().sorted()
    val low = shares.firstOrNull() ?: return ""
    val high = shares.lastOrNull() ?: low
    val symbol = ExpenseValidation.symbolOf(currency)
    val lowText = ExpenseValidation.formatAmount(low, currency)
    return if (low == high) {
        stringResource(R.string.expense_split_summary, count, lowText)
    } else {
        // 除不尽：给区间（¥33.33–33.34），比四舍五入更诚实
        val highText = ExpenseValidation.formatAmount(high, currency).removePrefix(symbol)
        stringResource(R.string.expense_split_summary, count, "$lowText–$highText")
    }
}

/** 分摊成员行：点整行切换勾选，右侧用圆点表示选中态（不引额外勾选组件）。 */
@Composable
private fun SplitMemberRow(
    nickname: String,
    avatarUrl: String?,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarBadge(nickname = nickname, avatarUrl = avatarUrl, size = 32.dp)
        Text(
            text = nickname,
            modifier = Modifier.weight(1f),
            style = MiuixTheme.textStyles.body1,
        )
        Box(
            modifier = Modifier
                .size(20.dp)
                .background(
                    color = if (selected) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.surfaceContainer
                    },
                    shape = CircleShape,
                )
                .border(
                    width = 1.dp,
                    color = if (selected) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.outline
                    },
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Text(
                    text = "✓",
                    style = TextStyle(fontSize = 11.sp),
                    color = MiuixTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

/** 类别选择：两行胶囊（3 + 2），选中态用类别强调色，一眼区分水电费 / 吃饭等。 */
@Composable
private fun CategoryChips(selected: String, onSelect: (String) -> Unit) {
    val categories = ExpenseCategory.entries
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        categories.chunked(3).forEach { rowCategories ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowCategories.forEach { category ->
                    CategoryChip(
                        category = category,
                        selected = category.apiValue == selected,
                        onClick = { onSelect(category.apiValue) },
                        modifier = Modifier.weight(1f),
                    )
                }
                // 不满一行时补占位，保证同一列宽度不跳
                repeat(3 - rowCategories.size) {
                    Box(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun CategoryChip(
    category: ExpenseCategory,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = category.accentColor()
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accent.copy(alpha = 0.16f) else MiuixTheme.colorScheme.surfaceContainer,
        contentColor = if (selected) accent else MiuixTheme.colorScheme.onSurface,
        border = if (selected) BorderStroke(1.dp, accent) else BorderStroke(1.dp, MiuixTheme.colorScheme.outline),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(category.labelRes),
                style = MiuixTheme.textStyles.body2,
            )
        }
    }
}

@Composable
private fun PayerPlaceholder(text: String, error: Boolean = false) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
        style = MiuixTheme.textStyles.body2,
        color = if (error) ErrorRed else MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}

/** 币种选项：选中态用主题主色，未选中用描边，避免引入下拉组件的额外层级。 */
@Composable
private fun CurrencyChip(
    code: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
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
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "$code ${ExpenseValidation.symbolOf(code)}",
                style = MiuixTheme.textStyles.body2,
            )
        }
    }
}

/**
 * 金额输入过滤：只留数字和一个小数点；整数最多 9 位、小数最多 2 位。
 *
 * 不做「四舍五入」，多余的小数位直接截断——记账输入里手滑多按一位比自动改数更好解释。
 */
private fun sanitizeAmountInput(raw: String): String {
    val digitsAndDot = raw.filter { it.isDigit() || it == '.' }
    val firstDot = digitsAndDot.indexOf('.')
    val whole = if (firstDot < 0) digitsAndDot else digitsAndDot.substring(0, firstDot)
    val fraction = if (firstDot < 0) {
        ""
    } else {
        digitsAndDot.substring(firstDot + 1).filter { it.isDigit() }
    }
    return if (firstDot < 0) whole.take(AMOUNT_WHOLE_MAX) else whole.take(AMOUNT_WHOLE_MAX) + "." + fraction.take(2)
}

private const val AMOUNT_WHOLE_MAX = 9
