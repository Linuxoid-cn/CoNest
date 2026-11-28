package com.kernixdev.conest.ui.bills

import java.time.OffsetDateTime
import java.time.Year
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val sameYearFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val otherYearFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * 账单时间展示：ISO-8601（带偏移量）→ **设备时区** 的短格式。
 *
 * 契约里 `occurredAt` 带时区（例如 `2026-11-28T12:30:00+08:00`），
 * 宿舍成员可能在不同时区，展示统一换算到本机时区，今年内的账省掉年份。
 */
internal fun formatOccurredAt(iso: String): String {
    val zoned = runCatching {
        OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault())
    }.getOrNull() ?: return iso.take(16).replace('T', ' ')

    val formatter = if (zoned.year == Year.now().value) sameYearFormatter else otherYearFormatter
    return zoned.format(formatter)
}
