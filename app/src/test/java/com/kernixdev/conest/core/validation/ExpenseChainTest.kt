package com.kernixdev.conest.core.validation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 版本链规范的可执行用例：向量直接抄 `docs/expense-versions.md` §3.2。
 *
 * 这些用例替代了之前「临时 `kotlinc` 跑一遍」的做法 —— 只要 canonical 实现或
 * `snapshot` 字段集合被动过，这里就会红。
 */
class ExpenseChainTest {

    private fun v1(): ExpenseCommitPayload = ExpenseCommitPayload(
        expenseId = "exp_001",
        version = 1,
        authorId = "u_mock_001",
        createdAt = "2026-11-28T12:31:00+08:00",
        op = "create",
        fields = ExpenseChain.CREATE_FIELDS,
        prevHash = ExpenseChain.GENESIS_PREV_HASH,
        amountMinor = 3200,
        currency = "CNY",
        note = "外卖",
        occurredAt = "2026-11-28T12:30:00+08:00",
        payerId = "u_mock_001",
    )

    private fun v2(prev: String): ExpenseCommitPayload = v1().copy(
        version = 2,
        createdAt = "2026-11-28T15:02:00+08:00",
        op = "edit",
        fields = listOf("amountMinor", "note"),
        prevHash = prev,
        amountMinor = 3500,
        note = "外卖（加饮料）",
    )

    private fun v3(prev: String): ExpenseCommitPayload = v2(prev).copy(
        version = 3,
        authorId = "u_mock_002",
        createdAt = "2026-11-28T18:40:00+08:00",
        fields = listOf("note"),
        prevHash = prev,
        note = "外卖（加饮料，室友分摊）",
    )

    @Test
    fun `v1 hash matches documented vector`() {
        assertEquals(
            "sha256:e64d612b9ee742c1ac78942cf61598c830d8ac0ab181208b8fdbb023cfdf2341",
            ExpenseChain.hash(v1()),
        )
    }

    @Test
    fun `v2 and v3 hashes match documented vectors`() {
        val h1 = ExpenseChain.hash(v1())
        val h2 = ExpenseChain.hash(v2(h1))
        assertEquals(
            "sha256:44d22080ac9627bbbad50bc1bd9a280ef7e33edd9dde693c3cac045ac02b9b75",
            h2,
        )
        assertEquals(
            "sha256:46b7af9013e7734fd27f1d942c99f8c498effc44d71784fcabd849978ff01280",
            ExpenseChain.hash(v3(h2)),
        )
    }

    @Test
    fun `verify accepts an intact chain regardless of input order`() {
        val h1 = ExpenseChain.hash(v1())
        val h2 = ExpenseChain.hash(v2(h1))
        val h3 = ExpenseChain.hash(v3(h2))
        val entries = listOf(
            ExpenseCommitEntry(v3(h2), h3),
            ExpenseCommitEntry(v1(), h1),
            ExpenseCommitEntry(v2(h1), h2),
        )

        val result = ExpenseChain.verify("exp_001", entries)

        assertTrue(result.valid)
        assertEquals(3, result.checkedVersions)
        assertNull(result.brokenAtVersion)
    }

    @Test
    fun `verify flags the first version whose snapshot was tampered`() {
        val h1 = ExpenseChain.hash(v1())
        val h2 = ExpenseChain.hash(v2(h1))
        val h3 = ExpenseChain.hash(v3(h2))
        val tamperedV2 = ExpenseCommitEntry(v2(h1).copy(amountMinor = 3501), h2)

        val result = ExpenseChain.verify(
            "exp_001",
            listOf(ExpenseCommitEntry(v1(), h1), tamperedV2, ExpenseCommitEntry(v3(h2), h3)),
        )

        assertFalse(result.valid)
        assertEquals(2, result.brokenAtVersion)
    }

    @Test
    fun `verify flags a broken prev hash`() {
        val h1 = ExpenseChain.hash(v1())
        val h2 = ExpenseChain.hash(v2(h1))
        val wrongPrev = ExpenseCommitEntry(v2(ExpenseChain.GENESIS_PREV_HASH), h2)

        val result = ExpenseChain.verify(
            "exp_001",
            listOf(ExpenseCommitEntry(v1(), h1), wrongPrev),
        )

        assertFalse(result.valid)
        assertEquals(2, result.brokenAtVersion)
    }

    @Test
    fun `canonical keeps non-ascii raw and escapes json specials`() {
        val canonical = ExpenseChain.canonical(v1().copy(note = "外卖"))

        // 非 ASCII 原样保留（不做 \uXXXX 转义）
        assertTrue(canonical.contains("\"note\":\"外卖\""))
        // 键序：authorId 在 change 之前，version 在最后
        assertTrue(canonical.indexOf("\"authorId\"") < canonical.indexOf("\"change\""))
        assertTrue(canonical.endsWith("\"version\":1}"))
    }

    @Test
    fun `canonical escapes quote backslash and control chars`() {
        val withQuote = ExpenseChain.canonical(v1().copy(note = "a\"b"))
        val withBackslash = ExpenseChain.canonical(v1().copy(note = "a\\b"))
        val withNewline = ExpenseChain.canonical(v1().copy(note = "a\nb"))

        assertTrue(withQuote.contains("\"note\":\"a\\\"b\""))
        assertTrue(withBackslash.contains("\"note\":\"a\\\\b\""))
        assertTrue(withNewline.contains("\"note\":\"a\\nb\""))
    }

    /**
     * 作废（P9）不删历史：`op = revoke` 的 commit 只追加一版、`fields` 为空，
     * 链必须照样校验通过 —— 这是「账单只能作废不能删除」在契约层的保证。
     */
    @Test
    fun `revoke commit keeps the chain valid`() {
        val h1 = ExpenseChain.hash(v1())
        val h2 = ExpenseChain.hash(v2(h1))
        val h3 = ExpenseChain.hash(v3(h2))
        val revoke = v3(h3).copy(
            version = 4,
            authorId = "u_mock_002",
            createdAt = "2026-11-28T19:10:00+08:00",
            op = "revoke",
            fields = emptyList(),
            prevHash = h3,
        )
        val h4 = ExpenseChain.hash(revoke)

        val result = ExpenseChain.verify(
            "exp_001",
            listOf(
                ExpenseCommitEntry(v1(), h1),
                ExpenseCommitEntry(v2(h1), h2),
                ExpenseCommitEntry(v3(h2), h3),
                ExpenseCommitEntry(revoke, h4),
            ),
        )

        assertTrue(result.valid)
        assertEquals(4, result.checkedVersions)
        assertNull(result.brokenAtVersion)
    }
}
