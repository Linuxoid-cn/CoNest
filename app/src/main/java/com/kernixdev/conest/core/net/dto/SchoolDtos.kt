package com.kernixdev.conest.core.net.dto

import kotlinx.serialization.Serializable

/**
 * 学校名单目录元信息（`GET /schools/catalog`）。
 * 客户端拿它和本地缓存版本比较，决定是否需要重新下载名单。
 */
@Serializable
data class SchoolCatalogDto(
    /** 服务端名单版本号，单调递增；内置 assets 视为版本 1。 */
    val version: Int = 1,
    val middleCount: Int = 0,
    val universityCount: Int = 0,
    /** 名单生成时间，ISO-8601。 */
    val updatedAt: String? = null,
)
