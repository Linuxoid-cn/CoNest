package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.UploadTicketBody
import com.kernixdev.conest.server.http.UploadTicketDto
import com.kernixdev.conest.server.store.FileStore
import java.time.OffsetDateTime

/**
 * 文件直传（`docs/api.md` §3.4）。
 *
 * 两步走：
 * 1. `POST /files/upload-ticket` 开票：服务端先校验「大小 ≤ 5 MB / 用途合法」，登记一条待上传记录；
 * 2. 客户端 `PUT /files/{id}` 把原始字节发上来（`application/octet-stream`，不用 multipart）。
 *
 * 读回用 `GET /files/{id}?sig=<hmac>`：这个 URL 可以直接塞进 `<img src>` 或 Coil，
 * 不需要再带 `Authorization` 头（头像、收款码、凭据图片都靠它）。
 */
class FileService(private val files: FileStore) {

    /** 开票。`purpose` 只是记录用途（`avatar` / `pay_qr` / `expense_attachment`），不校验白名单。 */
    fun ticket(ownerEmail: String, body: UploadTicketBody): UploadTicketDto =
        describe(
            files.issueTicket(
                ownerEmail = ownerEmail,
                name = body.name,
                mime = body.contentType,
                sizeBytes = body.sizeBytes,
                purpose = body.purpose,
            ),
        )

    /** 收字节：返回更新后的记录（含真实大小）。 */
    fun put(ownerEmail: String, id: String, bytes: ByteArray): UploadTicketDto =
        describe(files.putBytes(id, ownerEmail, bytes))

    /** 把一条记录描述成客户端用的票据（上传地址 + 可显示的签名地址）。 */
    fun describe(record: com.kernixdev.conest.server.store.StoredFile): UploadTicketDto = UploadTicketDto(
        fileId = record.id,
        uploadUrl = "/api/v1/files/${record.id}",
        method = "PUT",
        headers = mapOf("Content-Type" to "application/octet-stream"),
        // 上传完成后同一个路径带签名就能显示
        fileUrl = files.publicPath(record.id),
        maxBytes = FileStore.MAX_BYTES,
        expiresAt = OffsetDateTime.now().plusMinutes(TICKET_TTL_MINUTES).toString(),
    )

    /** 读回（`sig` 必须先校验过；由路由层处理 401/404）。 */
    fun read(id: String): ByteArray? = files.bytesOf(id)

    /** 校验读回签名（`GET /files/{id}?sig=` 用）。 */
    fun verifySignature(id: String, sig: String?): Boolean = files.verifyEncodedSignature(id, sig)

    fun meta(id: String) = files.find(id)

    companion object {
        /** 票据有效期：10 分钟（客户端拿到票立刻 PUT，够用）。 */
        const val TICKET_TTL_MINUTES = 10L

        /** 文件名不合法时给个兜底。 */
        const val DEFAULT_NAME = "文件"
    }
}
