package com.kernixdev.conest.ui.bills

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import com.kernixdev.conest.ui.common.AvatarBadge
import com.kernixdev.conest.ui.common.SectionLabel
import com.kernixdev.conest.ui.theme.ErrorRed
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
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 新增 / 编辑账单页（P5 + P6，P8 视觉重整）：币种 + 大字金额 + 说明 + 付款人。
 *
 * - 金额输入只允许「最多 9 位整数 + 至多 2 位小数」，提交时才转整数「分」；
 * - 币种三选一，金额前的符号跟着变；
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

    // 用户没主动选过付款人时，用 ViewModel 算出的默认值（自己 → 第一位成员）
    val selectedPayerId = payerId.ifBlank { state.defaultPayerId.orEmpty() }

    Scaffold(
        topBar = {
            SmallTopAppBar(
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
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 金额 + 币种
                Card {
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
                            leadingIcon = {
                                Text(
                                    text = ExpenseValidation.symbolOf(currency),
                                    style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
                                )
                            },
                        )
                    }
                }

                // 说明
                Card {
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
                Card {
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
