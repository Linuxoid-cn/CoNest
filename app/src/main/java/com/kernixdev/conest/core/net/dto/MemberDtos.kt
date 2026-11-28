package com.kernixdev.conest.core.net.dto

import kotlinx.serialization.Serializable

/** 宿舍成员（`GET /dorms/current/members` 的一项）。 */
@Serializable
data class DormMemberDto(
    val id: String = "",
    val nickname: String = "",
    val avatarUrl: String? = null,
    val joinedAt: String = "",
)

/** `GET /dorms/current/members` 响应：`joinedAt` 升序（同时间按 `id` 兜底，保证顺序稳定）。 */
@Serializable
data class MemberListDto(
    val items: List<DormMemberDto> = emptyList(),
)
