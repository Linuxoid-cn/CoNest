package com.kernixdev.conest.core.net

import kotlinx.serialization.Serializable

/**
 * 统一响应包（见 `docs/api.md` §2）：
 *
 * ```json
 * { "code": 0, "message": "ok", "data": {}, "requestId": "..." }
 * ```
 *
 * `code == 0` 表示成功；非 0 时 [message] 是可直接展示的中文文案。
 */
@Serializable
data class ApiEnvelope<T>(
    val code: Int = 0,
    val message: String = "",
    val data: T? = null,
    val requestId: String? = null,
) {
    val isSuccess: Boolean get() = code == 0
}
