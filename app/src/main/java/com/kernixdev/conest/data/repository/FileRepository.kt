package com.kernixdev.conest.data.repository

import com.kernixdev.conest.core.net.ApiError
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.net.ConestApi
import com.kernixdev.conest.core.net.apiCall
import com.kernixdev.conest.core.net.dto.UploadTicketDto
import com.kernixdev.conest.core.net.dto.UploadTicketRequest
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 文件直传仓库（P15）：**开票 → PUT 字节** 两步，单文件上限 5 MB（服务端与客户端都拦）。
 *
 * 用途三种：`avatar`（头像）/ `pay_qr`（收款码）/ `expense_attachment`（支付凭据）。
 * 上传完成后返回的 `fileUrl` 是**带签名的相对路径**，可以直接交给 Coil 显示，
 * 不需要额外带 `Authorization` 头 —— 这也是 `<img>` 能显示的原因。
 */
class FileRepository(private val api: ConestApi) {

    /**
     * 上传一段字节。
     *
     * @param bytes 文件本体（调用方保证 ≤ [MAX_BYTES]，这里再兜一次底）
     * @param name 原始文件名（只用于展示与 MIME 兜底）
     * @param mime 由调用方按扩展名推断好（`image/jpeg` / `application/pdf` …）
     * @param purpose `avatar` / `pay_qr` / `expense_attachment`
     */
    suspend fun upload(
        bytes: ByteArray,
        name: String,
        mime: String,
        purpose: String,
    ): ApiResult<UploadTicketDto> {
        if (bytes.isEmpty()) {
            return ApiResult.Failure(
                ApiError.Unexpected("文件是空的，请重新选择"),
            )
        }
        if (bytes.size > MAX_BYTES) {
            return ApiResult.Failure(
                ApiError.Unexpected("文件不能超过 5 MB（当前 ${formatSize(bytes.size.toLong())}）"),
            )
        }
        val ticket = when (
            val result = apiCall {
                api.requestUploadTicket(
                    UploadTicketRequest(
                        purpose = purpose,
                        contentType = mime,
                        sizeBytes = bytes.size.toLong(),
                        name = name,
                    ),
                )
            }
        ) {
            is ApiResult.Success -> result.data
            is ApiResult.Failure -> return result
        }
        if (ticket.fileId.isBlank()) {
            return ApiResult.Failure(
                ApiError.Unexpected("服务端没有返回文件 id，请稍后重试"),
            )
        }
        val body = bytes.toRequestBody("application/octet-stream".toMediaTypeOrNull())
        return apiCall { api.uploadFile(ticket.fileId, body) }
    }

    companion object {
        /** 与 `docs/api.md` §3.4 一致：单文件 5 MB。 */
        const val MAX_BYTES: Long = 5L * 1024L * 1024L

        /** 从文件名推断 MIME（上传前用；服务端还会再兜一次）。 */
        fun mimeOf(name: String, fallback: String = "application/octet-stream"): String =
            when (name.substringAfterLast('.', "").lowercase()) {
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "webp" -> "image/webp"
                "heic" -> "image/heic"
                "gif" -> "image/gif"
                "pdf" -> "application/pdf"
                "txt" -> "text/plain"
                else -> fallback
            }

        fun formatSize(bytes: Long): String = when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
            else -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
        }
    }
}
