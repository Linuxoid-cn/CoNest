package com.kernixdev.conest.core.validation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * 邀请码有效期的纯 JVM 单测（`docs/api.md` §4）：单位换算、10 年上限、剩余时间的展示状态。
 */
class InviteTtlTest {

    @Test
    fun `unit conversion multiplies amount by unit seconds`() {
        assertEquals(7L * InviteTtl.DAY_SECONDS, InviteTtl.secondsOf(7L, InviteTtl.DAY_SECONDS))
        assertEquals(3L * InviteTtl.HOUR_SECONDS, InviteTtl.secondsOf(3L, InviteTtl.HOUR_SECONDS))
        assertEquals(InviteTtl.YEAR_SECONDS, InviteTtl.secondsOf(1L, InviteTtl.YEAR_SECONDS))
        // 非正数无效
        assertNull(InviteTtl.secondsOf(0L, InviteTtl.DAY_SECONDS))
        assertNull(InviteTtl.secondsOf(-1L, InviteTtl.DAY_SECONDS))
        // 超过 10 年直接判无效（不产生溢出的巨大值）
        assertNull(InviteTtl.secondsOf(11L, InviteTtl.YEAR_SECONDS))
        assertNull(InviteTtl.secondsOf(Long.MAX_VALUE, InviteTtl.DAY_SECONDS))
    }

    @Test
    fun `error check enforces positive and ten year cap`() {
        assertNull(InviteTtl.errorOf(null)) // 永久
        assertEquals("有效期必须大于 0", InviteTtl.errorOf(0L))
        assertNull(InviteTtl.errorOf(InviteTtl.MAX_SECONDS))
        assertEquals("有效期最长 10 年", InviteTtl.errorOf(InviteTtl.MAX_SECONDS + 1))
    }

    @Test
    fun `expiry without expiresAt is permanent`() {
        assertEquals(InviteTtl.Expiry.Permanent, InviteTtl.expiryOf(null))
        assertEquals(InviteTtl.Expiry.Permanent, InviteTtl.expiryOf(""))
        assertEquals(InviteTtl.Expiry.Permanent, InviteTtl.expiryOf("不是时间"))
    }

    @Test
    fun `past expiresAt is expired`() {
        val now = Instant.parse("2026-11-28T10:00:00Z")
        val past = OffsetDateTime.ofInstant(now.minusSeconds(60), ZoneOffset.UTC).toString()
        assertEquals(InviteTtl.Expiry.Expired, InviteTtl.expiryOf(past, now))
        // 恰好到点也算过期
        val exact = OffsetDateTime.ofInstant(now, ZoneOffset.UTC).toString()
        assertEquals(InviteTtl.Expiry.Expired, InviteTtl.expiryOf(exact, now))
    }

    @Test
    fun `remaining time splits into days hours minutes`() {
        val now = Instant.parse("2026-11-28T10:00:00Z")
        val sixDaysThreeHours = OffsetDateTime.ofInstant(
            now.plusSeconds(6 * InviteTtl.DAY_SECONDS + 3 * InviteTtl.HOUR_SECONDS + 5 * 60),
            ZoneOffset.UTC,
        ).toString()
        assertEquals(
            InviteTtl.Expiry.Remaining(days = 6, hours = 3, minutes = 5),
            InviteTtl.expiryOf(sixDaysThreeHours, now),
        )

        val fortyMinutes = OffsetDateTime.ofInstant(now.plusSeconds(40 * 60), ZoneOffset.UTC).toString()
        assertEquals(
            InviteTtl.Expiry.Remaining(days = 0, hours = 0, minutes = 40),
            InviteTtl.expiryOf(fortyMinutes, now),
        )
    }
}
