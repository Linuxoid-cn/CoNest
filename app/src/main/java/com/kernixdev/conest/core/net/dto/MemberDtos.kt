package com.kernixdev.conest.core.net.dto

import kotlinx.serialization.Serializable

/**
 * 宿舍成员（`GET /dorms/current/members` 的一项）。
 *
 * P15 新增两个字段：
 * - [isLeader]：谁是宿舍长（新增账单时**默认由宿舍长垫付**，客户端据此选默认付款人）；
 * - [payQrUrl]：该成员的收款码（相对路径），别人还钱时直接显示二维码。
 */
@Serializable
data class DormMemberDto(
    val id: String = "",
    val nickname: String = "",
    val avatarUrl: String? = null,
    val joinedAt: String = "",
    val isLeader: Boolean = false,
    val payQrUrl: String? = null,
)

/** `GET /dorms/current/members` 响应：`joinedAt` 升序（同时间按 `id` 兜底，保证顺序稳定）。 */
@Serializable
data class MemberListDto(
    val items: List<DormMemberDto> = emptyList(),
)
