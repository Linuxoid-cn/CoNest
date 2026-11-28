package com.kernixdev.conest.core.net

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Converter
import retrofit2.Retrofit
import java.lang.reflect.Type

/**
 * Retrofit 的 kotlinx.serialization 转换器（官方 converter 的极简等价实现）。
 *
 * 只做两件事：请求体用 [Json.encodeToString] 序列化，响应体用 [Json.decodeFromString] 反序列化；
 * 泛型（如 `ApiEnvelope<MeDto>`）交给 `serializer(Type)` 解析，因此不需要为每个 DTO 写适配器。
 */
class JsonConverterFactory(private val json: Json = AppJson) : Converter.Factory() {

    override fun responseBodyConverter(
        type: Type,
        annotations: Array<out Annotation>,
        retrofit: Retrofit,
    ): Converter<ResponseBody, *>? {
        val serializer = serializerOrNull(type) ?: return null
        return Converter<ResponseBody, Any?> { body ->
            body.use { json.decodeFromString(serializer, it.string()) }
        }
    }

    override fun requestBodyConverter(
        type: Type,
        parameterAnnotations: Array<out Annotation>,
        methodAnnotations: Array<out Annotation>,
        retrofit: Retrofit,
    ): Converter<*, RequestBody>? {
        val serializer = serializerOrNull(type) ?: return null
        return Converter<Any?, RequestBody> { value ->
            json.encodeToString(serializer, requireNotNull(value)).toRequestBody(JSON_MEDIA_TYPE)
        }
    }

    private fun serializerOrNull(type: Type): KSerializer<Any>? =
        runCatching { serializer(type) }.getOrNull()

    private companion object {
        val JSON_MEDIA_TYPE: MediaType = "application/json; charset=UTF-8".toMediaType()
    }
}
