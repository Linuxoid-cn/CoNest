package com.kernixdev.conest.ui.dorm

import com.kernixdev.conest.core.net.dto.DormAuditEventDto
import com.kernixdev.conest.core.net.dto.DormDto
import com.kernixdev.conest.core.net.dto.DormMemberDto
import com.kernixdev.conest.core.net.dto.RemovedDormDto
import com.kernixdev.conest.core.net.dto.TermDto

/**
 * 宿舍相关状态：加载中 / 未加入 / 已加入 / 读取失败 + 成员列表 + 学期列表（P10）
 * + 被移出记录（P10）+ 管理日志（P10）。
 */
data class DormUiState(
    val loading: Boolean = true,
    val dorm: DormDto? = null,
    val loadError: String? = null,
    val submitting: Boolean = false,
    val formError: String? = null,
    val members: List<DormMemberDto> = emptyList(),
    val membersLoading: Boolean = false,
    val membersError: String? = null,
    /** 多学期列表（`startDate` 升序）；P10 起一个宿舍可以有多份。 */
    val terms: List<TermDto> = emptyList(),
    val termsLoading: Boolean = false,
    val termsError: String? = null,
    /** 学期写入（新增 / 修改 / 删除）进行中：按钮禁点，避免重复提交。 */
    val termsSaving: Boolean = false,
    /** 学期表单的中文校验/接口错误。 */
    val termFormError: String? = null,
    /** 转让宿舍长进行中（按钮禁点）。 */
    val leaderTransferring: Boolean = false,
    /** 改宿舍名进行中。 */
    val renaming: Boolean = false,
    /** 移除成员进行中。 */
    val removingMember: Boolean = false,
    /** 设置邀请码有效期进行中。 */
    val inviteSaving: Boolean = false,
    /** 宿舍管理（改名 / 转让 / 移除 / 邀请码有效期）失败的中文原因。 */
    val manageError: String? = null,
    /** 我最近被移出的宿舍（`GET /me/removed`）：宿舍空态里显示红色提示卡。 */
    val removed: List<RemovedDormDto> = emptyList(),
    val removedLoading: Boolean = false,
    /** 宿舍管理日志（只读，`createdAt` 倒序）。 */
    val audit: List<DormAuditEventDto> = emptyList(),
    val auditNextCursor: String? = null,
    val auditLoading: Boolean = false,
    val auditLoadingMore: Boolean = false,
    val auditError: String? = null,
) {
    val hasDorm: Boolean get() = dorm != null

    /** 当前用户是不是宿舍长：账单的修改/作废只对宿舍长开放。 */
    val isLeader: Boolean get() = dorm?.isLeader == true

    /** 管理日志还有下一页。 */
    val auditHasMore: Boolean get() = auditNextCursor != null

    /** 是否显示「你已被移出 X」提示卡：没有宿舍、但有被移出记录。 */
    val showRemovedNotice: Boolean get() = !hasDorm && removed.isNotEmpty()
}
