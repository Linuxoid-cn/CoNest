package com.kernixdev.conest.server.store

import kotlinx.serialization.Serializable
import java.io.File
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.util.UUID

/** 学期区间（按宿舍保存；`null` = 还没配置）。 */
@Serializable
data class StoredTerm(
    val name: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val updatedAt: String? = null,
    val updatedByEmail: String? = null,
)

/** 一条宿舍记录。 */
@Serializable
data class StoredDorm(
    val id: String,
    val name: String,
    val inviteCode: String,
    val createdAt: String,
    val memberEmails: List<String> = emptyList(),
    /** 邮箱 → 加入时间（ISO-8601）；缺失时回退到 [createdAt]。 */
    val joinedAt: Map<String, String> = emptyMap(),
    val term: StoredTerm? = null,
    /** 宿舍长邮箱：创建者默认是宿舍长，之后可转让。 */
    val leaderEmail: String = "",
)

/** `dorms.json` 的顶层结构。`assignments`: 邮箱 → 宿舍 id（一个用户只能属于一个宿舍）。 */
@Serializable
data class DormDb(
    val dorms: List<StoredDorm> = emptyList(),
    val assignments: Map<String, String> = emptyMap(),
)

/**
 * 宿舍表（`<dataDir>/dorms.json`）：内存为权威、每次写入整库落盘。
 *
 * 所有方法都 `synchronized`，配合 `Main` 的单线程处理，确保并发写不会把 JSON 写坏。
 *
 * 邀请码：6 位大写字母 + 数字，永久有效；排除容易看错的 `I` / `O` / `0` / `1`。
 */
class DormStore(dataDir: File) {

    private val file = File(dataDir, "dorms.json")

    private var db: DormDb = load()

    @Synchronized
    fun isInDorm(email: String): Boolean = dormIdOf(email) != null

    @Synchronized
    fun currentDormOf(email: String): StoredDorm? {
        val dormId = dormIdOf(email) ?: return null
        return db.dorms.firstOrNull { it.id == dormId }
    }

    @Synchronized
    fun findByCode(inviteCode: String): StoredDorm? {
        val code = inviteCode.trim().uppercase()
        return db.dorms.firstOrNull { it.inviteCode.equals(code, ignoreCase = true) }
    }

    @Synchronized
    fun create(leaderEmail: String, name: String): StoredDorm {
        val now = OffsetDateTime.now().toString()
        val email = leaderEmail.trim().lowercase()
        val dorm = StoredDorm(
            id = "dorm_" + UUID.randomUUID().toString().replace("-", "").take(16),
            name = name.trim(),
            inviteCode = newInviteCode(),
            createdAt = now,
            memberEmails = listOf(email),
            joinedAt = mapOf(email to now),
            leaderEmail = email,
        )
        db = db.copy(
            dorms = db.dorms + dorm,
            assignments = db.assignments + (email to dorm.id),
        )
        persist()
        return dorm
    }

    /** 加入宿舍；宿舍不存在返回 null（调用方翻译成 `2002`）。 */
    @Synchronized
    fun join(email: String, dormId: String): StoredDorm? {
        val target = db.dorms.firstOrNull { it.id == dormId } ?: return null
        val key = email.trim().lowercase()
        val now = OffsetDateTime.now().toString()
        val updated = target.copy(
            memberEmails = (target.memberEmails + key).distinct(),
            joinedAt = target.joinedAt + (key to now),
        )
        db = db.copy(
            dorms = db.dorms.map { if (it.id == dormId) updated else it },
            assignments = db.assignments + (key to dormId),
        )
        persist()
        return updated
    }

    @Synchronized
    fun rename(dormId: String, name: String): StoredDorm? =
        updateDorm(dormId) { it.copy(name = name.trim()) }

    /**
     * 移除成员：从成员列表、加入时间、归属映射三处一起摘掉。
     *
     * 历史账单与版本链不受影响（账单只引用邮箱/用户 id，不回查成员关系）。
     */
    @Synchronized
    fun removeMember(dormId: String, email: String): StoredDorm? {
        val target = db.dorms.firstOrNull { it.id == dormId } ?: return null
        val key = email.trim().lowercase()
        val updated = target.copy(
            memberEmails = target.memberEmails.filterNot { it.equals(key, ignoreCase = true) },
            joinedAt = target.joinedAt.filterKeys { !it.equals(key, ignoreCase = true) },
        )
        db = db.copy(
            dorms = db.dorms.map { if (it.id == dormId) updated else it },
            assignments = db.assignments.filterKeys { !it.equals(key, ignoreCase = true) },
        )
        persist()
        return updated
    }

    /** 转让宿舍长；目标不是成员返回 null（调用方翻译成 `3004`）。 */
    @Synchronized
    fun transferLeader(dormId: String, newLeaderEmail: String): StoredDorm? {
        val target = db.dorms.firstOrNull { it.id == dormId } ?: return null
        val isMember = target.memberEmails.any { it.equals(newLeaderEmail.trim(), ignoreCase = true) }
        if (!isMember) return null
        return updateDorm(dormId) { it.copy(leaderEmail = newLeaderEmail.trim().lowercase()) }
    }

    @Synchronized
    fun termOf(dormId: String): StoredTerm? = db.dorms.firstOrNull { it.id == dormId }?.term

    @Synchronized
    fun updateTerm(dormId: String, term: StoredTerm): StoredDorm? =
        updateDorm(dormId) { it.copy(term = term) }

    // ------------------------------------------------------------------ 内部

    private fun dormIdOf(email: String): String? =
        db.assignments.entries.firstOrNull { it.key.equals(email.trim(), ignoreCase = true) }?.value

    private fun updateDorm(dormId: String, transform: (StoredDorm) -> StoredDorm): StoredDorm? {
        val target = db.dorms.firstOrNull { it.id == dormId } ?: return null
        val updated = transform(target)
        db = db.copy(dorms = db.dorms.map { if (it.id == dormId) updated else it })
        persist()
        return updated
    }

    private fun newInviteCode(): String {
        val random = SecureRandom()
        val existing = db.dorms.map { it.inviteCode }.toSet()
        while (true) {
            val code = buildString {
                repeat(INVITE_LENGTH) { append(INVITE_CHARS[random.nextInt(INVITE_CHARS.length)]) }
            }
            if (code !in existing) return code
        }
    }

    private fun load(): DormDb {
        val text = StoreFiles.read(file) ?: return DormDb()
        val decoded = runCatching {
            com.kernixdev.conest.server.http.ApiJson.json.decodeFromString(DormDb.serializer(), text)
        }.getOrNull()
        if (decoded == null) {
            System.err.println("dorms.json 解析失败，按空宿舍库启动（旧文件保留未覆盖）：${file.absolutePath}")
            return DormDb()
        }
        return decoded
    }

    private fun persist() {
        val text = com.kernixdev.conest.server.http.ApiJson.json.encodeToString(DormDb.serializer(), db)
        StoreFiles.writeAtomically(file, text)
    }

    private companion object {
        const val INVITE_LENGTH = 6

        /** 大写字母 + 数字，去掉易混淆的 I / O / 0 / 1。 */
        const val INVITE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    }
}
