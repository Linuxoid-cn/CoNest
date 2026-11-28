package com.kernixdev.conest.data.mock

import com.kernixdev.conest.core.net.ApiEnvelope
import com.kernixdev.conest.core.net.ConestApi
import com.kernixdev.conest.core.net.dto.MeDto
import kotlinx.coroutines.delay

/**
 * 本地 Mock 数据源：实现与真实后端完全相同的 [ConestApi] 接口。
 *
 * 约定（见 `docs/api.md`）：
 * - 邮箱验证码固定为 `123456`（[com.kernixdev.conest.core.config.AppConfig.MOCK_EMAIL_CODE]）；
 * - 每个方法模拟真实网络延迟，UI 的加载态能真实跑起来；
 * - 返回值结构与真实后端逐字段一致，切真实后端时不需要改 UI。
 */
class MockConestApi : ConestApi {

    override suspend fun getMe(): ApiEnvelope<MeDto> {
        delay(NETWORK_DELAY_MS)
        return ApiEnvelope(
            code = 0,
            message = "ok",
            data = MeDto(
                id = "u_mock_001",
                email = "kernix@conest.local",
                nickname = "Kernix",
                avatarUrl = null,
            ),
            requestId = "mock-${System.currentTimeMillis()}",
        )
    }

    private companion object {
        const val NETWORK_DELAY_MS = 350L
    }
}
