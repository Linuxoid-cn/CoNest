package com.kernixdev.conest.core.net.dto

import kotlinx.serialization.Serializable

/**
 * 宿舍学期配置（`docs/api.md` §5）。
 *
 * P10 起一个宿舍可以保存**多份**学期（用于统计查「上学期」），每份都有自己的 `id`；
 * 旧接口 `GET/PUT /dorms/current/term` 仍然可用，它操作的是「当前学期 = `endDate` 最晚的那份」。
 *
 * 未配置时服务端返回**空串字段**（`data` 不为 null）：`startDate` / `endDate` 都为空
 * 就表示「还没设过」，界面据此引导用户选模板。
 */
@Serializable
data class TermDto(
    /** 学期 id（P10 新增）；旧接口返回的「单份学期」也会带上服务端生成的 id。 */
    val id: String = "",
    val name: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val updatedAt: String? = null,
    val updatedBy: String? = null,
) {
    val configured: Boolean get() = startDate.isNotBlank() && endDate.isNotBlank()
}

/** `GET /dorms/current/terms` 响应：`startDate` 升序。 */
@Serializable
data class TermListDto(
    val items: List<TermDto> = emptyList(),
)

/** `POST /dorms/current/terms` 请求：新增一份学期（`name` 1–20 字、`startDate < endDate`、跨度 ≤ 400 天）。 */
@Serializable
data class CreateTermRequest(
    val name: String,
    val startDate: String,
    val endDate: String,
)

/**
 * `PATCH /dorms/current/terms/{id}` 请求：只带要改的字段，`null` / 缺省 = 不修改。
 *
 * 三个字段都必须改完仍是合法区间（服务端按合并后的结果校验）。
 */
@Serializable
data class UpdateTermFieldsRequest(
    val name: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
)

/** `PUT /dorms/current/term` 请求（旧接口，兼容）：日期为 `YYYY-MM-DD`（本地日历日）。 */
@Serializable
data class UpdateTermRequest(
    val name: String,
    val startDate: String,
    val endDate: String,
)
