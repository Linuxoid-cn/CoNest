package com.kernixdev.conest.core.net.dto

import kotlinx.serialization.Serializable

/**
 * 用户资料（`GET /me`）。字段与 `docs/api.md` §3 一致。
 * `school` 来自离线选校名单，可为空。
 *
 * `avatarUrl` / `payQrUrl` 可能是**相对路径**（`/api/v1/...`），显示前用 `AppConfig.absoluteUrl()` 拼 baseUrl。
 */
@Serializable
data class MeDto(
    val id: String = "",
    val email: String = "",
    val nickname: String = "",
    val avatarUrl: String? = null,
    val school: String? = null,
    /** 我的收款码（P15）；没设置为 null。 */
    val payQrUrl: String? = null,
)
