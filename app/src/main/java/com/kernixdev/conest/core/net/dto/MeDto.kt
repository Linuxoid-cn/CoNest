package com.kernixdev.conest.core.net.dto

import kotlinx.serialization.Serializable

/**
 * 用户资料（`GET /me`）。字段与 `docs/api.md` §3 一致。
 * `school` 来自离线选校名单，可为空。
 */
@Serializable
data class MeDto(
    val id: String = "",
    val email: String = "",
    val nickname: String = "",
    val avatarUrl: String? = null,
    val school: String? = null,
)
