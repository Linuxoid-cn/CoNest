package com.kernixdev.conest.data.model

/**
 * 统计周期（`docs/api.md` §6.7）：`week` 以周一为起点（ISO-8601），
 * `term` 用宿舍的学期配置，没配置时服务端回落到「本月」并标 `fallback`。
 */
enum class SummaryPeriod(val apiValue: String) {
    Day("day"),
    Week("week"),
    Month("month"),
    Year("year"),
    Term("term"),
    ;

    companion object {
        fun fromApiValue(value: String): SummaryPeriod? =
            entries.firstOrNull { it.apiValue == value }
    }
}
