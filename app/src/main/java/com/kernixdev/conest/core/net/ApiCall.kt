package com.kernixdev.conest.core.net

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import retrofit2.HttpException
import java.io.IOException

/**
 * 所有接口调用的唯一入口：把「HTTP 异常 / 业务错误码 / 网络异常 / 解析异常」
 * 收敛成 [ApiResult]，UI 层不需要写 try-catch。
 *
 * 用法：
 * ```kotlin
 * suspend fun currentUser(): ApiResult<MeDto> = apiCall { api.getMe() }
 * ```
 */
suspend fun <T : Any> apiCall(block: suspend () -> ApiEnvelope<T>): ApiResult<T> =
    try {
        val envelope = block()
        val data = envelope.data
        when {
            !envelope.isSuccess -> ApiResult.Failure(
                ApiError.Business(
                    code = envelope.code,
                    message = envelope.message.ifBlank { "请求失败（code=${envelope.code}）" },
                ),
            )

            data == null -> ApiResult.Failure(ApiError.Unexpected("服务端没有返回数据"))

            else -> ApiResult.Success(data)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        ApiResult.Failure(e.toApiError())
    } catch (e: IOException) {
        ApiResult.Failure(ApiError.Network)
    } catch (e: SerializationException) {
        ApiResult.Failure(ApiError.Unexpected("数据解析失败：${e.message ?: "响应格式不正确"}"))
    } catch (e: Exception) {
        ApiResult.Failure(ApiError.Unexpected(e.message ?: "未知错误"))
    }

/** HTTP 错误优先取响应体里的中文 `message`，取不到再按状态码兜底。 */
private fun HttpException.toApiError(): ApiError {
    val status = code()
    val serverMessage = runCatching {
        response()?.errorBody()?.string()?.let { raw ->
            AppJson.decodeFromString(ApiEnvelope.serializer(JsonElement.serializer()), raw).message
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    val fallback = when (status) {
        400 -> "请求参数有误"
        401 -> "登录状态已失效，请重新登录"
        403 -> "没有权限执行该操作"
        404 -> "接口不存在或数据已被删除"
        409 -> "数据已被修改，请刷新后重试"
        429 -> "操作太频繁，请稍后再试"
        in 500..599 -> "服务器开小差了，请稍后重试"
        else -> "请求失败（HTTP $status）"
    }
    return ApiError.Http(status, serverMessage ?: fallback)
}
