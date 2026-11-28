package com.kernixdev.conest.data.local

import android.content.Context
import com.kernixdev.conest.core.net.AppJson
import com.kernixdev.conest.data.model.School
import com.kernixdev.conest.data.model.SchoolType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/**
 * 内置名单读取（`assets/`）。由 `tools/build_school_data.py` 生成。
 *
 * 单独拆出来是因为 Mock 数据源也要用它——服务端「下发名单」在 Mock 阶段就是回吐内置数据。
 */
class SchoolAssetSource(private val context: Context) {

    suspend fun read(type: SchoolType): Result<List<School>> = withContext(Dispatchers.IO) {
        runCatching {
            val text = context.assets.open(type.assetFile).bufferedReader().use { it.readText() }
            AppJson.decodeFromString(ListSerializer(School.serializer()), text)
        }
    }

    /** 内置名单的「版本」，与 `GET /schools/catalog` 的 version 比较。 */
    companion object {
        const val BUILTIN_VERSION = 1
    }
}

/** 下载后落盘的名单缓存目录（`filesDir/schools/`）。 */
class SchoolCache(private val context: Context) {

    private val dir: File get() = File(context.filesDir, "schools").apply { mkdirs() }

    fun fileOf(type: SchoolType): File = File(dir, type.name.lowercase() + ".json")

    fun metaFile(): File = File(dir, "meta.json")

    suspend fun read(type: SchoolType): List<School>? = withContext(Dispatchers.IO) {
        runCatching {
            val file = fileOf(type)
            if (!file.isFile) return@runCatching null
            AppJson.decodeFromString(ListSerializer(School.serializer()), file.readText())
        }.getOrNull()
    }

    suspend fun write(type: SchoolType, schools: List<School>) = withContext(Dispatchers.IO) {
        runCatching {
            fileOf(type).writeText(AppJson.encodeToString(ListSerializer(School.serializer()), schools))
        }
    }

    suspend fun readVersion(): Int? = withContext(Dispatchers.IO) {
        runCatching { metaFile().takeIf { it.isFile }?.readText()?.trim()?.toInt() }.getOrNull()
    }

    suspend fun writeVersion(version: Int) = withContext(Dispatchers.IO) {
        runCatching { metaFile().writeText(version.toString()) }
    }
}
