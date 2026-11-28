package com.kernixdev.conest.core.net

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kernixdev.conest.core.net.dto.AuthSessionDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** DataStore 实例（进程内唯一）。 */
private val Context.authDataStore by preferencesDataStore(name = "conest-auth")

/** 本地会话令牌。[expiresAt] 为 accessToken 的过期时间戳（毫秒）。 */
data class AuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long,
)

/** 会话响应 → 本地令牌。 */
fun AuthSessionDto.toAuthTokens(now: Long = System.currentTimeMillis()): AuthTokens = AuthTokens(
    accessToken = accessToken,
    refreshToken = refreshToken,
    expiresAt = now + expiresIn * 1000L,
)

/**
 * 登录态持久化（DataStore Preferences）。
 *
 * - 内存里保留一份 [StateFlow]，供 OkHttp 拦截器同步读取（拦截器不能挂起）。
 * - 落盘只存 accessToken / refreshToken / expiresAt，不存密码、不存用户资料。
 * - 清空即视为登出。
 */
class TokenStore(private val context: Context) {

    private val _tokens = MutableStateFlow<AuthTokens?>(null)
    val tokens: StateFlow<AuthTokens?> = _tokens.asStateFlow()

    /** 同步读取当前令牌（拦截器 / Authenticator 用）。 */
    val current: AuthTokens? get() = _tokens.value

    /** 启动时从磁盘恢复一次。 */
    suspend fun load(): AuthTokens? = withContext(Dispatchers.IO) {
        val restored = runCatching {
            val prefs = context.authDataStore.data.first()
            val access = prefs[KEY_ACCESS]
            val refresh = prefs[KEY_REFRESH]
            if (access.isNullOrBlank() || refresh.isNullOrBlank()) {
                null
            } else {
                AuthTokens(access, refresh, prefs[KEY_EXPIRES] ?: 0L)
            }
        }.getOrNull()
        _tokens.value = restored
        restored
    }

    suspend fun save(tokens: AuthTokens) = withContext(Dispatchers.IO) {
        _tokens.value = tokens
        context.authDataStore.edit { prefs ->
            prefs[KEY_ACCESS] = tokens.accessToken
            prefs[KEY_REFRESH] = tokens.refreshToken
            prefs[KEY_EXPIRES] = tokens.expiresAt
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        _tokens.value = null
        context.authDataStore.edit { it.remove(KEY_ACCESS); it.remove(KEY_REFRESH); it.remove(KEY_EXPIRES) }
    }

    private companion object {
        val KEY_ACCESS = stringPreferencesKey("access_token")
        val KEY_REFRESH = stringPreferencesKey("refresh_token")
        val KEY_EXPIRES = longPreferencesKey("expires_at")
    }
}
