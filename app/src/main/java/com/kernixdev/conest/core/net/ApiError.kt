package com.kernixdev.conest.core.net

/**
 * 接口层统一错误模型。UI 只读 [message]，不需要关心底层是 HTTP 还是业务码。
 */
sealed interface ApiError {

    /** 可直接展示给用户的中文文案。 */
    val message: String

    /** 服务端业务错误（响应包 `code != 0`）。 */
    data class Business(val code: Int, override val message: String) : ApiError

    /** HTTP 层错误（非 2xx，或响应体不是统一响应包）。 */
    data class Http(val status: Int, override val message: String) : ApiError

    /** 连接失败 / 超时 / 断网。 */
    data object Network : ApiError {
        override val message: String = "网络不可用，请检查网络后重试"
    }

    /** 解析失败、空数据等客户端侧异常。 */
    data class Unexpected(override val message: String) : ApiError
}
