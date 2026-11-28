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
 * 宿舍信息。`inviteCode` 永久有效；`role` 恒为 null（暂不做角色/权限）。
 * 学校挂在**个人资料**上（见 [MeDto.school]），不在宿舍。
 */
@Serializable
data class DormDto(
    val id: String = "",
    val name: String = "",
    val inviteCode: String = "",
    val memberCount: Int = 0,
    val createdAt: String = "",
    val role: String? = null,
)
