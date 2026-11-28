package com.kernixdev.conest.data.mock

import android.content.Context
import com.kernixdev.conest.core.net.AppJson
import com.kernixdev.conest.core.net.dto.MeDto
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File

/**
 * Mock 阶段的「服务端用户表」：把改过的昵称/头像落盘到 `filesDir/mock_profiles.json`。
 *
 * 真实后端里这是数据库；Mock 如果只放内存，杀进程后 `GET /me` 会退回令牌里的旧资料，
 * 「改昵称后重进仍生效」就无法验证了。
 */
class MockProfileStore(context: Context) {

    private val file = File(context.filesDir, MOCK_PROFILE_FILE)
    private val serializer = MapSerializer(String.serializer(), MeDto.serializer())
    private val profiles: MutableMap<String, MeDto> = load()

    fun get(email: String): MeDto? = profiles[email]

    fun put(user: MeDto) {
        profiles[user.email] = user
        runCatching { file.writeText(AppJson.encodeToString(serializer, profiles)) }
    }

    private fun load(): MutableMap<String, MeDto> = runCatching {
        if (!file.exists()) {
            mutableMapOf()
        } else {
            AppJson.decodeFromString(serializer, file.readText()).toMutableMap()
        }
    }.getOrDefault(mutableMapOf())

    private companion object {
        const val MOCK_PROFILE_FILE = "mock_profiles.json"
    }
}
