package com.kernixdev.conest.data.model

import androidx.annotation.StringRes
import com.kernixdev.conest.R

/**
 * 账单类别（宿舍场景里最常出现的几类，含水电费）。
 *
 * `apiValue` 是契约里的稳定值（`docs/api.md` §6.2），界面上显示 [labelRes]。
 * 类别只是展示/筛选用的元数据，不参与版本链哈希（见 `docs/expense-versions.md` §2.2）。
 */
enum class ExpenseCategory(
    val apiValue: String,
    @param:StringRes val labelRes: Int,
) {
    WaterElectricity("water_electricity", R.string.expense_category_water_electricity),
    Rent("rent", R.string.expense_category_rent),
    Daily("daily", R.string.expense_category_daily),
    Meal("meal", R.string.expense_category_meal),
    Other("other", R.string.expense_category_other),
    ;

    companion object {
        /** 契约里允许的类别 apiValue（顺序即界面顺序）。 */
        val apiValues: List<String> = entries.map { it.apiValue }

        fun fromApiValue(value: String): ExpenseCategory? =
            entries.firstOrNull { it.apiValue == value }
    }
}
