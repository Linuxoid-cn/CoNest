package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.ApiJson
import com.kernixdev.conest.server.http.SchoolCatalogDto
import kotlinx.serialization.json.JsonArray
import java.time.OffsetDateTime

/**
 * 学校名单（`docs/api.md` §3 / §8.4）。
 *
 * 数据不复制一份进仓库：`server/build.gradle.kts` 把 `app/src/main/assets` 加进了 resources 源集，
 * 所以 classpath 根上就有 `/schools_middle.json`（25 862 条）与 `/universities.json`（3 308 条）。
 *
 * 响应里的 `data` 直接是**原始数组**（与 assets 同结构：`name / province / city / initial`），
 * 客户端按 `School[]` 反序列化，服务端不重排、不改字段，只做解析与计数。
 */
class SchoolService {

    /** 首次解析时间 == 名单快照时间，作为 `catalog.updatedAt`（服务端没有文件 mtime 可用）。 */
    private val loadedAt: String = OffsetDateTime.now().toString()

    private val cache = mutableMapOf<String, JsonArray>()

    fun catalog(): SchoolCatalogDto = SchoolCatalogDto(
        // 比客户端内置的版本 1 新：客户端会真实走一遍「下载 → 落盘 → 读缓存」
        version = CATALOG_VERSION,
        middleCount = array(MIDDLE_FILE).size,
        universityCount = array(UNIVERSITY_FILE).size,
        updatedAt = loadedAt,
    )

    fun middle(): JsonArray = array(MIDDLE_FILE)

    fun university(): JsonArray = array(UNIVERSITY_FILE)

    @Synchronized
    private fun array(fileName: String): JsonArray = cache.getOrPut(fileName) {
        val text = javaClass.getResourceAsStream("/$fileName")
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() }
            ?: throw ApiException(
                ApiCodes.INTERNAL,
                "学校名单读取失败：classpath:/$fileName 不存在（检查 server/build.gradle.kts 的 resources srcDir）",
            )
        val element = runCatching { ApiJson.json.parseToJsonElement(text) }.getOrNull()
            ?: throw ApiException(ApiCodes.INTERNAL, "学校名单格式不正确：$fileName")
        element as? JsonArray
            ?: throw ApiException(ApiCodes.INTERNAL, "学校名单应为 JSON 数组：$fileName")
    }

    private companion object {
        const val MIDDLE_FILE = "schools_middle.json"
        const val UNIVERSITY_FILE = "universities.json"

        /** 与 Mock 保持一致（客户端内置版本视为 1）。 */
        const val CATALOG_VERSION = 2
    }
}
