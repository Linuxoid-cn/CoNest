package com.kernixdev.conest.core.net.dto

import kotlinx.serialization.Serializable

/**
 * 宿舍学期配置（`docs/api.md` §5）。
 *
 * 未配置时服务端返回**空串字段**（`data` 不为 null）：`startDate` / `endDate` 都为空
 * 就表示「还没设过」，界面据此引导用户选模板。
 */
@Serializable
data class TermDto(
    val name: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val updatedAt: String? = null,
    val updatedBy: String? = null,
) {
    val configured: Boolean get() = startDate.isNotBlank() && endDate.isNotBlank()
}

/** `PUT /dorms/current/term` 请求：日期为 `YYYY-MM-DD`（本地日历日）。 */
@Serializable
data class UpdateTermRequest(
    val name: String,
    val startDate: String,
    val endDate: String,
)
