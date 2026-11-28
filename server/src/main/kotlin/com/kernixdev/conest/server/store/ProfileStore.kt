package com.kernixdev.conest.server.store

import com.kernixdev.conest.server.http.MeDto
import kotlinx.serialization.Serializable
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** 用户表里的一条（`profiles.json`）。密码只存 PBKDF2 摘要 + 每用户独立盐。 */
@Serializable
data class StoredUser(
    val id: String,
    val email: String,
    val nickname: String,
    val avatarUrl: String? = null,
    val school: String? = null,
    val passwordSalt: String = "",
    val passwordHash: String = "",
    val createdAt: String = "",
    val updatedAt: String = "",
)

/** `profiles.json` 的顶层结构。 */
@Serializable
data class ProfileDb(
    val users: List<StoredUser> = emptyList(),
)

/**
 * 用户资料表（`<dataDir>/profiles.json`）。
 *
 * 这是服务端的「用户表」：注册写一条，`PATCH /me` 改昵称/头像/学校，
 * 令牌里只带快照，读到资料时以本表为准（否则改了昵称重进还是旧名字）。
 *
 * 密码用 JDK 自带的多轮 PBKDF2 摘要（零第三方依赖），不存明文。
 */
class ProfileStore(dataDir: File) {

    private val file = File(dataDir, "profiles.json")

    private var users: List<StoredUser> = load()

    @Synchronized
    fun byEmail(email: String): StoredUser? =
        users.firstOrNull { it.email.equals(email.trim(), ignoreCase = true) }

    @Synchronized
    fun byId(id: String): StoredUser? = users.firstOrNull { it.id == id }

    /** 会话 / `GET /me` 的出参；用户不存在返回 null（调用方回落到令牌里的快照）。 */
    @Synchronized
    fun meDtoOf(email: String): MeDto? = byEmail(email)?.toMeDto()

    /** 展示用昵称：没设过就用邮箱前缀（与 Mock 规则一致）。 */
    @Synchronized
    fun displayName(email: String): String =
        byEmail(email)?.nickname?.takeIf { it.isNotBlank() } ?: email.substringBefore('@')

    @Synchronized
    fun avatarOf(email: String): String? = byEmail(email)?.avatarUrl

    /** 用户总数（仪表盘计数用）。 */
    @Synchronized
    fun count(): Int = users.size

    /** 全部用户快照（只读，管理后台用）。 */
    @Synchronized
    fun all(): List<StoredUser> = users

    @Synchronized
    fun create(email: String, nickname: String, password: String): StoredUser {
        val now = OffsetDateTime.now().toString()
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val user = StoredUser(
            id = UserIds.of(email),
            email = email.trim().lowercase(),
            nickname = nickname.trim(),
            passwordSalt = Base64.getEncoder().encodeToString(salt),
            passwordHash = hashPassword(password, salt),
            createdAt = now,
            updatedAt = now,
        )
        users = users + user
        persist()
        return user
    }

    /** 用 [transform] 改一条资料并落盘；用户不存在返回 null。 */
    @Synchronized
    fun update(email: String, transform: (StoredUser) -> StoredUser): StoredUser? {
        val current = byEmail(email) ?: return null
        val updated = transform(current).copy(updatedAt = OffsetDateTime.now().toString())
        users = users.map { if (it.id == current.id) updated else it }
        persist()
        return updated
    }

    /** 校验密码（PBKDF2 摘要比对，定长比较）。 */
    fun verifyPassword(user: StoredUser, password: String): Boolean {
        if (user.passwordHash.isBlank()) return false
        val salt = runCatching { Base64.getDecoder().decode(user.passwordSalt) }.getOrNull() ?: return false
        val calculated = hashPassword(password, salt)
        return MessageDigest.isEqual(
            calculated.toByteArray(Charsets.UTF_8),
            user.passwordHash.toByteArray(Charsets.UTF_8),
        )
    }

    // ------------------------------------------------------------------ 内部

    private fun load(): List<StoredUser> {
        val text = StoreFiles.read(file) ?: return emptyList()
        val decoded = runCatching { com.kernixdev.conest.server.http.ApiJson.json.decodeFromString(ProfileDb.serializer(), text) }
            .getOrNull()
        if (decoded == null) {
            System.err.println("profiles.json 解析失败，按空用户表启动（旧文件保留未覆盖）：${file.absolutePath}")
            return emptyList()
        }
        return decoded.users
    }

    private fun persist() {
        val text = com.kernixdev.conest.server.http.ApiJson.json.encodeToString(ProfileDb.serializer(), ProfileDb(users))
        StoreFiles.writeAtomically(file, text)
    }

    private fun hashPassword(password: String, salt: ByteArray): String {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return Base64.getEncoder().encodeToString(factory.generateSecret(spec).encoded)
    }

    private companion object {
        const val SALT_BYTES = 16
        const val PBKDF2_ITERATIONS = 60_000
        const val PBKDF2_KEY_BITS = 256
    }
}

/** 用户表 → 接口出参。 */
fun StoredUser.toMeDto(): MeDto = MeDto(
    id = id,
    email = email,
    nickname = nickname,
    avatarUrl = avatarUrl,
    school = school,
)
