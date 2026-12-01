package com.kernixdev.conest.core.net.dto

import kotlinx.serialization.Serializable

/**
 * 一个客户端版本（服务端 `app_releases.json` 的一项，P18）。
 *
 * `downloadUrl` 由服务端补成绝对地址：可能是后台上传的 APK（`/api/v1/app/download/<id>.apk`），
 * 也可能是管理员填的 GitHub Release / CDN 直链 —— 客户端不关心区别，直接交给浏览器下载。
 */
@Serializable
data class AppReleaseInfoDto(
    val id: String = "",
    val versionName: String = "",
    val versionCode: Int = 0,
    val channel: String = "stable",
    val notesZh: String = "",
    val notesEn: String = "",
    val downloadUrl: String = "",
    val sizeBytes: Long = 0L,
    val sha256: String = "",
    val forceUpdate: Boolean = false,
    val publishedAt: String = "",
)

/**
 * `GET /app/update` 的响应（公开接口，登录前后都能查）。
 *
 * - `enabled=false`：服务端关掉了更新检查，客户端静默跳过；
 * - `latest=null`：这个通道还没有任何版本；
 * - `minSupportedVersionCode`：低于它的版本一律视为「必须更新」（服务端下发的强制下限）。
 */
@Serializable
data class AppUpdateDto(
    val enabled: Boolean = false,
    val channel: String = "stable",
    val latest: AppReleaseInfoDto? = null,
    val minSupportedVersionCode: Int = 0,
    val checkedAt: String = "",
)
