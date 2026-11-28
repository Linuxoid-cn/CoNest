package com.kernixdev.conest.core.net

import kotlinx.serialization.json.Json

/**
 * 全工程唯一的 JSON 配置。宽松解析未知字段，方便后端加字段时前端不被卡住。
 */
val AppJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = false
}
