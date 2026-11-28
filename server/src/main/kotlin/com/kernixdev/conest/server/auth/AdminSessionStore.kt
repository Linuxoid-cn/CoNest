package com.kernixdev.conest.server.auth

import java.security.SecureRandom
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * 后台管理员会话（内存，重启即失效）。
 *
 * 为什么不用 JWT：后台是单进程部署，会话放内存**最简单也最安全**——
 * 改密码 / 禁用账号 / 删账号时直接 `revoke*`，不用等 token 过期。
 *
 * Cookie 里只放随机的 `sessionId`（32 位十六进制），不带任何账号信息。
 */
class AdminSessionStore {

    /** sessionId → 会话 */
    private val sessions = ConcurrentHashMap<String, AdminSession>()

    /** 登录成功：发一个 8 小时有效的会话。 */
    fun create(accountId: String, username: String, role: String, ttlHours: Long = TTL_HOURS): String {
        purgeExpired()
        val id = randomHex(16)
        sessions[id] = AdminSession(
            accountId = accountId,
            username = username,
            role = role,
            expiresAt = Instant.now().plusSeconds(ttlHours * 3600),
        )
        return id
    }

    /** 校验会话：过期 / 不存在返回 null。 */
    fun resolve(sessionId: String?): AdminSession? {
        if (sessionId.isNullOrBlank()) return null
        val session = sessions[sessionId] ?: return null
        if (session.expiresAt.isBefore(Instant.now())) {
            sessions.remove(sessionId)
            return null
        }
        return session
    }

    fun revoke(sessionId: String?) {
        if (!sessionId.isNullOrBlank()) sessions.remove(sessionId)
    }

    /** 账号被改密码 / 禁用 / 删除时，踢掉它的全部会话。 */
    fun revokeAccount(accountId: String) {
        sessions.entries.removeIf { it.value.accountId == accountId }
    }

    fun activeCount(): Int {
        purgeExpired()
        return sessions.size
    }

    private fun purgeExpired() {
        val now = Instant.now()
        sessions.entries.removeIf { it.value.expiresAt.isBefore(now) }
    }

    private fun randomHex(bytes: Int): String {
        val buffer = ByteArray(bytes)
        SecureRandom().nextBytes(buffer)
        return buffer.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    data class AdminSession(
        val accountId: String,
        val username: String,
        val role: String,
        val expiresAt: Instant,
    ) {
        val isSuper: Boolean get() = role == "super"
    }

    companion object {
        /** 会话有效期：8 小时（后台不是天天用，别太长）。 */
        const val TTL_HOURS = 8L

        /** Cookie 名（与旧版 `conest_admin` 区分开：旧版是口令哈希）。 */
        const val COOKIE = "conest_admin_session"
    }
}
