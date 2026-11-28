package com.kernixdev.conest.data.repository

import com.kernixdev.conest.core.net.ApiError
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.net.ConestApi
import com.kernixdev.conest.core.net.apiCall
import com.kernixdev.conest.core.net.apiCallUnit
import com.kernixdev.conest.core.net.dto.CreateDormRequest
import com.kernixdev.conest.core.net.dto.CreateTermRequest
import com.kernixdev.conest.core.net.dto.DormAuditListDto
import com.kernixdev.conest.core.net.dto.DormDto
import com.kernixdev.conest.core.net.dto.DormMemberDto
import com.kernixdev.conest.core.net.dto.JoinDormRequest
import com.kernixdev.conest.core.net.dto.TermDto
import com.kernixdev.conest.core.net.dto.TransferLeaderRequest
import com.kernixdev.conest.core.net.dto.UpdateDormRequest
import com.kernixdev.conest.core.net.dto.UpdateInviteTtlRequest
import com.kernixdev.conest.core.net.dto.UpdateTermFieldsRequest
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

    // -------------------------------------------------------------- 多学期（P10）

    /** 学期列表（`startDate` 升序）；没有宿舍时按空列表处理，让界面走空态。 */
    suspend fun terms(): ApiResult<List<TermDto>> =
        when (val result = apiCall { api.terms() }) {
            is ApiResult.Success -> ApiResult.Success(result.data.items)
            is ApiResult.Failure -> {
                if ((result.error as? ApiError.Business)?.code == CODE_NO_DORM) {
                    ApiResult.Success(emptyList())
                } else {
                    result
                }
            }
        }

    suspend fun createTerm(name: String, startDate: String, endDate: String): ApiResult<TermDto> =
        apiCall {
            api.createTerm(
                CreateTermRequest(
                    name = name.trim(),
                    startDate = startDate.trim(),
                    endDate = endDate.trim(),
                ),
            )
        }

    /** 修改学期：只传要改的字段（`null` = 不改），服务端按合并后的结果校验区间。 */
    suspend fun updateTermFields(
        id: String,
        name: String? = null,
        startDate: String? = null,
        endDate: String? = null,
    ): ApiResult<TermDto> = apiCall {
        api.updateTermFields(
            id = id,
            body = UpdateTermFieldsRequest(name = name, startDate = startDate, endDate = endDate),
        )
    }

    /**
     * 删除学期。
     *
     * 契约没规定 `DELETE` 的响应体形状，这里只校验业务码（`apiCallUnit`）再重拉列表，
     * 服务端返回剩余列表、空对象或 `data: null` 都不会影响客户端。
     */
    suspend fun deleteTerm(id: String): ApiResult<List<TermDto>> =
        when (val result = apiCallUnit { api.deleteTerm(id) }) {
            is ApiResult.Success -> terms()
            is ApiResult.Failure -> result
        }

    // ------------------------------------------------------- 邀请码有效期（P10）

    /** 设置邀请码有效期：`null` = 永久；服务端上限 10 年。 */
    suspend fun updateInviteTtl(ttlSeconds: Long?): ApiResult<DormDto> =
        apiCall { api.updateInviteTtl(UpdateInviteTtlRequest(ttlSeconds = ttlSeconds)) }

    // ---------------------------------------------------------- 审计日志（P10）

    /** 宿舍管理审计日志（只读，`createdAt` 倒序）；没有宿舍时返回空页。 */
    suspend fun audit(
        limit: Int = AUDIT_LIMIT,
        cursor: String? = null,
        type: String? = null,
    ): ApiResult<DormAuditListDto> =
        when (val result = apiCall { api.dormAudit(limit = limit, cursor = cursor, type = type) }) {
            is ApiResult.Success -> result
            is ApiResult.Failure -> {
                if ((result.error as? ApiError.Business)?.code == CODE_NO_DORM) {
                    ApiResult.Success(DormAuditListDto())
                } else {
                    result
                }
            }
        }

    private companion object {
        /** `docs/api.md` §1.1：2003 = 当前没有宿舍。 */
        const val CODE_NO_DORM = 2003

        /** 管理日志一页 20 条：宿舍的管理动作本来就不多，触底再拉下一页。 */
        const val AUDIT_LIMIT = 20
    }
}
