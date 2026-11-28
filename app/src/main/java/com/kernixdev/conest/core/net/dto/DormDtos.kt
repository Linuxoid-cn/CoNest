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
 * 宿舍信息。
 *
 * `inviteCode` 的有效期由宿舍长设置（P10）：`inviteCodeIssuedAt` 是最近一次签发时间，
 * `inviteCodeTtlSeconds` 为 `null` 表示**永久有效**，否则 `inviteCodeExpiresAt` = 签发时间 + TTL。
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
    /** 邀请码最近一次签发时间（ISO-8601）；空串 = 老数据，按「永久有效」处理。 */
    val inviteCodeIssuedAt: String = "",
    /** 邀请码有效期秒数；`null` = 永久有效。 */
    val inviteCodeTtlSeconds: Long? = null,
    /** 邀请码过期时间（ISO-8601）；`null` = 永久有效。 */
    val inviteCodeExpiresAt: String? = null,
) {
    val isLeader: Boolean get() = role == ROLE_LEADER

    companion object {
        const val ROLE_LEADER = "leader"
        const val ROLE_MEMBER = "member"
    }
}

/** `PATCH /dorms/current/invite` 请求：`ttlSeconds = null` 表示永久有效（服务端上限 10 年）。 */
@Serializable
data class UpdateInviteTtlRequest(
    val ttlSeconds: Long? = null,
)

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
