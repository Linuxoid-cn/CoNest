package com.kernixdev.conest.data.repository

import com.kernixdev.conest.core.net.ApiError
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.net.ConestApi
import com.kernixdev.conest.core.net.apiCall
import com.kernixdev.conest.core.net.dto.CreateDormRequest
import com.kernixdev.conest.core.net.dto.DormDto
import com.kernixdev.conest.core.net.dto.DormMemberDto
import com.kernixdev.conest.core.net.dto.JoinDormRequest
import com.kernixdev.conest.core.net.dto.TermDto
import com.kernixdev.conest.core.net.dto.TransferLeaderRequest
import com.kernixdev.conest.core.net.dto.UpdateDormRequest
import com.kernixdev.conest.core.net.dto.UpdateTermRequest

/**
 * 宿舍仓库：当前宿舍、创建、邀请码加入、成员列表、学期配置。
 *
 * `GET /dorms/current` 在「还没加入宿舍」时返回业务码 2003，
 * 这里把它翻译成 `Success(null)`，让 UI 用「空态」而不是「错误态」展示。
 */
class DormRepository(private val api: ConestApi) {

    suspend fun current(): ApiResult<DormDto?> =
        when (val result = apiCall { api.currentDorm() }) {
            is ApiResult.Success -> ApiResult.Success(result.data)
            is ApiResult.Failure -> {
                val code = (result.error as? ApiError.Business)?.code
                if (code == CODE_NO_DORM) ApiResult.Success(null) else result
            }
        }

    suspend fun create(name: String): ApiResult<DormDto> =
        apiCall { api.createDorm(CreateDormRequest(name = name.trim())) }

    suspend fun join(inviteCode: String): ApiResult<DormDto> =
        apiCall { api.joinDorm(JoinDormRequest(inviteCode = inviteCode.trim().uppercase())) }

    /** 成员列表（`joinedAt` 升序）。 */
    suspend fun members(): ApiResult<List<DormMemberDto>> =
        when (val result = apiCall { api.dormMembers() }) {
            is ApiResult.Success -> ApiResult.Success(result.data.items)
            is ApiResult.Failure -> result
        }

    /** 转让宿舍长（只有现任宿舍长可调用）；返回更新后的宿舍信息（`role` 会变成 `member`）。 */
    suspend fun transferLeader(memberId: String): ApiResult<DormDto> =
        apiCall { api.transferLeader(TransferLeaderRequest(memberId = memberId)) }

    /** 改宿舍名（只有宿舍长可改）。 */
    suspend fun rename(name: String): ApiResult<DormDto> =
        apiCall { api.renameDorm(UpdateDormRequest(name = name.trim())) }

    /** 移除成员（只有宿舍长可调；不能移除自己）。 */
    suspend fun removeMember(memberId: String): ApiResult<DormDto> =
        apiCall { api.removeMember(memberId) }

    /** 学期区间；未配置时字段为空串（`TermDto.configured == false`）。 */
    suspend fun term(): ApiResult<TermDto> = apiCall { api.currentTerm() }

    suspend fun updateTerm(name: String, startDate: String, endDate: String): ApiResult<TermDto> =
        apiCall {
            api.updateTerm(
                UpdateTermRequest(
                    name = name.trim(),
                    startDate = startDate.trim(),
                    endDate = endDate.trim(),
                ),
            )
        }

    private companion object {
        /** `docs/api.md` §1.1：2003 = 当前没有宿舍。 */
        const val CODE_NO_DORM = 2003
    }
}
