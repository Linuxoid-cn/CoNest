package com.kernixdev.conest.data.repository

import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.net.ConestApi
import com.kernixdev.conest.core.net.apiCall
import com.kernixdev.conest.core.net.dto.AvatarPresetDto
import com.kernixdev.conest.core.net.dto.MeDto
import com.kernixdev.conest.core.net.dto.UpdateMeRequest
import com.kernixdev.conest.core.net.dto.UploadTicketDto
import com.kernixdev.conest.core.net.dto.UploadTicketRequest

/**
 * 用户资料仓库：读资料、改昵称/头像、内置头像列表、上传票据。
 * 数据来自 Mock 还是真实后端，由 [ConestApi] 的实现决定。
 */
class MeRepository(private val api: ConestApi) {

    suspend fun currentUser(): ApiResult<MeDto> = apiCall { api.getMe() }

    /** 只传要改的字段；`null` 表示不改。 */
    suspend fun updateProfile(
        nickname: String? = null,
        avatarUrl: String? = null,
        school: String? = null,
    ): ApiResult<MeDto> = apiCall {
        api.updateMe(UpdateMeRequest(nickname = nickname, avatarUrl = avatarUrl, school = school))
    }

    suspend fun avatarPresets(): ApiResult<List<AvatarPresetDto>> =
        when (val result = apiCall { api.avatarPresets() }) {
            is ApiResult.Success -> ApiResult.Success(result.data.items)
            is ApiResult.Failure -> result
        }

    suspend fun requestUploadTicket(
        purpose: String,
        contentType: String,
        sizeBytes: Long,
    ): ApiResult<UploadTicketDto> = apiCall {
        api.requestUploadTicket(
            UploadTicketRequest(purpose = purpose, contentType = contentType, sizeBytes = sizeBytes),
        )
    }
}
