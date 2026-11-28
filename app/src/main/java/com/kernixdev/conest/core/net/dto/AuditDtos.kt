package com.kernixdev.conest.core.net.dto

import kotlinx.serialization.Serializable

/**
 * 宿舍管理审计日志的一条事件（`docs/api.md` §9）。
 *
 * 服务端 append-only，客户端**只读**：没有任何创建 / 修改 / 删除接口。
 *
 * `type` 的取值：`dorm.created` / `dorm.renamed` / `dorm.leader_transferred` /
 * `dorm.member_removed` / `dorm.invite_ttl_changed` / `term.created` / `term.updated` / `term.deleted`。
 */
@Serializable
data class DormAuditEventDto(
    val id: String = "",
    val type: String = "",
    val actorId: String = "",
    val actorName: String = "",
    val targetId: String = "",
    val targetName: String = "",
    /** 人类可读的细节（例如 `"3 号楼 512" -> "3 号楼 512B"`），可能为空串。 */
    val detail: String = "",
    val createdAt: String = "",
)

/** `GET /dorms/current/audit` 响应：`createdAt` 倒序，`nextCursor == null` 表示没有更多。 */
@Serializable
data class DormAuditListDto(
    val items: List<DormAuditEventDto> = emptyList(),
    val nextCursor: String? = null,
)
