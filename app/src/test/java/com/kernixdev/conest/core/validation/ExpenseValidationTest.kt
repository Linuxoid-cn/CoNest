package com.kernixdev.conest.core.validation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 金额「元 ↔ 分」与展示格式：界面输入、Mock 校验共用同一套规则。 */
class ExpenseValidationTest {

    @Test
    fun `parses yuan text into minor units`() {
        assertEquals(1250L, ExpenseValidation.parseAmountToMinor("12.50"))
        assertEquals(1250L, ExpenseValidation.parseAmountToMinor("12.5"))
        assertEquals(1200L, ExpenseValidation.parseAmountToMinor("12"))
        assertEquals(1L, ExpenseValidation.parseAmountToMinor("0.01"))
        assertEquals(100L, ExpenseValidation.parseAmountToMinor("1."))
        // 容忍手输的千分位与全角逗号
        assertEquals(123456L, ExpenseValidation.parseAmountToMinor("1,234.56"))
        assertEquals(123456L, ExpenseValidation.parseAmountToMinor("1，234.56"))
    }

    @Test
    fun `rejects malformed amount text`() {
        assertNull(ExpenseValidation.parseAmountToMinor(""))
        assertNull(ExpenseValidation.parseAmountToMinor("abc"))
        assertNull(ExpenseValidation.parseAmountToMinor("1.234"))
        assertNull(ExpenseValidation.parseAmountToMinor("-1"))
        assertNull(ExpenseValidation.parseAmountToMinor("1234567890"))
    }

    @Test
    fun `amount must be positive and within cap`() {
        assertEquals("金额必须大于 0", ExpenseValidation.amountError(0))
        assertEquals("金额必须大于 0", ExpenseValidation.amountError(-1))
        assertNull(ExpenseValidation.amountError(1))
        assertNull(ExpenseValidation.amountError(ExpenseValidation.AMOUNT_MAX_MINOR))
        assertEquals("金额太大了，请分多笔记", ExpenseValidation.amountError(ExpenseValidation.AMOUNT_MAX_MINOR + 1))
    }

    @Test
    fun `formats minor units with symbol and grouping`() {
        assertEquals("¥12.50", ExpenseValidation.formatAmount(1250, "CNY"))
        assertEquals("$8.00", ExpenseValidation.formatAmount(800, "USD"))
        assertEquals("HK$1,234.56", ExpenseValidation.formatAmount(123456, "HKD"))
        assertEquals("¥0.01", ExpenseValidation.formatAmount(1, "CNY"))
    }

    @Test
    fun `formatAmountInput round-trips through parse`() {
        assertEquals("32.50", ExpenseValidation.formatAmountInput(3250))
        assertEquals("0.05", ExpenseValidation.formatAmountInput(5))
        assertEquals(3250L, ExpenseValidation.parseAmountToMinor(ExpenseValidation.formatAmountInput(3250)))
        assertEquals(5L, ExpenseValidation.parseAmountToMinor(ExpenseValidation.formatAmountInput(5)))
    }

    @Test
    fun `note and currency rules`() {
        assertNull(ExpenseValidation.noteError("".padEnd(ExpenseValidation.NOTE_MAX, 'a')))
        assertEquals(
            "说明最多 200 个字",
            ExpenseValidation.noteError("a".repeat(ExpenseValidation.NOTE_MAX + 1)),
        )
        assertNull(ExpenseValidation.currencyError("CNY"))
        assertNull(ExpenseValidation.currencyError("HKD"))
        assertEquals("不支持的币种", ExpenseValidation.currencyError("JPY"))
    }
}
