package com.kernixdev.conest.data.repository

import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.net.ConestApi
import com.kernixdev.conest.core.net.apiCall
import com.kernixdev.conest.core.net.dto.MeDto

/**
 * 用户资料仓库：唯一职责是把接口层的异常收敛成 [ApiResult]。
 * 数据来自 Mock 还是真实后端，由 [ConestApi] 的实现决定。
 */
class MeRepository(private val api: ConestApi) {

    suspend fun currentUser(): ApiResult<MeDto> = apiCall { api.getMe() }
}
