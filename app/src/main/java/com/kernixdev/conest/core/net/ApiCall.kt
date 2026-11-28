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
    runCatchingApi {
        val envelope = block()
        val data = envelope.data
        when {
            !envelope.isSuccess -> throw BusinessFailure(envelope)
            data == null -> throw UnexpectedFailure("服务端没有返回数据")
            else -> data
        }
    }

/**
 * 只关心「成功/失败」、不关心 `data` 的调用（例如登出，服务端返回 `data: null`）。
 */
suspend fun apiCallUnit(block: suspend () -> ApiEnvelope<*>): ApiResult<Unit> =
    runCatchingApi {
        val envelope = block()
        if (!envelope.isSuccess) throw BusinessFailure(envelope)
        Unit
    }

/** 内部异常：把业务错误码包装成异常，交给 [runCatchingApi] 统一收敛。 */
private class BusinessFailure(payload: ApiEnvelope<*>) : Exception(payload.message) {
    val code: Int = payload.code
    val serverMessage: String = payload.message
}

private class UnexpectedFailure(message: String) : Exception(message)

private suspend fun <T : Any> runCatchingApi(block: suspend () -> T): ApiResult<T> =
    try {
        ApiResult.Success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: BusinessFailure) {
        ApiResult.Failure(
            ApiError.Business(
                code = e.code,
                message = e.serverMessage.ifBlank { "请求失败（code=${e.code}）" },
            ),
        )
    } catch (e: UnexpectedFailure) {
        ApiResult.Failure(ApiError.Unexpected(e.message ?: "未知错误"))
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
