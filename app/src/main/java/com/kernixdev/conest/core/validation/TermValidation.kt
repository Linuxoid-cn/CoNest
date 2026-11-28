package com.kernixdev.conest.core.validation

import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/**
 * 学期区间校验（`docs/api.md` §5）：`startDate < endDate`、跨度 ≤ 400 天、
 * 日期为 `YYYY-MM-DD`（本地日历日）。UI 与 Mock 共用。
 */
object TermValidation {

    const val MAX_SPAN_DAYS: Long = 400L

    /** `YYYY-MM-DD`；解析失败返回 `null`（调用方决定提示）。 */
    fun parseDate(text: String): LocalDate? = try {
        LocalDate.parse(text.trim())
    } catch (_: DateTimeParseException) {
        null
    }

    /** 单个日期的校验：`null` = 通过。 */
    fun dateError(text: String): String? = when {
        text.isBlank() -> "请选择日期"
        parseDate(text) == null -> "日期格式应为 YYYY-MM-DD"
        else -> null
    }

    /** 区间校验：`null` = 通过。 */
    fun rangeError(startText: String, endText: String): String? {
        dateError(startText)?.let { return it }
        dateError(endText)?.let { return it }
        val start = parseDate(startText) ?: return "日期格式应为 YYYY-MM-DD"
        val end = parseDate(endText) ?: return "日期格式应为 YYYY-MM-DD"
        if (!start.isBefore(end)) return "开始日期必须早于结束日期"
        val span = ChronoUnit.DAYS.between(start, end)
        if (span > MAX_SPAN_DAYS) return "一学期最多 $MAX_SPAN_DAYS 天"
        return null
    }

    /**
     * 学期模板（用户可改）：第一学期 09-01 ~ 次年 01-31；第二学期 02-20 ~ 07-10。
     *
     * 按「今天」推断学年：1–7 月属于上一学年开始的第一学期，
     * 8 月以后属于本学年第一学期；第二学期同理归到最近的春季。
     */
    fun template(firstSemester: Boolean, today: LocalDate = LocalDate.now()): Pair<String, String> {
        return if (firstSemester) {
            val startYear = if (today.monthValue >= 8) today.year else today.year - 1
            defaultStart(startYear) to defaultEnd(startYear)
        } else {
            val year = if (today.monthValue >= 8) today.year + 1 else today.year
            secondStart(year) to secondEnd(year)
        }
    }

    private fun defaultStart(year: Int): String = LocalDate.of(year, 9, 1).toString()

    private fun defaultEnd(year: Int): String = LocalDate.of(year + 1, 1, 31).toString()

    private fun secondStart(year: Int): String = LocalDate.of(year, 2, 20).toString()

    private fun secondEnd(year: Int): String = LocalDate.of(year, 7, 10).toString()
}
