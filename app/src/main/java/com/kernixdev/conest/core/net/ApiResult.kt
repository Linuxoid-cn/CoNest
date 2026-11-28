package com.kernixdev.conest.core.net

/**
 * 接口调用结果：要么拿到 `data`，要么拿到一个可直接展示的错误。
 */
sealed interface ApiResult<out T> {

    data class Success<T>(val data: T) : ApiResult<T>

    data class Failure(val error: ApiError) : ApiResult<Nothing>
}

/** 成功时取值，失败时为 null。 */
fun <T> ApiResult<T>.dataOrNull(): T? = (this as? ApiResult.Success)?.data

/** 把成功的值换一种形态，失败原样透传。 */
inline fun <T, R> ApiResult<T>.map(transform: (T) -> R): ApiResult<R> = when (this) {
    is ApiResult.Success -> ApiResult.Success(transform(data))
    is ApiResult.Failure -> this
}
