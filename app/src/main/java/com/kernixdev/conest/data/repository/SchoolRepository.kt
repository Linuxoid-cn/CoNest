package com.kernixdev.conest.data.repository

import android.content.Context
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.net.ConestApi
import com.kernixdev.conest.core.net.apiCall
import com.kernixdev.conest.core.net.dto.SchoolCatalogDto
import com.kernixdev.conest.data.local.SchoolAssetSource
import com.kernixdev.conest.data.local.SchoolCache
import com.kernixdev.conest.data.model.School
import com.kernixdev.conest.data.model.SchoolType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** 名单当前来源，UI 用来显示「内置名单 / 在线名单」。 */
data class SchoolMeta(
    val version: Int = SchoolAssetSource.BUILTIN_VERSION,
    val fromServer: Boolean = false,
    val middleCount: Int = 0,
    val universityCount: Int = 0,
)

/** 名单同步结果。 */
sealed interface SchoolSyncResult {
    data class UpToDate(val catalog: SchoolCatalogDto) : SchoolSyncResult
    data class Updated(val catalog: SchoolCatalogDto) : SchoolSyncResult
    data class Failed(val message: String) : SchoolSyncResult
}

/**
 * 学校名单仓库：**内置优先，联网可更新**。
 *
 * 读取顺序：内存 → `filesDir/schools/` 下已下载的 JSON → `assets/`（内置）。
 * 进入名单页时调一次 [syncIfNeeded]：拿 `GET /schools/catalog` 的版本与本地比较，
 * 服务端更新就下载两份全量名单落盘；失败/离线则继续用内置名单，不影响选校。
 */
class SchoolRepository(
    context: Context,
    private val api: ConestApi,
) {

    private val assets = SchoolAssetSource(context)
    private val cache = SchoolCache(context)

    private var middleCache: List<School>? = null
    private var universityCache: List<School>? = null

    private val _meta = MutableStateFlow(SchoolMeta())
    val meta: StateFlow<SchoolMeta> = _meta.asStateFlow()

    suspend fun load(type: SchoolType): Result<List<School>> = withContext(Dispatchers.IO) {
        memoryOf(type)?.let { return@withContext Result.success(it) }

        val fromCache = cache.read(type)
        val list = fromCache ?: assets.read(type).getOrElse { return@withContext Result.failure(it) }
        setMemory(type, list)
        publishMeta(fromServer = fromCache != null)
        Result.success(list)
    }

    /** 与 `GET /schools/catalog` 比对版本，必要时下载并落盘。失败不抛错，交给调用方决定是否提示。 */
    suspend fun syncIfNeeded(): SchoolSyncResult = withContext(Dispatchers.IO) {
        val localVersion = cache.readVersion() ?: SchoolAssetSource.BUILTIN_VERSION
        val catalogResult = apiCall { api.schoolCatalog() }
        val catalog = when (catalogResult) {
            is ApiResult.Success -> catalogResult.data
            is ApiResult.Failure -> return@withContext SchoolSyncResult.Failed(catalogResult.error.message)
        }
        if (catalog.version <= localVersion) {
            return@withContext SchoolSyncResult.UpToDate(catalog)
        }

        val middleResult = apiCall { api.middleSchools() }
        val universityResult = apiCall { api.universitySchools() }
        if (middleResult is ApiResult.Failure) {
            return@withContext SchoolSyncResult.Failed(middleResult.error.message)
        }
        if (universityResult is ApiResult.Failure) {
            return@withContext SchoolSyncResult.Failed(universityResult.error.message)
        }

        val middle = (middleResult as ApiResult.Success).data
        val university = (universityResult as ApiResult.Success).data
        cache.write(SchoolType.Middle, middle)
        cache.write(SchoolType.University, university)
        cache.writeVersion(catalog.version)

        // 落盘后作废内存缓存，下次 load 走新文件
        middleCache = null
        universityCache = null
        setMemory(SchoolType.Middle, middle)
        setMemory(SchoolType.University, university)
        _meta.update {
            it.copy(
                version = catalog.version,
                fromServer = true,
                middleCount = middle.size,
                universityCount = university.size,
            )
        }
        SchoolSyncResult.Updated(catalog)
    }

    private fun memoryOf(type: SchoolType): List<School>? =
        if (type == SchoolType.Middle) middleCache else universityCache

    private fun setMemory(type: SchoolType, schools: List<School>) {
        if (type == SchoolType.Middle) middleCache = schools else universityCache = schools
    }

    private fun publishMeta(fromServer: Boolean) {
        _meta.update {
            it.copy(
                version = if (fromServer) it.version else SchoolAssetSource.BUILTIN_VERSION,
                fromServer = fromServer || it.fromServer,
                middleCount = middleCache?.size ?: it.middleCount,
                universityCount = universityCache?.size ?: it.universityCount,
            )
        }
    }
}
