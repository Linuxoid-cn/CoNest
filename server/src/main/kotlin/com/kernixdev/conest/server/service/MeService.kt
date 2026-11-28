package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.config.ServerConfig
import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.AvatarPresetDto
import com.kernixdev.conest.server.http.AvatarPresetsDto
import com.kernixdev.conest.server.http.MeDto
import com.kernixdev.conest.server.http.UpdateMeBody
import com.kernixdev.conest.server.http.UploadTicketBody
import com.kernixdev.conest.server.http.UploadTicketDto
import com.kernixdev.conest.server.store.ProfileStore
import com.kernixdev.conest.server.store.toMeDto
import java.time.OffsetDateTime

/**
 * 个人资料（`docs/api.md` §3）。
 *
 * `school` 只是个人资料字符串（离线名单存在客户端），服务端不校验它是否在名单里。
 */
class MeService(
    private val profiles: ProfileStore,
    private val config: ServerConfig,
) {

    /** `GET /me`：以服务端用户表为准。 */
    fun me(email: String): MeDto =
        profiles.meDtoOf(email) ?: throw ApiException(ApiCodes.TOKEN_INVALID, "登录状态已失效，请重新登录")

    /**
     * `PATCH /me`：只改出现的字段；`null` / 不出现 = 不修改。
     *
     * 返回**更新后的完整资料**，客户端据此刷新本地会话，不用再拉一次。
     */
    @Synchronized
    fun patch(email: String, body: UpdateMeBody): MeDto {
        val nickname = body.nickname?.trim()
        if (nickname != null) {
            if (nickname.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "请输入昵称")
            if (nickname.length > NICKNAME_MAX) throw ApiException(ApiCodes.BAD_PARAM, "昵称最多 20 个字符")
        }

        val updated = profiles.update(email) { current ->
            current.copy(
                nickname = nickname ?: current.nickname,
                avatarUrl = body.avatarUrl?.takeIf { it.isNotBlank() } ?: current.avatarUrl,
                school = body.school?.trim()?.takeIf { it.isNotEmpty() } ?: current.school,
            )
        } ?: throw ApiException(ApiCodes.TOKEN_INVALID, "登录状态已失效，请重新登录")

        return updated.toMeDto()
    }

    /**
     * `GET /avatars/presets`（stub）：固定 4 条地址。
     *
     * 服务端不提供静态图片（本期只打通链路），客户端 P2 起就没展示它们。
     */
    fun avatarPresets(): AvatarPresetsDto {
        val base = "http://${config.host}:${config.port}/api/v1/avatars/preset"
        val items = (1..PRESET_COUNT).map { index ->
            val id = "preset_%02d".format(index)
            AvatarPresetDto(id = id, url = "$base/$index.png")
        }
        return AvatarPresetsDto(items = items)
    }

    /**
     * `POST /files/upload-ticket`（stub）：模拟 OpenList 直传票据。
     *
     * 真实接入时换成 OpenList 的 `PUT` 地址与鉴权头；客户端拿票直传后把 `fileUrl` 回填 `PATCH /me`。
     */
    fun uploadTicket(body: UploadTicketBody): UploadTicketDto {
        if (body.sizeBytes <= 0L) throw ApiException(ApiCodes.UPLOAD_TICKET_INVALID, "图片读取失败，请重新选择")
        if (body.sizeBytes > MAX_AVATAR_BYTES) {
            throw ApiException(ApiCodes.UPLOAD_TICKET_INVALID, "图片过大，请选择 5 MB 以内的图片")
        }
        val stamp = System.currentTimeMillis()
        return UploadTicketDto(
            uploadUrl = "https://openlist.example.com/api/fs/put",
            method = "PUT",
            headers = mapOf(
                "Authorization" to "Bearer mock-ticket-$stamp",
                "Content-Type" to body.contentType.ifBlank { "image/jpeg" },
            ),
            fileUrl = "https://cdn.example.com/avatar/$stamp.jpg",
            expiresAt = OffsetDateTime.now().plusMinutes(10).toString(),
        )
    }

    private companion object {
        const val NICKNAME_MAX = 20
        const val PRESET_COUNT = 4
        const val MAX_AVATAR_BYTES = 5L * 1024L * 1024L
    }
}
