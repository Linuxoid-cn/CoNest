package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.AvatarPresetDto
import com.kernixdev.conest.server.http.AvatarPresetsDto
import com.kernixdev.conest.server.http.MeDto
import com.kernixdev.conest.server.http.PayQrBody
import com.kernixdev.conest.server.http.UpdateMeBody
import com.kernixdev.conest.server.image.AvatarPresets
import com.kernixdev.conest.server.store.AvatarLibraryStore
import com.kernixdev.conest.server.store.FileStore
import com.kernixdev.conest.server.store.ProfileStore
import com.kernixdev.conest.server.store.toMeDto

/**
 * 个人资料（`docs/api.md` §3）。
 *
 * `school` 只是个人资料字符串（离线名单存在客户端），服务端不校验它是否在名单里。
 *
 * P15 起这里还负责两件事：
 * - **内置头像**：`GET /avatars/presets` 返回 8 张服务端真实渲染的 PNG（[AvatarPresets]），
 *   不再是一串打不开的占位地址；URL 是相对路径，客户端拼上自己的 baseUrl 即可。
 * - **收款码**：`PUT /me/pay-qr` 把一张已上传的图片挂到「我的资料」上，
 *   宿舍成员列表会带出 `payQrUrl`，别人还钱时直接扫码。
 */
class MeService(
    private val profiles: ProfileStore,
    private val files: FileStore,
    private val avatars: AvatarLibraryStore,
) {

    /** `GET /me`：以服务端用户表为准。 */
    fun me(email: String): MeDto =
        profiles.meDtoOf(email) ?: throw ApiException(ApiCodes.TOKEN_INVALID, "登录状态已失效，请重新登录")

    /**
     * `PATCH /me`：只改出现的字段；`null` / 不出现 = 不修改。
     *
     * 返回**更新后的完整资料**，客户端据此刷新本地会话，不用再拉一次。
     * `avatarUrl` 允许相对路径（内置头像）与 `https://` 两种形式。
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
     * `PUT /me/pay-qr`：设置 / 清除我的收款码。
     *
     * 只认**自己上传、且已经上传完成**的图片；传空 `fileId` = 清除。
     * 存的是带签名的相对路径（`/api/v1/files/xxx?sig=...`），换域名不用改历史数据。
     */
    @Synchronized
    fun setPayQr(email: String, body: PayQrBody): MeDto {
        val fileId = body.fileId.trim()
        if (fileId.isEmpty()) {
            val cleared = profiles.setPayQr(email, null)
                ?: throw ApiException(ApiCodes.TOKEN_INVALID, "登录状态已失效，请重新登录")
            return cleared.toMeDto()
        }
        val file = files.find(fileId) ?: throw ApiException(ApiCodes.BAD_PARAM, "图片不存在或票据已过期")
        if (!file.uploaded) throw ApiException(ApiCodes.BAD_PARAM, "图片还没上传完成")
        if (!file.ownerEmail.equals(email.trim(), ignoreCase = true)) {
            throw ApiException(ApiCodes.FORBIDDEN, "只能用自己的收款码")
        }
        if (!FileStore.isImage(file.mime)) throw ApiException(ApiCodes.BAD_PARAM, "收款码必须是图片")
        if (file.sizeBytes > FileStore.MAX_BYTES) {
            throw ApiException(ApiCodes.FILE_TOO_LARGE, "图片不能超过 5 MB")
        }
        val updated = profiles.setPayQr(email, files.publicPath(file.id))
            ?: throw ApiException(ApiCodes.TOKEN_INVALID, "登录状态已失效，请重新登录")
        return updated.toMeDto()
    }

    /**
     * `GET /avatars/presets`：内置 8 张 + **后台自己上传并启用的**（P16 的「默认头像下发」）。
     *
     * 客户端每次打开「预设头像」都会拉一次，所以后台点「下发」后立刻生效（不用重启、不用改客户端）。
     */
    fun avatarPresets(): AvatarPresetsDto {
        val builtin = AvatarPresets.all.map { preset ->
            AvatarPresetDto(
                id = preset.id,
                url = "/api/v1/avatars/preset/${preset.index}.png",
                name = preset.name,
            )
        }
        val uploaded = avatars.enabled().map { item ->
            AvatarPresetDto(id = item.id, url = avatars.publicPath(item), name = item.name)
        }
        return AvatarPresetsDto(items = builtin + uploaded)
    }

    private companion object {
        const val NICKNAME_MAX = 20
    }
}
