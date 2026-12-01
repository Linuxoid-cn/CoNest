package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.http.AdminAppStateDto
import com.kernixdev.conest.server.http.AppBuildBody
import com.kernixdev.conest.server.http.AppBuildListDto
import com.kernixdev.conest.server.http.AppBuildResultDto
import com.kernixdev.conest.server.http.AppReleaseAdminDto
import com.kernixdev.conest.server.http.AppReleaseCreateBody
import com.kernixdev.conest.server.http.AppReleasePatchBody
import com.kernixdev.conest.server.http.AppUpdateReleaseDto
import com.kernixdev.conest.server.http.AppUpdateResponseDto
import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.store.AppReleaseStore
import com.kernixdev.conest.server.store.StoredAppRelease
import java.time.OffsetDateTime

/**
 * 客户端更新（P18）：把「设置 + 版本列表」翻译成客户端/后台各自要的形状。
 *
 * 下载地址的解析是这个类唯一有点绕的地方，规则只有三条：
 * 1. 管理员填了外部链接（GitHub Release / CDN）→ 原样用；以 `/` 开头则补上本机 origin；
 * 2. 没填但上传了 APK → `<endpointUrl 或 本机 origin>/api/v1/app/download/<id>.apk`；
 * 3. 都没有 → 空串（客户端只看得到版本号，没有可点的下载按钮）。
 */
class AppReleaseAppService(
    private val store: AppReleaseStore,
    private val github: GitHubActionsClient,
    private val githubRepo: String,
    private val githubWorkflow: String,
    private val githubRef: String,
) {

    // ------------------------------------------------------------------ 客户端

    /** `GET /app/update`：给客户端判断要不要弹更新。 */
    fun update(channel: String, clientVersionCode: Int, origin: String): AppUpdateResponseDto {
        val settings = store.settings()
        val latest = store.latestFor(channel)
        return AppUpdateResponseDto(
            enabled = settings.enabled,
            channel = AppReleaseStore.normalizeChannelName(channel),
            latest = latest?.toClientDto(origin),
            minSupportedVersionCode = settings.minSupportedVersionCode,
            checkedAt = OffsetDateTime.now().toString(),
        )
    }

    /** APK 本体（公开下载；不存在的返回 null → 404）。 */
    fun apk(id: String): ByteArray? = store.apkBytes(id)

    // ------------------------------------------------------------------ 后台

    fun state(origin: String): AdminAppStateDto {
        val settings = store.settings()
        return AdminAppStateDto(
            enabled = settings.enabled,
            endpointUrl = settings.endpointUrl,
            minSupportedVersionCode = settings.minSupportedVersionCode,
            lastBuildAt = settings.lastBuildAt,
            lastBuildRef = settings.lastBuildRef,
            serverOrigin = origin,
            effectiveEndpoint = if (settings.endpointUrl.isBlank()) origin else settings.endpointUrl,
            githubReady = github.configured,
            githubRepo = githubRepo,
            githubWorkflow = githubWorkflow,
            githubRef = githubRef,
            releases = store.all().map { it.toAdminDto(origin) },
        )
    }

    fun saveSettings(
        enabled: Boolean?,
        endpointUrl: String?,
        minSupportedVersionCode: Int?,
        origin: String,
    ): AdminAppStateDto {
        store.saveSettings(enabled, endpointUrl, minSupportedVersionCode)
        return state(origin)
    }

    fun create(body: AppReleaseCreateBody, origin: String): AppReleaseAdminDto =
        store.add(
            versionName = body.versionName,
            versionCode = body.versionCode,
            channel = body.channel,
            notesZh = body.notesZh,
            notesEn = body.notesEn,
            downloadUrl = body.downloadUrl,
            forceUpdate = body.forceUpdate,
            published = body.published,
        ).toAdminDto(origin)

    fun patch(id: String, body: AppReleasePatchBody, origin: String): AppReleaseAdminDto {
        val updated = store.update(
            id = id,
            versionName = body.versionName,
            versionCode = body.versionCode,
            channel = body.channel,
            notesZh = body.notesZh,
            notesEn = body.notesEn,
            downloadUrl = body.downloadUrl,
            forceUpdate = body.forceUpdate,
            published = body.published,
        ) ?: throw ApiException(ApiCodes.NOT_FOUND, "版本不存在", status = 404)
        return updated.toAdminDto(origin)
    }

    fun delete(id: String) {
        if (!store.delete(id)) throw ApiException(ApiCodes.NOT_FOUND, "版本不存在", status = 404)
    }

    fun putApk(id: String, bytes: ByteArray, origin: String): AppReleaseAdminDto =
        store.putApk(id, bytes).toAdminDto(origin)

    /**
     * 触发 GitHub 构建（P18.1：除了版本名，还能覆盖版本号 / 包名 / 应用名 / 图标）。
     *
     * 只把填了的字段传给 workflow：GitHub 会对**未声明**的 input 报 422，
     * 所以这里先过滤空值，剩下的交给 `.github/workflows/android-release.yml` 的默认值。
     */
    fun build(body: AppBuildBody, origin: String): AppBuildResultDto {
        val inputs = linkedMapOf(
            "version_name" to body.versionName.orEmpty(),
            "version_code" to (body.versionCode?.takeIf { it > 0 }?.toString() ?: ""),
            "application_id" to body.applicationId.orEmpty(),
            "app_name" to body.appName.orEmpty(),
            "icon_url" to body.iconUrl.orEmpty(),
            "channel" to AppReleaseStore.normalizeChannelName(body.channel),
            "publish_release" to body.publishRelease.toString(),
        )
        val result = github.dispatch(
            ref = body.ref.orEmpty().ifBlank { githubRef },
            inputs = inputs,
        )
        if (result.ok) store.recordBuild(result.ref)
        return result
    }

    fun builds(): AppBuildListDto = github.runs()

    // ------------------------------------------------------------------ 内部

    private fun resolveDownloadUrl(release: StoredAppRelease, origin: String): String {
        val external = release.downloadUrl.trim()
        if (external.isNotEmpty()) {
            return if (external.startsWith("/")) origin.trimEnd('/') + external else external
        }
        if (release.apkFile.isBlank()) return ""
        val base = store.settings().endpointUrl.trim().ifBlank { origin }
        return base.trimEnd('/') + "/api/v1/app/download/${release.id}.apk"
    }

    private fun StoredAppRelease.toClientDto(origin: String): AppUpdateReleaseDto = AppUpdateReleaseDto(
        id = id,
        versionName = versionName,
        versionCode = versionCode,
        channel = channel,
        notesZh = notesZh,
        notesEn = notesEn,
        downloadUrl = resolveDownloadUrl(this, origin),
        sizeBytes = apkBytes,
        sha256 = sha256,
        forceUpdate = forceUpdate,
        publishedAt = publishedAt,
    )

    private fun StoredAppRelease.toAdminDto(origin: String): AppReleaseAdminDto = AppReleaseAdminDto(
        id = id,
        versionName = versionName,
        versionCode = versionCode,
        channel = channel,
        notesZh = notesZh,
        notesEn = notesEn,
        externalUrl = downloadUrl,
        downloadUrl = resolveDownloadUrl(this, origin),
        hasApk = apkFile.isNotBlank(),
        apkBytes = apkBytes,
        sha256 = sha256,
        forceUpdate = forceUpdate,
        published = published,
        createdAt = createdAt,
        publishedAt = publishedAt,
    )
}
