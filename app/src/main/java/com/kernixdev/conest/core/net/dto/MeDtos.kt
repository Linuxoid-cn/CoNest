package com.kernixdev.conest.core.net.dto

import kotlinx.serialization.Serializable

/**
 * `PATCH /me` 请求：只带要改的字段。
 * `null` 等价于「不修改」（不是清空），具体见 `docs/api.md` §3。
 */
@Serializable
data class UpdateMeRequest(
    val nickname: String? = null,
    val avatarUrl: String? = null,
    val school: String? = null,
)

/** 内置头像（后端下发）。 */
@Serializable
data class AvatarPresetDto(
    val id: String = "",
    val url: String = "",
)

/** `GET /avatars/presets` 响应。 */
@Serializable
data class AvatarPresetsDto(
    val items: List<AvatarPresetDto> = emptyList(),
)

/** `POST /files/upload-ticket` 请求：向业务后端要 OpenList 直传票据。 */
@Serializable
data class UploadTicketRequest(
    val purpose: String,
    val contentType: String,
    val sizeBytes: Long,
)

/** `POST /files/upload-ticket` 响应：拿到票后由客户端直传 OpenList，成功后把 [fileUrl] 回填到 `PATCH /me`。 */
@Serializable
data class UploadTicketDto(
    val uploadUrl: String = "",
    val method: String = "PUT",
    val headers: Map<String, String> = emptyMap(),
    val fileUrl: String = "",
    val expiresAt: String? = null,
)
