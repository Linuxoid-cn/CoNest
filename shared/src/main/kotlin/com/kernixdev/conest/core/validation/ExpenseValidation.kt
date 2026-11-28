package com.kernixdev.conest.core.validation

import kotlin.math.abs

/**
 * 账单字段规则（UI 与 Mock 共用，避免「前端放过、后端拒绝」的漂移）。
 *
 * 本文件在 `:shared` 模块：纯 Kotlin（不依赖 Android），客户端与服务端共用同一套规则。
 *
 * 契约见 `docs/api.md` §6：金额一律整数「分」、`amountMinor > 0`、
 * `currency ∈ {CNY, USD, HKD}`、`note ≤ 200` 字符（可为空）。
 * 类别见 [categories]；分摊规则见 [splitShares]。
 */
object ExpenseValidation {

    /** 支持的币种（顺序即界面展示顺序）。 */
    val currencies: List<String> = listOf("CNY", "USD", "HKD")

    /**
     * 支持的类别 apiValue（空串 = 未分类，也允许）。
     *
     * 界面上显示的中文名在客户端 `data/model/ExpenseCategory` 里，两者由单测保证一致 ——
     * 这里只放契约值，避免 `:shared` 依赖 Android 资源。
     */
    val categories: List<String> = listOf(
        "water_electricity",
        "rent",
        "daily",
        "meal",
        "other",
    )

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

    /** 类别合法性：`null` = 通过；空串表示「未分类」，也允许。 */
    fun categoryError(category: String): String? =
        if (category.isEmpty() || category in categories) null else "不支持的账单类别"

    /**
     * 均分金额：返回 [count] 份整数「分」，总和恰好等于 [amountMinor]。
     *
     * 除不尽的余数从第一个人起每人多 1 分（公平且可复现），
     * 例：100 分 3 人 → `[34, 33, 33]`。
     */
    fun splitShares(amountMinor: Long, count: Int): List<Long> {
        if (count <= 0 || amountMinor <= 0L) return emptyList()
        val base = amountMinor / count
        val remainder = (amountMinor % count).toInt()
        return List(count) { index -> base + if (index < remainder) 1L else 0L }
    }

    /** 版本历史里 `change.fields` 的中文名（界面显示用）。 */
    fun fieldLabel(field: String): String = when (field) {
        "amountMinor" -> "金额"
        "currency" -> "币种"
        "note" -> "说明"
        "occurredAt" -> "时间"
        "payerId" -> "付款人"
        "category" -> "类别"
        "splitMemberIds" -> "分摊"
        else -> field
    }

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
