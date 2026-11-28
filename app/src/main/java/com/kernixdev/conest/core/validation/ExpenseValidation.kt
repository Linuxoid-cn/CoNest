package com.kernixdev.conest.core.validation

import kotlin.math.abs

/**
 * 账单字段规则（UI 与 Mock 共用，避免「前端放过、后端拒绝」的漂移）。
 *
 * 契约见 `docs/api.md` §6：金额一律整数「分」、`amountMinor > 0`、
 * `currency ∈ {CNY, USD, HKD}`、`note ≤ 200` 字符（可为空）。
 */
object ExpenseValidation {

    /** 支持的币种（顺序即界面展示顺序）。 */
    val currencies: List<String> = listOf("CNY", "USD", "HKD")

    const val NOTE_MAX: Int = 200

    /** 金额上限：999,999,999.99（与输入框「整数部分最多 9 位」一致）。 */
    const val AMOUNT_MAX_MINOR: Long = 99_999_999_999L

    /** 允许的输入形态：最多 9 位整数 + 可选小数点后 1–2 位。 */
    private val amountPattern = Regex("^\\d{0,9}(\\.\\d{0,2})?$")

    /**
     * 把界面输入（元，两位小数）转成整数「分」。
     *
     * 非法输入返回 `null`（不抛异常，调用方决定提示什么）。
     */
    fun parseAmountToMinor(input: String): Long? {
        val text = input.trim().replace("，", "").replace(",", "")
        if (text.isEmpty() || !amountPattern.matches(text)) return null
        val whole = text.substringBefore('.').ifEmpty { "0" }.toLongOrNull() ?: return null
        val fraction = text.substringAfter('.', "")
            .padEnd(2, '0')
            .take(2)
            .toLongOrNull() ?: 0L
        return whole * 100 + fraction
    }

    /** 金额合法性：`null` = 通过。 */
    fun amountError(amountMinor: Long): String? = when {
        amountMinor <= 0L -> "金额必须大于 0"
        amountMinor > AMOUNT_MAX_MINOR -> "金额太大了，请分多笔记"
        else -> null
    }

    /** 说明合法性：`null` = 通过。 */
    fun noteError(note: String): String? =
        if (note.length > NOTE_MAX) "说明最多 $NOTE_MAX 个字" else null

    /** 币种合法性：`null` = 通过。 */
    fun currencyError(currency: String): String? =
        if (currency in currencies) null else "不支持的币种"

    /** 币种符号（展示用）。 */
    fun symbolOf(currency: String): String = when (currency) {
        "CNY" -> "¥"
        "USD" -> "$"
        "HKD" -> "HK$"
        else -> ""
    }

    /** 整数「分」→ 编辑框的输入串（无符号、无千分位，固定两位小数）：`3250` → `32.50`。 */
    fun formatAmountInput(amountMinor: Long): String {
        val whole = amountMinor / 100
        val cents = amountMinor % 100
        return "$whole.${cents.toString().padStart(2, '0')}"
    }

    /** 整数「分」→ 带符号与千分位的展示串，例：`¥1,286.00`。 */
    fun formatAmount(amountMinor: Long, currency: String): String {
        val sign = if (amountMinor < 0) "-" else ""
        val absolute = abs(amountMinor)
        val whole = absolute / 100
        val cents = absolute % 100
        val grouped = whole.toString()
            .reversed()
            .chunked(3)
            .joinToString(",")
            .reversed()
        return "$sign${symbolOf(currency)}$grouped.${cents.toString().padStart(2, '0')}"
    }
}
