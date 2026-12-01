package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.ApiJson
import com.kernixdev.conest.server.http.SchoolCatalogDto
import com.kernixdev.conest.server.http.SchoolEntryDto
import com.kernixdev.conest.server.http.SchoolPageDto
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.OffsetDateTime

/**
 * 学校名单（`docs/api.md` §3 / §8.4）。
 *
 * 数据不复制一份进仓库：`server/build.gradle.kts` 把 `app/src/main/assets` 加进了 resources 源集，
 * 所以 classpath 根上就有 `/schools_middle.json`（25 862 条）与 `/universities.json`（3 308 条）。
 *
 * 响应里的 `data` 直接是**原始数组**（与 assets 同结构：`name / province / city / initial`），
 * 客户端按 `School[]` 反序列化，服务端不重排、不改字段，只做解析与计数。
 *
 * 管理后台要「把学校名列出来」，但 2.6 万条一次性吐给浏览器太重，所以另有
 * [page]：按类型 + 关键字（校名 / 省份 / 城市）过滤后分页，单页最多 [MAX_PAGE_SIZE] 条。
 */
class SchoolService {

    /** 首次解析时间 == 名单快照时间，作为 `catalog.updatedAt`（服务端没有文件 mtime 可用）。 */
    private val loadedAt: String = OffsetDateTime.now().toString()

    private val cache = mutableMapOf<String, JsonArray>()

    /** `name / province / city / initial` 摊平后的索引：搜索只扫这一份，不反复解 JSON。 */
    private val entries = mutableMapOf<String, List<SchoolEntryDto>>()

    fun catalog(): SchoolCatalogDto = SchoolCatalogDto(
        // 比客户端内置的版本 1 新：客户端会真实走一遍「下载 → 落盘 → 读缓存」
        version = CATALOG_VERSION,
        middleCount = array(MIDDLE_FILE).size,
        universityCount = array(UNIVERSITY_FILE).size,
        updatedAt = loadedAt,
    )

    fun middle(): JsonArray = array(MIDDLE_FILE)

    fun university(): JsonArray = array(UNIVERSITY_FILE)

    /**
     * 后台「学校名单」分页查询。
     *
     * @param type `middle` / `university`，其它值 → `1001`
     * @param query 关键字：校名 / 省份 / 城市任一包含即命中（大小写不敏感）；空串不过滤
     * @param limit 每页条数，夹在 1..[MAX_PAGE_SIZE]
     * @param cursor `idx:<offset>`，缺省从 0 开始
     */
    fun page(type: String, query: String?, limit: Int, cursor: String?): SchoolPageDto {
        val fileName = when (type.trim().lowercase()) {
            "middle" -> MIDDLE_FILE
            "university" -> UNIVERSITY_FILE
            else -> throw ApiException(ApiCodes.BAD_PARAM, "type 只能是 middle / university")
        }
        val all = entriesOf(fileName)
        val keyword = query?.trim().orEmpty().lowercase()
        val filtered = if (keyword.isEmpty()) {
            all
        } else {
            all.filter { entry ->
                entry.name.lowercase().contains(keyword) ||
                    entry.province.lowercase().contains(keyword) ||
                    entry.city.lowercase().contains(keyword)
            }
        }
        val pageSize = limit.coerceIn(1, MAX_PAGE_SIZE)
        val offset = cursor?.removePrefix(CURSOR_PREFIX)?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val page = filtered.drop(offset).take(pageSize)
        val consumed = offset + page.size
        return SchoolPageDto(
            type = type.trim().lowercase(),
            total = all.size,
            matched = filtered.size,
            items = page,
            nextCursor = if (consumed < filtered.size) "$CURSOR_PREFIX$consumed" else null,
        )
    }

    /** 首次解析后缓存：2.6 万条只摊平一次，之后每次搜索都是纯内存过滤。 */
    @Synchronized
    private fun entriesOf(fileName: String): List<SchoolEntryDto> = entries.getOrPut(fileName) {
        array(fileName).mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            SchoolEntryDto(
                name = obj.textOf("name"),
                province = obj.textOf("province"),
                city = obj.textOf("city"),
                initial = obj.textOf("initial"),
            )
        }
    }

    private fun JsonObject.textOf(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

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

        /**
         * 与 Mock 保持一致（客户端内置版本视为 1）。
         *
         * P18.1：名单修了多音字首字母（厦门 S→X、重庆 Z→C、长* Z→C、番禺 P、泌阳 B、单县 S），
         * 版本 2 → 3，让老客户端在下次同步时重新下载这份修好的名单。
         */
        const val CATALOG_VERSION = 3

        const val MAX_PAGE_SIZE = 200
        const val CURSOR_PREFIX = "idx:"
    }
}
