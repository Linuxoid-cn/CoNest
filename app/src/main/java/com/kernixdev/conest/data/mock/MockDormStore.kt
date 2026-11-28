package com.kernixdev.conest.data.mock

import android.content.Context
import com.kernixdev.conest.core.net.AppJson
import kotlinx.serialization.Serializable
import java.io.File
import java.time.OffsetDateTime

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
    /** 学期区间（`GET/PUT /dorms/current/term`）；`null` = 还没配置。 */
    val term: MockTermRecord? = null,
)

/** Mock 的学期区间（按宿舍保存，`docs/api.md` §5）。 */
@Serializable
data class MockTermRecord(
    val name: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val updatedAt: String? = null,
    val updatedByEmail: String? = null,
)

/** Mock 的宿舍库快照。`assignments`: 邮箱 → 宿舍 id（一个用户只能属于一个宿舍）。 */
@Serializable
data class MockDormDb(
    val dorms: List<MockDormRecord> = emptyList(),
    val assignments: Map<String, String> = emptyMap(),
)

/**
 * Mock 阶段的「服务端宿舍表」，落盘到 `filesDir/mock_dorms.json`。
 *
 * 邀请码：6 位大写字母 + 数字，永久有效；生成时排除容易看错的 `I`/`O`/`0`/`1`。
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

    // ------------------------------------------------------------------ 学期

    fun termOf(dormId: String): MockTermRecord? = db.dorms.firstOrNull { it.id == dormId }?.term

    fun updateTerm(dormId: String, term: MockTermRecord): MockDormRecord? {
        val target = db.dorms.firstOrNull { it.id == dormId } ?: return null
        val updated = target.copy(term = term)
        db = db.copy(dorms = db.dorms.map { if (it.id == dormId) updated else it })
        persist()
        return updated
    }

    private fun load(): MockDormDb = runCatching {
        if (!file.exists()) MockDormDb() else AppJson.decodeFromString(MockDormDb.serializer(), file.readText())
    }.getOrDefault(MockDormDb())

    private fun persist() {
        runCatching { file.writeText(AppJson.encodeToString(MockDormDb.serializer(), db)) }
    }

    private companion object {
        const val MOCK_DORM_FILE = "mock_dorms.json"
        const val INVITE_LENGTH = 6

        /** 大写字母 + 数字，去掉易混淆的 I / O / 0 / 1。 */
        const val INVITE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    }
}
