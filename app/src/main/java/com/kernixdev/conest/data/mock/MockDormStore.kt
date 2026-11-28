package com.kernixdev.conest.data.mock

import android.content.Context
import com.kernixdev.conest.core.net.AppJson
import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime

/** Mock 里的一份学期（P10 起一个宿舍可以有多份，`docs/api.md` §5）。 */
@Serializable
data class MockTermRecord(
    val id: String = "",
    val name: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val updatedAt: String? = null,
    val updatedByEmail: String? = null,
) {
    val configured: Boolean get() = startDate.isNotBlank() && endDate.isNotBlank()
}

/** Mock 里的一条宿舍记录。 */
@Serializable
data class MockDormRecord(
    val id: String,
    val name: String,
    val inviteCode: String,
    val createdAt: String,
    val memberEmails: List<String> = emptyList(),
    /** 邮箱 → 加入时间（ISO-8601）；旧数据缺失时回退到 [createdAt]。 */
    val joinedAt: Map<String, String> = emptyMap(),
    /**
     * **旧字段**（P9 及之前只有一份学期）：读取时迁移进 [terms]，写入时同步维护，
     * 保证旧版本数据与 `GET/PUT /dorms/current/term` 的兼容行为不变。
     */
    val term: MockTermRecord? = null,
    /** 学期列表（P10）：`GET /dorms/current/terms`。 */
    val terms: List<MockTermRecord> = emptyList(),
    /** 宿舍长邮箱：创建者默认是宿舍长，可在宿舍页转让。旧数据为空时按第一位成员补齐。 */
    val leaderEmail: String = "",
    /** 邀请码最近一次签发时间（ISO-8601）；空串 = 老数据，按「永久有效」处理。 */
    val inviteCodeIssuedAt: String = "",
    /** 邀请码有效期秒数；`null` = 永久有效。 */
    val inviteCodeTtlSeconds: Long? = null,
    /** 邀请码过期时间（ISO-8601）；`null` = 永久有效。 */
    val inviteCodeExpiresAt: String? = null,
) {
    /** 邀请码是否已过期（`null` 有效期 = 永久）。 */
    fun inviteExpired(now: Instant = Instant.now()): Boolean {
        val expiresAt = inviteCodeExpiresAt?.takeIf { it.isNotBlank() } ?: return false
        val instant = runCatching { OffsetDateTime.parse(expiresAt).toInstant() }.getOrNull()
            ?: return false
        return !instant.isAfter(now)
    }

    /** 学期列表（`startDate` 升序，同日按 `endDate` 兜底，保证顺序稳定）。 */
    val sortedTerms: List<MockTermRecord>
        get() = terms.sortedWith(compareBy({ it.startDate }, { it.endDate }, { it.id }))

    /** 当前学期 = `endDate` 最晚的那份（`docs/api.md` §5）。 */
    val currentTerm: MockTermRecord?
        get() = terms.filter { it.configured }.maxWithOrNull(compareBy({ it.endDate }, { it.id }))
}

/** Mock 的宿舍库快照。`assignments`: 邮箱 → 宿舍 id（一个用户只能属于一个宿舍）。 */
@Serializable
data class MockDormDb(
    val dorms: List<MockDormRecord> = emptyList(),
    val assignments: Map<String, String> = emptyMap(),
)

/**
 * Mock 阶段的「服务端宿舍表」，落盘到 `filesDir/mock_dorms.json`。
 *
 * 邀请码：6 位大写字母 + 数字，生成时排除容易看错的 `I`/`O`/`0`/`1`；
 * P10 起有效期由宿舍长设置（`null` = 永久），过期判定见 [MockDormRecord.inviteExpired]。
 *
 * 学期：P10 起一个宿舍可以存多份（[MockDormRecord.terms]），旧单份数据在 [load] 里迁移。
 */
class MockDormStore(context: Context) {

    private val file = File(context.filesDir, MOCK_DORM_FILE)
    private var db: MockDormDb = load()

    fun isInDorm(email: String): Boolean = db.assignments.containsKey(email)

    fun currentDormOf(email: String): MockDormRecord? {
        val dormId = db.assignments[email] ?: return null
        return db.dorms.firstOrNull { it.id == dormId }
    }

    fun findByCode(inviteCode: String): MockDormRecord? {
        val code = inviteCode.trim().uppercase()
        return db.dorms.firstOrNull { it.inviteCode == code }
    }

    fun create(email: String, name: String): MockDormRecord {
        val now = OffsetDateTime.now().toString()
        val dorm = MockDormRecord(
            id = "dorm_${System.currentTimeMillis()}",
            name = name.trim(),
            inviteCode = newInviteCode(),
            createdAt = now,
            memberEmails = listOf(email),
            joinedAt = mapOf(email to now),
            // 创建者默认就是宿舍长
            leaderEmail = email,
            // 创建时邀请码默认永久有效
            inviteCodeIssuedAt = now,
            inviteCodeTtlSeconds = null,
            inviteCodeExpiresAt = null,
        )
        db = db.copy(
            dorms = db.dorms + dorm,
            assignments = db.assignments + (email to dorm.id),
        )
        persist()
        return dorm
    }

    fun join(email: String, dormId: String): MockDormRecord? {
        val target = db.dorms.firstOrNull { it.id == dormId } ?: return null
        val now = OffsetDateTime.now().toString()
        val updated = target.copy(
            memberEmails = (target.memberEmails + email).distinct(),
            joinedAt = target.joinedAt + (email to now),
        )
        db = db.copy(
            dorms = db.dorms.map { if (it.id == dormId) updated else it },
            assignments = db.assignments + (email to dormId),
        )
        persist()
        return updated
    }

    fun newInviteCode(): String {
        val random = java.security.SecureRandom()
        val existing = db.dorms.map { it.inviteCode }.toSet()
        while (true) {
            val code = buildString {
                repeat(INVITE_LENGTH) { append(INVITE_CHARS[random.nextInt(INVITE_CHARS.length)]) }
            }
            if (code !in existing) return code
        }
    }

    /** 改宿舍名（调用方已校验权限与长度）。 */
    fun rename(dormId: String, name: String): MockDormRecord? = patch(dormId) { it.copy(name = name.trim()) }

    /**
     * 移除成员：从成员表、加入时间、邮箱→宿舍映射里一起摘掉。
     *
     * 宿舍长不能被移除（要先把宿舍长转让出去）；被移除者的历史账单与 commit 不受影响。
     */
    fun removeMember(dormId: String, email: String): MockDormRecord? {
        val target = db.dorms.firstOrNull { it.id == dormId } ?: return null
        if (!target.memberEmails.any { it.equals(email, ignoreCase = true) }) return null
        val updated = target.copy(
            memberEmails = target.memberEmails.filterNot { it.equals(email, ignoreCase = true) },
            joinedAt = target.joinedAt.filterKeys { !it.equals(email, ignoreCase = true) },
        )
        db = db.copy(
            dorms = db.dorms.map { if (it.id == dormId) updated else it },
            assignments = db.assignments.filterKeys { !it.equals(email, ignoreCase = true) },
        )
        persist()
        return updated
    }

    // ------------------------------------------------------------------ 宿舍长

    fun isLeader(dormId: String, email: String): Boolean =
        db.dorms.firstOrNull { it.id == dormId }?.leaderEmail?.equals(email, ignoreCase = true) == true

    /**
     * 转让宿舍长：新宿舍长必须是本宿舍成员。
     *
     * 返回 `null` = 宿舍不存在或目标不是成员（调用方翻译成业务码）。
     */
    fun transferLeader(dormId: String, newLeaderEmail: String): MockDormRecord? {
        val target = db.dorms.firstOrNull { it.id == dormId } ?: return null
        if (target.memberEmails.none { it.equals(newLeaderEmail, ignoreCase = true) }) return null
        return patch(dormId) { it.copy(leaderEmail = newLeaderEmail) }
    }

    // ------------------------------------------------------------ 邀请码有效期

    /**
     * 设置邀请码有效期（P10）：以当前时间**重新签发**，邀请码字符串不变。
     *
     * `ttlSeconds == null` → 永久有效；调用方已校验 `0 < ttl <= 10 年`。
     */
    fun setInviteTtl(dormId: String, ttlSeconds: Long?): MockDormRecord? {
        val issuedAt = OffsetDateTime.now()
        val expiresAt = ttlSeconds?.let { issuedAt.plusSeconds(it).toString() }
        return patch(dormId) {
            it.copy(
                inviteCodeIssuedAt = issuedAt.toString(),
                inviteCodeTtlSeconds = ttlSeconds,
                inviteCodeExpiresAt = expiresAt,
            )
        }
    }

    // ------------------------------------------------------------------ 学期

    /** 学期的 `startDate` 升序列表。 */
    fun termsOf(dormId: String): List<MockTermRecord> =
        db.dorms.firstOrNull { it.id == dormId }?.sortedTerms.orEmpty()

    /** 当前学期 = `endDate` 最晚的那份。 */
    fun currentTerm(dormId: String): MockTermRecord? =
        db.dorms.firstOrNull { it.id == dormId }?.currentTerm

    /** 兼容 `GET /dorms/current/term`：没有任何学期时返回 `null`（调用方给空 `TermDto`）。 */
    fun termOf(dormId: String): MockTermRecord? = currentTerm(dormId)

    fun createTerm(
        dormId: String,
        name: String,
        startDate: String,
        endDate: String,
        updatedByEmail: String,
    ): MockTermRecord? {
        val target = db.dorms.firstOrNull { it.id == dormId } ?: return null
        val term = MockTermRecord(
            id = nextTermId(),
            name = name,
            startDate = startDate,
            endDate = endDate,
            updatedAt = OffsetDateTime.now().toString(),
            updatedByEmail = updatedByEmail,
        )
        applyTerms(target, target.terms + term)
        return term
    }

    /** 修改学期（只覆盖非 `null` 的字段）；学期不存在返回 `null`。 */
    fun updateTermFields(
        dormId: String,
        termId: String,
        name: String?,
        startDate: String?,
        endDate: String?,
        updatedByEmail: String,
    ): MockTermRecord? {
        val target = db.dorms.firstOrNull { it.id == dormId } ?: return null
        val existing = target.terms.firstOrNull { it.id == termId } ?: return null
        val updated = existing.copy(
            name = name ?: existing.name,
            startDate = startDate ?: existing.startDate,
            endDate = endDate ?: existing.endDate,
            updatedAt = OffsetDateTime.now().toString(),
            updatedByEmail = updatedByEmail,
        )
        applyTerms(target, target.terms.map { if (it.id == termId) updated else it })
        return updated
    }

    /** 删除学期；不存在返回 `false`。 */
    fun deleteTerm(dormId: String, termId: String): Boolean {
        val target = db.dorms.firstOrNull { it.id == dormId } ?: return false
        if (target.terms.none { it.id == termId }) return false
        applyTerms(target, target.terms.filterNot { it.id == termId })
        return true
    }

    /**
     * 旧接口 `PUT /dorms/current/term`：**更新当前学期**，没有则新建。
     *
     * 与 P9 的行为保持一致（那时一个宿舍只有一份学期）。
     */
    fun upsertCurrentTerm(
        dormId: String,
        name: String,
        startDate: String,
        endDate: String,
        updatedByEmail: String,
    ): MockTermRecord? {
        val target = db.dorms.firstOrNull { it.id == dormId } ?: return null
        val current = target.currentTerm
        if (current != null) {
            return updateTermFields(
                dormId = dormId,
                termId = current.id,
                name = name,
                startDate = startDate,
                endDate = endDate,
                updatedByEmail = updatedByEmail,
            )
        }
        return createTerm(dormId, name, startDate, endDate, updatedByEmail)
    }

    private fun applyTerms(target: MockDormRecord, terms: List<MockTermRecord>) {
        val withTerms = target.copy(
            terms = terms,
            // 旧字段同步维护：`GET /dorms/current/term` 的兼容路径仍然读得到当前学期
            term = terms.filter { it.configured }.maxWithOrNull(compareBy({ it.endDate }, { it.id })),
        )
        db = db.copy(dorms = db.dorms.map { if (it.id == target.id) withTerms else it })
        persist()
    }

    private fun nextTermId(): String {
        val random = java.security.SecureRandom()
        val existing = db.dorms.flatMap { dorm -> dorm.terms.map { it.id } }.toSet()
        while (true) {
            val id = "term_" + buildString {
                repeat(8) { append("0123456789abcdef"[random.nextInt(16)]) }
            }
            if (id !in existing) return id
        }
    }

    // ------------------------------------------------------------------ 内部

    /** 按宿舍 id 打补丁：找不到返回 `null`，找到则落盘并返回新记录。 */
    private fun patch(dormId: String, block: (MockDormRecord) -> MockDormRecord): MockDormRecord? {
        val target = db.dorms.firstOrNull { it.id == dormId } ?: return null
        val updated = block(target)
        db = db.copy(dorms = db.dorms.map { if (it.id == dormId) updated else it })
        persist()
        return updated
    }

    private fun load(): MockDormDb {
        val decoded = runCatching {
            if (!file.exists()) {
                MockDormDb()
            } else {
                AppJson.decodeFromString(MockDormDb.serializer(), file.readText())
            }
        }.getOrDefault(MockDormDb())

        var changed = false
        val migrated = decoded.dorms.map { dorm ->
            var next = dorm
            // P9 之前没有宿舍长字段：按「第一位成员」补齐，避免老数据在界面上没有宿舍长。
            if (next.leaderEmail.isBlank() && next.memberEmails.isNotEmpty()) {
                next = next.copy(leaderEmail = next.memberEmails.first())
                changed = true
            }
            // P9 及之前只有一份学期（`term`）：迁移成 `terms` 列表，保留原 id 为空则由新建补齐。
            if (next.terms.isEmpty() && next.term != null && next.term.configured) {
                val legacy = next.term
                next = next.copy(
                    terms = listOf(legacy.copy(id = legacy.id.ifBlank { "term_legacy_${next.id}" })),
                )
                changed = true
            }
            next
        }
        if (!changed) return decoded
        val snapshot = MockDormDb(dorms = migrated, assignments = decoded.assignments)
        persist(snapshot)
        return snapshot
    }

    private fun persist() = persist(db)

    private fun persist(snapshot: MockDormDb) {
        runCatching { file.writeText(AppJson.encodeToString(MockDormDb.serializer(), snapshot)) }
    }

    private companion object {
        const val MOCK_DORM_FILE = "mock_dorms.json"
        const val INVITE_LENGTH = 6

        /** 大写字母 + 数字，去掉易混淆的 I / O / 0 / 1。 */
        const val INVITE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    }
}
