package com.kernixdev.conest.core.validation

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 学期区间校验与模板：UI 与 Mock 共用，统计 `period=term` 依赖它。 */
class TermValidationTest {

    @Test
    fun `parses yyyy-mm-dd only`() {
        assertEquals(LocalDate.of(2026, 9, 1), TermValidation.parseDate("2026-09-01"))
        assertNull(TermValidation.parseDate("2026/09/01"))
        assertNull(TermValidation.parseDate("09-01"))
        assertNull(TermValidation.parseDate(""))
    }

    @Test
    fun `date error messages`() {
        assertEquals("请选择日期", TermValidation.dateError("  "))
        assertEquals("日期格式应为 YYYY-MM-DD", TermValidation.dateError("2026-13-01"))
        assertNull(TermValidation.dateError("2026-09-01"))
    }

    @Test
    fun `range must be ordered and at most 400 days`() {
        assertNull(TermValidation.rangeError("2026-09-01", "2027-01-31"))
        assertEquals("开始日期必须早于结束日期", TermValidation.rangeError("2027-01-31", "2026-09-01"))
        assertEquals("开始日期必须早于结束日期", TermValidation.rangeError("2026-09-01", "2026-09-01"))
        // 2026-09-01 ~ 2027-10-06 = 400 天，通过；再多一天就超
        assertNull(TermValidation.rangeError("2026-09-01", "2027-10-06"))
        assertEquals("一学期最多 400 天", TermValidation.rangeError("2026-09-01", "2027-10-07"))
    }

    @Test
    fun `first semester template follows the academic year`() {
        // 11 月：本学年第一学期 = 2026-09-01 ~ 2027-01-31
        assertEquals(
            "2026-09-01" to "2027-01-31",
            TermValidation.template(firstSemester = true, today = LocalDate.of(2026, 11, 28)),
        )
        // 3 月：仍在上一学年，第一学期是 2025-09-01 ~ 2026-01-31
        assertEquals(
            "2025-09-01" to "2026-01-31",
            TermValidation.template(firstSemester = true, today = LocalDate.of(2026, 3, 1)),
        )
    }

    @Test
    fun `second semester template points at the spring term`() {
        // 3 月：本学年第二学期
        assertEquals(
            "2026-02-20" to "2026-07-10",
            TermValidation.template(firstSemester = false, today = LocalDate.of(2026, 3, 1)),
        )
        // 11 月：下一年的第二学期
        assertEquals(
            "2027-02-20" to "2027-07-10",
            TermValidation.template(firstSemester = false, today = LocalDate.of(2026, 11, 28)),
        )
    }

    @Test
    fun `every template passes range validation`() {
        val days = listOf(
            LocalDate.of(2026, 1, 5),
            LocalDate.of(2026, 4, 20),
            LocalDate.of(2026, 8, 1),
            LocalDate.of(2026, 11, 28),
        )
        days.forEach { today ->
            listOf(true, false).forEach { first ->
                val (start, end) = TermValidation.template(first, today)
                assertNull("template($first, $today) 应通过校验", TermValidation.rangeError(start, end))
            }
        }
    }
}
