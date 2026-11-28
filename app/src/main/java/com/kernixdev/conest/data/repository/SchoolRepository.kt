package com.kernixdev.conest.data.repository

import android.content.Context
import com.kernixdev.conest.core.net.AppJson
import com.kernixdev.conest.data.model.School
import com.kernixdev.conest.data.model.SchoolType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

/**
 * 离线学校名单仓库。
 *
 * 数据由 `tools/build_school_data.py` 生成到 `assets/`：
 * - `universities.json`（3 308 所高校）
 * - `schools_middle.json`（25 862 所中学）
 *
 * 名单是只读静态资源，首次读取后常驻内存（约 5–10 MB），避免搜索时反复解析。
 */
class SchoolRepository(private val context: Context) {

    private var middleCache: List<School>? = null
    private var universityCache: List<School>? = null

    suspend fun load(type: SchoolType): Result<List<School>> = withContext(Dispatchers.IO) {
        runCatching {
            when (type) {
                SchoolType.Middle -> middleCache ?: read(type).also { middleCache = it }
                SchoolType.University -> universityCache ?: read(type).also { universityCache = it }
            }
        }
    }

    private fun read(type: SchoolType): List<School> {
        val text = context.assets.open(type.assetFile).bufferedReader().use { it.readText() }
        return AppJson.decodeFromString(ListSerializer(School.serializer()), text)
    }
}
