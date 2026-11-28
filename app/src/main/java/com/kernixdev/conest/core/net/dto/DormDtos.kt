package com.kernixdev.conest.core.net.dto

import kotlinx.serialization.Serializable

/** `POST /dorms` 请求：宿舍名 1–20 字。 */
@Serializable
data class CreateDormRequest(
    val name: String,
)

/** `POST /dorms/join` 请求：6 位邀请码（大写字母 + 数字）。 */
@Serializable
data class JoinDormRequest(
    val inviteCode: String,
)

/**
 * 宿舍信息。`inviteCode` 永久有效；`role` 恒为 null（暂不做角色/权限）；
 * `school` 来自离线选校名单，可为空。
 */
@Serializable
data class DormDto(
    val id: String = "",
    val name: String = "",
    val inviteCode: String = "",
    val memberCount: Int = 0,
    val createdAt: String = "",
    val school: String? = null,
    val role: String? = null,
)

/** `PATCH /dorms/current` 请求：只带要改的字段，`null` 表示不改。 */
@Serializable
data class UpdateDormRequest(
    val name: String? = null,
    val school: String? = null,
)
