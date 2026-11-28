package com.kernixdev.conest.core.net.dto

import kotlinx.serialization.Serializable

/**
 * 用户资料（`GET /me`）。字段与 `docs/api.md` §4 一致。
 */
@Serializable
data class MeDto(
    val id: String = "",
    val email: String = "",
    val nickname: String = "",
    val avatarUrl: String? = null,
)
