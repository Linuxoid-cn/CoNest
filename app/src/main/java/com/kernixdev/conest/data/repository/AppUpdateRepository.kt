package com.kernixdev.conest.data.repository

import com.kernixdev.conest.core.i18n.AppLanguage
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.net.ConestApi
import com.kernixdev.conest.core.net.apiCall
import com.kernixdev.conest.core.net.dto.AppUpdateDto

/**
 * 一个可展示的「有新版本」信息（DTO → 当前语言下的纯文本）。
 *
 * 只保留 UI 真正要用的字段：版本号、说明（已按语言选好）、下载地址、体积、是否强制。
 */
data class AppUpdateInfo(
    val enabled: Boolean = false,
    val channel: String = "stable",
    val latestVersionName: String = "",
    val latestVersionCode: Int = 0,
    val notes: String = "",
    val downloadUrl: String = "",
    val sizeBytes: Long = 0L,
    val forceUpdate: Boolean = false,
    val minSupportedVersionCode: Int = 0,
    val publishedAt: String = "",
) {
    /** 比当前安装的版本新吗（按 `versionCode` 比较，不看名字）。 */
    fun isNewerThan(currentVersionCode: Int): Boolean = latestVersionCode > currentVersionCode

    /** 强制更新：发布时勾了强制，或当前版本低于服务端给的下限。 */
    fun forcesUpdate(currentVersionCode: Int): Boolean =
        forceUpdate || (minSupportedVersionCode > 0 && currentVersionCode < minSupportedVersionCode)
}

/**
 * 客户端更新检查（P18）：`GET /app/update?channel=&versionCode=`。
 *
 * 这个接口不需要登录令牌：更新提示要在登录页之前就能弹出来，坏掉的服务端地址也不该把用户卡住。
 */
class AppUpdateRepository(private val api: ConestApi) {

    suspend fun check(
        channel: String,
        currentVersionCode: Int,
        language: AppLanguage = AppLanguage.DEFAULT,
    ): ApiResult<AppUpdateInfo> = when (
        val result = apiCall { api.appUpdate(channel = channel, versionCode = currentVersionCode) }
    ) {
        is ApiResult.Success -> ApiResult.Success(result.data.toInfo(language))
        is ApiResult.Failure -> result
    }
}

/** DTO → [AppUpdateInfo]：说明按语言挑一份，缺英文说明时回落到中文（服务端只填了一种也能显示）。 */
fun AppUpdateDto.toInfo(language: AppLanguage): AppUpdateInfo {
    val release = latest
    val localizedNotes = when {
        release == null -> ""
        language == AppLanguage.English -> release.notesEn.ifBlank { release.notesZh }
        else -> release.notesZh.ifBlank { release.notesEn }
    }
    return AppUpdateInfo(
        enabled = enabled,
        channel = channel,
        latestVersionName = release?.versionName.orEmpty(),
        latestVersionCode = release?.versionCode ?: 0,
        notes = localizedNotes,
        downloadUrl = release?.downloadUrl.orEmpty(),
        sizeBytes = release?.sizeBytes ?: 0L,
        forceUpdate = release?.forceUpdate ?: false,
        minSupportedVersionCode = minSupportedVersionCode,
        publishedAt = release?.publishedAt.orEmpty(),
    )
}
