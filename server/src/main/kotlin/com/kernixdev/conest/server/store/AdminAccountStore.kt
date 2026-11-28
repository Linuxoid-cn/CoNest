package com.kernixdev.conest.server.store

import com.kernixdev.conest.server.http.ApiJson
import kotlinx.serialization.Serializable
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * 一条**后台管理员**账号（`admin_accounts.json`）。
 *
 * 与客户端用户表（`profiles.json`）**完全隔离**：客户端账号是宿舍 App 的登录，
 * 后台账号只用于管理控制台，两边互不影响、互不可见。
 *
 * - `role = super`：超级管理员，能管理其他管理员、能清空审计；
 * - `role = admin`：普通管理员，除「账号管理」外都能用（改账、看审计、终端、头像下发…）。
 */
@Serializable
data class StoredAdminAccount(
    val id: String,
    val username: String,
    val displayName: String = "",
    /** `super` / `admin`。 */
    val role: String = ROLE_ADMIN,
    val passwordSalt: String = "",
    val passwordHash: String = "",
    val createdAt: String = "",
    val updatedAt: String = "",
    val lastLoginAt: String? = null,
    val disabled: Boolean = false,
    /** 首次登录后建议改密码（界面上给个提示，不强制）。 */
    val mustChangePassword: Boolean = true,
) {
    val isSuper: Boolean get() = role == ROLE_SUPER

    companion object {
        const val ROLE_SUPER = "super"
        const val ROLE_ADMIN = "admin"
    }
}

@Serializable
data class AdminAccountDb(
    val accounts: List<StoredAdminAccount> = emptyList(),
)

/**
 * 后台管理员表（`<dataDir>/admin_accounts.json`）。
 *
 * 首次启动且文件为空时会**自动创建超级管理员**：
 * - 账号 `CoNest`（用户要求）；
 * - 密码：16 位随机串（大小写字母 + 数字），只在启动日志里打印一次，
 *   库里只留 PBKDF2 摘要 —— 日志丢了就只能用超管重置，或删 `admin_accounts.json` 重新生成。
 */
class AdminAccountStore(dataDir: File) {

    private val file = File(dataDir, "admin_accounts.json")

    private var accounts: List<StoredAdminAccount> = load()

    /** 最近一次「首次创建超管」的明文密码（只给启动日志用，不落盘、不返回接口）。 */
    var bootstrapPassword: String? = null
        private set

    /** 超管 / 普通管理员的账号列表（按创建时间）。 */
    @Synchronized
    fun all(): List<StoredAdminAccount> = accounts

    @Synchronized
    fun byId(id: String): StoredAdminAccount? = accounts.firstOrNull { it.id == id }

    @Synchronized
    fun byUsername(username: String): StoredAdminAccount? =
        accounts.firstOrNull { it.username.equals(username.trim(), ignoreCase = true) }

    @Synchronized
    fun count(): Int = accounts.size

    @Synchronized
    fun superCount(): Int = accounts.count { it.isSuper && !it.disabled }

    /**
     * 首次启动时确保有一个超级管理员。返回 true = 这次新建了。
     *
     * 账号固定 `CoNest`，密码 16 位随机；启动日志里会打印。
     */
    @Synchronized
    fun ensureBootstrap(): Boolean {
        if (accounts.isNotEmpty()) return false
        val password = randomPassword(16)
        val account = newAccount(
            username = BOOTSTRAP_USERNAME,
            password = password,
            displayName = "超级管理员",
            role = StoredAdminAccount.ROLE_SUPER,
        )
        bootstrapPassword = password
        accounts = listOf(account)
        persist()
        return true
    }

    /** 校验账号密码：成功返回账号并记一次登录时间。 */
    @Synchronized
    fun authenticate(username: String, password: String): StoredAdminAccount? {
        val account = byUsername(username) ?: return null
        if (account.disabled || account.passwordHash.isBlank()) return null
        val salt = runCatching { Base64.getDecoder().decode(account.passwordSalt) }.getOrNull() ?: return null
        val calculated = hashPassword(password, salt)
        val ok = MessageDigest.isEqual(
            calculated.toByteArray(Charsets.UTF_8),
            account.passwordHash.toByteArray(Charsets.UTF_8),
        )
        if (!ok) return null
        val touched = account.copy(lastLoginAt = OffsetDateTime.now().toString())
        accounts = accounts.map { if (it.id == touched.id) touched else it }
        persist()
        return touched
    }

    /** 新建管理员（用户名唯一；密码不传则由调用方生成并回传一次）。 */
    @Synchronized
    fun create(
        username: String,
        password: String,
        displayName: String,
        role: String,
    ): StoredAdminAccount {
        val clean = username.trim()
        require(clean.isNotEmpty()) { "用户名不能为空" }
        require(byUsername(clean) == null) { "用户名已存在" }
        val account = newAccount(clean, password, displayName, role)
        accounts = accounts + account
        persist()
        return account
    }

    /** 改资料 / 角色 / 禁用 / 重置密码（`null` = 不改）。 */
    @Synchronized
    fun update(
        id: String,
        displayName: String? = null,
        role: String? = null,
        disabled: Boolean? = null,
        password: String? = null,
    ): StoredAdminAccount? {
        val current = byId(id) ?: return null
        val salt = if (password != null) {
            ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        } else {
            null
        }
        val updated = current.copy(
            displayName = displayName?.trim()?.takeIf { it.isNotEmpty() } ?: current.displayName,
            role = role?.takeIf { it == StoredAdminAccount.ROLE_SUPER || it == StoredAdminAccount.ROLE_ADMIN }
                ?: current.role,
            disabled = disabled ?: current.disabled,
            passwordSalt = salt?.let { Base64.getEncoder().encodeToString(it) } ?: current.passwordSalt,
            passwordHash = if (password != null && salt != null) hashPassword(password, salt) else current.passwordHash,
            mustChangePassword = if (password != null) true else current.mustChangePassword,
            updatedAt = OffsetDateTime.now().toString(),
        )
        accounts = accounts.map { if (it.id == id) updated else it }
        persist()
        return updated
    }

    @Synchronized
    fun delete(id: String): Boolean {
        if (accounts.none { it.id == id }) return false
        accounts = accounts.filterNot { it.id == id }
        persist()
        return true
    }

    // ------------------------------------------------------------------ 内部

    private fun newAccount(
        username: String,
        password: String,
        displayName: String,
        role: String,
    ): StoredAdminAccount {
        val now = OffsetDateTime.now().toString()
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        return StoredAdminAccount(
            id = "adm_" + randomHex(6),
            username = username.trim(),
            displayName = displayName.trim().ifEmpty { username.trim() },
            role = if (role == StoredAdminAccount.ROLE_SUPER) {
                StoredAdminAccount.ROLE_SUPER
            } else {
                StoredAdminAccount.ROLE_ADMIN
            },
            passwordSalt = Base64.getEncoder().encodeToString(salt),
            passwordHash = hashPassword(password, salt),
            createdAt = now,
            updatedAt = now,
            mustChangePassword = true,
        )
    }

    private fun load(): List<StoredAdminAccount> {
        val text = StoreFiles.read(file) ?: return emptyList()
        return runCatching { ApiJson.json.decodeFromString(AdminAccountDb.serializer(), text) }
            .getOrNull()?.accounts
            ?: run {
                System.err.println("admin_accounts.json 解析失败，按空表启动（旧文件保留未覆盖）：${file.absolutePath}")
                emptyList()
            }
    }

    private fun persist() {
        StoreFiles.writeAtomically(
            file,
            ApiJson.json.encodeToString(AdminAccountDb.serializer(), AdminAccountDb(accounts)),
        )
    }

    private fun hashPassword(password: String, salt: ByteArray): String {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return Base64.getEncoder().encodeToString(factory.generateSecret(spec).encoded)
    }

    private fun randomHex(bytes: Int): String {
        val buffer = ByteArray(bytes)
        SecureRandom().nextBytes(buffer)
        return buffer.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    companion object {
        /** 用户指定的初始超管账号名。 */
        const val BOOTSTRAP_USERNAME = "CoNest"

        private const val SALT_BYTES = 16
        private const val PBKDF2_ITERATIONS = 60_000
        private const val PBKDF2_KEY_BITS = 256

        /** 16 位随机密码（去掉容易看错的 0/O/1/l/I）。 */
        fun randomPassword(length: Int): String {
            val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"
            val random = SecureRandom()
            return (1..length).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
        }
    }
}
