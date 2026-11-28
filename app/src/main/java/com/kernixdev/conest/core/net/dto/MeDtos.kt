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

/** `PUT /me/pay-qr`：设置 / 清除我的收款码（`fileId` 空 = 清除）。 */
@Serializable
data class PayQrRequest(
    val fileId: String = "",
)

/**
 * 内置头像（服务端真实渲染的 PNG）。
 *
 * [url] 是**相对路径**（`/api/v1/avatars/preset/1.png`），显示时用 `AppConfig.absoluteUrl()` 拼 baseUrl；
 * 直接存进 `avatarUrl` 也没问题：服务端和客户端都按相对路径处理，换域名不用改数据。
 */
@Serializable
data class AvatarPresetDto(
    val id: String = "",
    val url: String = "",
    val name: String = "",
)

/** `GET /avatars/presets` 响应。 */
@Serializable
data class AvatarPresetsDto(
    val items: List<AvatarPresetDto> = emptyList(),
)

/** `POST /files/upload-ticket` 请求：向业务后端要直传票据（单文件 ≤5 MB）。 */
@Serializable
data class UploadTicketRequest(
    val purpose: String,
    val contentType: String,
    val sizeBytes: Long,
    val name: String = "",
)

/**
 * `POST /files/upload-ticket` 响应。
 *
 * 流程：开票拿到 [fileId] 与 [uploadUrl]（相对路径）→ 客户端 `PUT` 原始字节 → 用 [fileUrl] 显示
 * （带签名，可以直接给 Coil / `<img>`）。
 */
@Serializable
data class UploadTicketDto(
    val fileId: String = "",
    val uploadUrl: String = "",
    val method: String = "PUT",
    val headers: Map<String, String> = emptyMap(),
    val fileUrl: String = "",
    val maxBytes: Long = 0L,
    val expiresAt: String? = null,
)

/**
 * 一条「我被移出的宿舍」记录（`GET /me/removed`，`docs/api.md` §3.1）。
 *
 * 服务端取该用户最近 5 条 `dorm.member_removed` 审计事件、倒序返回；
 * 被移出后 `GET /dorms/current` 会返回 `2003`，客户端用这个列表显示「你已被移出 X」。
 */
@Serializable
data class RemovedDormDto(
    val dormId: String = "",
    val dormName: String = "",
    val removedAt: String = "",
    /** 操作人昵称（宿舍长）。 */
    val removedBy: String = "",
)

/** `GET /me/removed` 响应：倒序，最多 5 条。 */
@Serializable
data class RemovedDormListDto(
    val items: List<RemovedDormDto> = emptyList(),
)
