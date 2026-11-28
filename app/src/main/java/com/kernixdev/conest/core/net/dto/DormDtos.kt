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
 * 宿舍信息。`inviteCode` 永久有效。
 *
 * `leaderId` / `leaderName` 是宿舍长：创建者默认成为宿舍长，之后可在宿舍页转让
 * （`POST /dorms/current/leader`）。`role` 是**当前登录者**的角色：`leader` / `member`，
 * 账单的修改与作废只允许宿舍长（服务端另有管理权限）。
 */
@Serializable
data class DormDto(
    val id: String = "",
    val name: String = "",
    val inviteCode: String = "",
    val memberCount: Int = 0,
    val createdAt: String = "",
    val role: String? = null,
    val leaderId: String = "",
    val leaderName: String = "",
) {
    val isLeader: Boolean get() = role == ROLE_LEADER

    companion object {
        const val ROLE_LEADER = "leader"
        const val ROLE_MEMBER = "member"
    }
}

/** `POST /dorms/current/leader` 请求：把宿舍长转让给本宿舍的某位成员（`id` 为成员 id）。 */
@Serializable
data class TransferLeaderRequest(
    val memberId: String,
)

/** `PATCH /dorms/current` 请求：改宿舍名（只有宿舍长可改）。 */
@Serializable
data class UpdateDormRequest(
    val name: String,
)
