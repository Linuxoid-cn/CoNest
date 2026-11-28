package com.kernixdev.conest.core.validation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `category rules accept empty and known values`() {
        assertNull(ExpenseValidation.categoryError(""))
        ExpenseValidation.categories.forEach { assertNull(ExpenseValidation.categoryError(it)) }
        assertEquals("不支持的账单类别", ExpenseValidation.categoryError("petrol"))
        // 水电费是本期新增的默认场景
        assertTrue("water_electricity" in ExpenseValidation.categories)
    }

    @Test
    fun `split shares always sum to the total`() {
        assertEquals(listOf(34L, 33L, 33L), ExpenseValidation.splitShares(100, 3))
        assertEquals(listOf(3000L, 3000L), ExpenseValidation.splitShares(6000, 2))
        assertEquals(listOf(1L), ExpenseValidation.splitShares(1, 1))
        // 除不尽：余数从第一个人开始各 +1 分
        assertEquals(listOf(26L, 25L, 25L, 25L), ExpenseValidation.splitShares(101, 4))

        listOf(1L, 7L, 99L, 1234L, 88888L).forEach { total ->
            (1..7).forEach { count ->
                val shares = ExpenseValidation.splitShares(total, count)
                assertEquals(count, shares.size)
                assertEquals(total, shares.sum())
                // 总额比人数还少时允许有人分到 0 分，但绝不允许出现负数
                assertTrue(shares.all { it >= 0L })
            }
        }
    }

    @Test
    fun `split shares tolerate empty or invalid input`() {
        assertTrue(ExpenseValidation.splitShares(100, 0).isEmpty())
        assertTrue(ExpenseValidation.splitShares(0, 4).isEmpty())
        assertTrue(ExpenseValidation.splitShares(-1, 4).isEmpty())
    }

    @Test
    fun `field labels cover chained and metadata fields`() {
        assertEquals("金额", ExpenseValidation.fieldLabel("amountMinor"))
        assertEquals("付款人", ExpenseValidation.fieldLabel("payerId"))
        assertEquals("类别", ExpenseValidation.fieldLabel("category"))
        assertEquals("分摊", ExpenseValidation.fieldLabel("splitMemberIds"))
        assertEquals("unknown", ExpenseValidation.fieldLabel("unknown"))
    }

    /** `:shared` 只放契约值，界面枚举在客户端；两边顺序必须一致，否则界面上类别胶囊会错位。 */
    @Test
    fun `app category enum matches shared contract values`() {
        assertEquals(
            ExpenseValidation.categories,
            com.kernixdev.conest.data.model.ExpenseCategory.entries.map { it.apiValue },
        )
    }
}
