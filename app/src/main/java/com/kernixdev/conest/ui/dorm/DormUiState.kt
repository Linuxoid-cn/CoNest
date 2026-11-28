package com.kernixdev.conest.ui.dorm

import com.kernixdev.conest.core.net.dto.DormDto
import com.kernixdev.conest.core.net.dto.DormMemberDto
import com.kernixdev.conest.core.net.dto.TermDto

/** 宿舍相关状态：加载中 / 未加入 / 已加入 / 读取失败 + 成员列表（P4）+ 学期配置（P6）。 */
data class DormUiState(
    val loading: Boolean = true,
    val dorm: DormDto? = null,
    val loadError: String? = null,
    val submitting: Boolean = false,
    val formError: String? = null,
    val members: List<DormMemberDto> = emptyList(),
    val membersLoading: Boolean = false,
    val membersError: String? = null,
    /** 学期区间；`null` = 还没拉到，`configured == false` = 拉到了但没配过。 */
    val term: TermDto? = null,
    val termLoading: Boolean = false,
    val termError: String? = null,
    val termSaving: Boolean = false,
    val termFormError: String? = null,
    /** 转让宿舍长进行中（按钮禁点）。 */
    val leaderTransferring: Boolean = false,
    /** 改宿舍名进行中。 */
    val renaming: Boolean = false,
    /** 移除成员进行中。 */
    val removingMember: Boolean = false,
    /** 宿舍管理（改名 / 转让 / 移除）失败的中文原因。 */
    val manageError: String? = null,
) {
    val hasDorm: Boolean get() = dorm != null

    /** 当前用户是不是宿舍长：账单的修改/作废只对宿舍长开放。 */
    val isLeader: Boolean get() = dorm?.isLeader == true
}
