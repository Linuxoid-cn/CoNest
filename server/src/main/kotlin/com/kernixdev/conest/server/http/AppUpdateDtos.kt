package com.kernixdev.conest.server.http

import kotlinx.serialization.Serializable

// ════════════════════════════════════════════════════════════════════════
// P18：客户端更新（客户端 `GET /app/update` + 后台「客户端更新」页）
// ════════════════════════════════════════════════════════════════════════

/** 客户端看到的一个版本（`downloadUrl` 已经是可直接下载的绝对地址）。 */
@Serializable
data class AppUpdateReleaseDto(
    val id: String,
    val versionName: String,
    val versionCode: Int,
    val channel: String,
    val notesZh: String = "",
    val notesEn: String = "",
    val downloadUrl: String = "",
    val sizeBytes: Long = 0L,
    val sha256: String = "",
    val forceUpdate: Boolean = false,
    val publishedAt: String = "",
)

/**
 * `GET /api/v1/app/update?channel=stable&versionCode=1` 的响应（**公开**，不需要令牌）。
 *
 * 客户端自己比 `latest.versionCode > 本机 versionCode`；`minSupportedVersionCode`
 * 是服务端给的「再低就必须更新」的下限（比 `forceUpdate` 更硬）。
 */
@Serializable
data class AppUpdateResponseDto(
    val enabled: Boolean,
    val channel: String,
    val latest: AppUpdateReleaseDto? = null,
    val minSupportedVersionCode: Int = 0,
    val checkedAt: String = "",
)

/** 后台看到的完整状态（设置 + 版本列表 + GitHub 构建能力）。 */
@Serializable
data class AdminAppStateDto(
    val enabled: Boolean = true,
    val endpointUrl: String = "",
    val minSupportedVersionCode: Int = 0,
    val lastBuildAt: String = "",
    val lastBuildRef: String = "",
    /** 本服务端地址（前台上传的 APK 从这儿下载）。 */
    val serverOrigin: String = "",
    /** `endpointUrl` 为空时实际用的下载前缀（展示用）。 */
    val effectiveEndpoint: String = "",
    /** 配置了 repo + token 才能触发构建。 */
    val githubReady: Boolean = false,
    val githubRepo: String = "",
    val githubWorkflow: String = "",
    val githubRef: String = "",
    val releases: List<AppReleaseAdminDto> = emptyList(),
)

/** 后台列表里的一行。 */
@Serializable
data class AppReleaseAdminDto(
    val id: String,
    val versionName: String,
    val versionCode: Int,
    val channel: String,
    val notesZh: String = "",
    val notesEn: String = "",
    /** 外部链接（管理员填的 GitHub Release / CDN）。 */
    val externalUrl: String = "",
    /** 最终给客户端的地址（外部链接或本机 APK）。 */
    val downloadUrl: String = "",
    val hasApk: Boolean = false,
    val apkBytes: Long = 0L,
    val sha256: String = "",
    val forceUpdate: Boolean = false,
    val published: Boolean = false,
    val createdAt: String = "",
    val publishedAt: String = "",
)

/** `POST /admin/app/releases` — 手工登记一个版本（可以先登记，再单独传 APK）。 */
@Serializable
data class AppReleaseCreateBody(
    val versionName: String,
    val versionCode: Int,
    val channel: String = "stable",
    val notesZh: String = "",
    val notesEn: String = "",
    val downloadUrl: String = "",
    val forceUpdate: Boolean = false,
    val published: Boolean = true,
)

/** `PATCH /admin/app/releases/{id}` — 只改传了的字段（`null` = 不改）。 */
@Serializable
data class AppReleasePatchBody(
    val versionName: String? = null,
    val versionCode: Int? = null,
    val channel: String? = null,
    val notesZh: String? = null,
    val notesEn: String? = null,
    val downloadUrl: String? = null,
    val forceUpdate: Boolean? = null,
    val published: Boolean? = null,
)

/** `PATCH /admin/app/settings` — 总开关 / 下载入口 / 最低支持版本。 */
@Serializable
data class AppUpdateSettingsBody(
    val enabled: Boolean? = null,
    val endpointUrl: String? = null,
    val minSupportedVersionCode: Int? = null,
)

/** `POST /admin/app/build` — 触发一次 GitHub Actions 构建（可覆盖版本 / 包名 / 应用名 / 图标）。 */
@Serializable
data class AppBuildBody(
    val ref: String? = null,
    val versionName: String? = null,
    /** 构建时覆盖 `app/build.gradle.kts` 的 versionCode（空 = 用仓库里的）。 */
    val versionCode: Int? = null,
    /** 构建时覆盖 applicationId（例如 `com.kernixdev.conest.beta`）。 */
    val applicationId: String? = null,
    /** 构建时覆盖应用名（三套语言资源都改）。 */
    val appName: String? = null,
    /** 应用图标：http(s) 直链或 `data:image/png;base64,…`。 */
    val iconUrl: String? = null,
    val channel: String? = null,
    /** 构建完是否顺手创建 GitHub Release 并挂 APK（默认 false：只出 artifact）。 */
    val publishRelease: Boolean = false,
)

/** 触发结果 + 最近几次构建（GitHub 那边的运行记录）。 */
@Serializable
data class AppBuildResultDto(
    val ok: Boolean,
    val message: String,
    val runUrl: String = "",
    val ref: String = "",
)

@Serializable
data class AppBuildRunDto(
    val id: Long = 0,
    val name: String = "",
    val status: String = "",
    val conclusion: String = "",
    val createdAt: String = "",
    val url: String = "",
    val branch: String = "",
)

@Serializable
data class AppBuildListDto(
    /** false = 没配置 GitHub（repo / token），页面上只提示怎么配。 */
    val configured: Boolean = false,
    val message: String = "",
    val runs: List<AppBuildRunDto> = emptyList(),
)
