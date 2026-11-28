package com.kernixdev.conest.core.validation

import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * 邀请码有效期的纯计算（`docs/api.md` §4，P10）。
 *
 * 与界面共用：宿舍长选「3 天」→ 换算成秒提交；卡片上显示「剩 6 天 3 小时」/「已过期」。
 * 纯 JVM 逻辑（没有 Android 依赖），可以在单测里直接验证。
 *
 * 单位换算按自然日历的天/月/年（月 = 30 天、年 = 365 天），与服务端「≤ 10 年 = 315 360 000 秒」一致。
 */
object InviteTtl {

    const val MINUTE_SECONDS: Long = 60L
    const val HOUR_SECONDS: Long = 3_600L
    const val DAY_SECONDS: Long = 86_400L
    const val MONTH_SECONDS: Long = 2_592_000L
    const val YEAR_SECONDS: Long = 31_536_000L

    /** 上限：10 年（`docs/api.md` §4）。 */
    const val MAX_SECONDS: Long = 315_360_000L

    /** 邀请码有效期的展示状态。 */
    sealed interface Expiry {
        /** 永久有效（`ttlSeconds == null`）。 */
        data object Permanent : Expiry

        /** 已过期（`expiresAt` 不晚于现在）。 */
        data object Expired : Expiry

        /** 还剩多久：`days` 可能为 0（不足一天时用 `hours`/`minutes`）。 */
        data class Remaining(val days: Long, val hours: Long, val minutes: Long) : Expiry
    }

    /** 数量 + 单位（秒）→ TTL 秒数；数量 ≤ 0 返回 `null`（调用方提示「请输入大于 0 的数量」）。 */
    fun secondsOf(amount: Long, unitSeconds: Long): Long? {
        if (amount <= 0L || unitSeconds <= 0L) return null
        // 先判上限再乘，避免 amount 很大时溢出
        if (amount > MAX_SECONDS / unitSeconds) return null
        return amount * unitSeconds
    }

    /** 提交前校验：`null` = 通过（`ttlSeconds == null` 表示永久，永远合法）。 */
    fun errorOf(ttlSeconds: Long?): String? = when {
        ttlSeconds == null -> null
        ttlSeconds <= 0L -> "有效期必须大于 0"
        ttlSeconds > MAX_SECONDS -> "有效期最长 10 年"
        else -> null
    }

    /** 过期时间 → 展示状态；`expiresAt` 为空或解析失败按「永久」处理（老数据）。 */
    fun expiryOf(expiresAt: String?, now: Instant = Instant.now()): Expiry {
        val raw = expiresAt?.takeIf { it.isNotBlank() } ?: return Expiry.Permanent
        val instant = try {
            OffsetDateTime.parse(raw).toInstant()
        } catch (_: DateTimeParseException) {
            return Expiry.Permanent
        }
        val remaining = instant.epochSecond - now.epochSecond
        if (remaining <= 0L) return Expiry.Expired
        val days = remaining / DAY_SECONDS
        val hours = (remaining % DAY_SECONDS) / HOUR_SECONDS
        val minutes = (remaining % HOUR_SECONDS) / MINUTE_SECONDS
        return Expiry.Remaining(days = days, hours = hours, minutes = minutes)
    }
}
