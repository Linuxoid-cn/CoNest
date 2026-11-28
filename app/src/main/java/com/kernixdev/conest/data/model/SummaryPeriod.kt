package com.kernixdev.conest.data.model

/**
 * 统计周期（`docs/api.md` §6.7）：`week` 以周一为起点（ISO-8601），
 * `term` 用宿舍的学期配置，没配置时服务端回落到「本月」并标 `fallback`。
 *
 * 枚举顺序就是界面上的胶囊顺序：日 / 周 / 月 / **学期** / 学年
 * （学期是宿舍记账最常用的口径，排在学年之前；`apiValue` 不变）。
 */
enum class SummaryPeriod(val apiValue: String) {
    Day("day"),
    Week("week"),
    Month("month"),
    Term("term"),
    Year("year"),
    ;

    companion object {
        fun fromApiValue(value: String): SummaryPeriod? =
            entries.firstOrNull { it.apiValue == value }
    }
}
