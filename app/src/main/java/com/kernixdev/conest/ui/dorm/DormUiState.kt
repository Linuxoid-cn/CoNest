package com.kernixdev.conest.ui.dorm

import com.kernixdev.conest.core.net.dto.DormDto
import com.kernixdev.conest.core.net.dto.DormMemberDto

/** 宿舍相关状态：加载中 / 未加入 / 已加入 / 读取失败 + 成员列表（P4）。 */
data class DormUiState(
    val loading: Boolean = true,
    val dorm: DormDto? = null,
    val loadError: String? = null,
    val submitting: Boolean = false,
    val formError: String? = null,
    val members: List<DormMemberDto> = emptyList(),
    val membersLoading: Boolean = false,
    val membersError: String? = null,
) {
    val hasDorm: Boolean get() = dorm != null
}
