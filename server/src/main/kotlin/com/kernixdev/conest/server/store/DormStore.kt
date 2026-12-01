package com.kernixdev.conest.server.store

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import java.io.File
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.util.UUID

/**
 * 一份学期（一个宿舍可以有多份）。
 *
 * `id` = `term_<uuid8>`；老数据（单学期时代）没有 id，加载时补一个。
 */
@Serializable
data class StoredTerm(
    val id: String = "",
    val name: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val updatedAt: String? = null,
    val updatedByEmail: String? = null,
)

/** 一条宿舍记录。 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class StoredDorm(
    val id: String,
    val name: String,
    val inviteCode: String,
    val createdAt: String,
    /** 给运营看的短编号（`D` + 6 位大写字母数字），老数据加载时自动补。 */
    val uid: String = "",
    val memberEmails: List<String> = emptyList(),
    /** 邮箱 → 加入时间（ISO-8601）；缺失时回退到 [createdAt]。 */
    val joinedAt: Map<String, String> = emptyMap(),
    /** 多学期：读写都走这里；顺序不保证，出参由调用方排序。 */
    val terms: List<StoredTerm> = emptyList(),
    /**
     * 旧单学期字段（P6 时代只有一份学期）。
     *
     * 只用于**读老数据**：`DormStore.load()` 会把它迁移进 [terms] 并清空；
     * `@EncodeDefault(NEVER)` 保证迁移后写回时不再出现这个字段，文件里只留 `terms`。
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val term: StoredTerm? = null,
    /** 宿舍长邮箱：创建者默认是宿舍长，之后可转让。 */
    val leaderEmail: String = "",
    /** 邀请码签发时间（ISO-8601）：改有效期时以「当前时间」重新签发，邀请码本身不变。 */
    val inviteCodeIssuedAt: String = "",
    /** 邀请码有效期（秒）；`null` = 永久有效（老宿舍默认也是永久）。 */
    val inviteCodeTtlSeconds: Long? = null,
    /** 后台归档（= 解散）：不再出现在客户端，但账单 / commit / 审计全部保留。 */
    val archived: Boolean = false,
    val archivedAt: String? = null,
    /** 后台备注（运营自己看）。 */
    val note: String = "",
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
 * 邀请码：6 位大写字母 + 数字；默认永久有效，可设置 TTL（见 [reissueInvite]）。
 * 排除容易看错的 `I` / `O` / `0` / `1`。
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

    /** 邮箱 → 宿舍 id（没有返回 null）。 */
    @Synchronized
    fun dormIdOfEmail(email: String): String? = dormIdOf(email)

    @Synchronized
    fun byId(dormId: String): StoredDorm? = db.dorms.firstOrNull { it.id == dormId }

    /** 按运营短编号（`DXXXXXX`）找宿舍，大小写不敏感。 */
    @Synchronized
    fun byUid(uid: String): StoredDorm? {
        val key = uid.trim()
        return db.dorms.firstOrNull { it.uid.equals(key, ignoreCase = true) }
    }

    @Synchronized
    fun findByCode(inviteCode: String): StoredDorm? {
        val code = inviteCode.trim().uppercase()
        return db.dorms.firstOrNull { it.inviteCode.equals(code, ignoreCase = true) }
    }

    /** 宿舍总数（仪表盘计数用）。 */
    @Synchronized
    fun count(): Int = db.dorms.size

    /** 全部宿舍快照（只读，管理后台用）。 */
    @Synchronized
    fun all(): List<StoredDorm> = db.dorms

    @Synchronized
    fun create(leaderEmail: String, name: String): StoredDorm {
        val now = OffsetDateTime.now().toString()
        val email = leaderEmail.trim().lowercase()
        val dorm = StoredDorm(
            id = "dorm_" + UUID.randomUUID().toString().replace("-", "").take(16),
            name = name.trim(),
            inviteCode = newInviteCode(),
            createdAt = now,
            uid = newUid(db.dorms.map { it.uid }.toSet()),
            memberEmails = listOf(email),
            joinedAt = mapOf(email to now),
            leaderEmail = email,
            // 新建的宿舍默认邀请码永久有效（与 docs/api.md §4 一致）
            inviteCodeIssuedAt = now,
            inviteCodeTtlSeconds = null,
        )
        db = db.copy(
            dorms = db.dorms + dorm,
            assignments = db.assignments + (email to dorm.id),
        )
        persist()
        return dorm
    }

    /** 后台建宿舍：可以先不挂任何成员（`leaderEmail` 为空），之后再拉人进来。 */
    @Synchronized
    fun createByAdmin(name: String, leaderEmail: String, note: String = ""): StoredDorm {
        val now = OffsetDateTime.now().toString()
        val email = leaderEmail.trim().lowercase()
        val dorm = StoredDorm(
            id = "dorm_" + UUID.randomUUID().toString().replace("-", "").take(16),
            name = name.trim(),
            inviteCode = newInviteCode(),
            createdAt = now,
            uid = newUid(db.dorms.map { it.uid }.toSet()),
            memberEmails = if (email.isBlank()) emptyList() else listOf(email),
            joinedAt = if (email.isBlank()) emptyMap() else mapOf(email to now),
            leaderEmail = email,
            inviteCodeIssuedAt = now,
            note = note.trim(),
        )
        db = db.copy(
            dorms = db.dorms + dorm,
            assignments = if (email.isBlank()) db.assignments else db.assignments + (email to dorm.id),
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

    // ------------------------------------------------------------------ 后台（运营）操作

    /** 归档 / 恢复：归档后不出现在客户端，但账单与审计全保留（不物理删除）。 */
    @Synchronized
    fun setArchived(dormId: String, archived: Boolean): StoredDorm? =
        updateDorm(dormId) {
            it.copy(
                archived = archived,
                archivedAt = if (archived) OffsetDateTime.now().toString() else null,
            )
        }

    /** 后台备注（运营自己看，不影响客户端）。 */
    @Synchronized
    fun setNote(dormId: String, note: String): StoredDorm? =
        updateDorm(dormId) { it.copy(note = note.trim()) }

    /**
     * 后台把用户加进宿舍。
     *
     * [move] = true 时先从原宿舍移出（一个用户只能属于一个宿舍）；
     * false 且用户已有别的宿舍 → 返回 `null`，由调用方报 `2001`。
     */
    @Synchronized
    fun addMemberByAdmin(dormId: String, email: String, move: Boolean): StoredDorm? {
        val target = db.dorms.firstOrNull { it.id == dormId } ?: return null
        val key = email.trim().lowercase()
        val currentDormId = dormIdOf(key)
        if (currentDormId != null && currentDormId != dormId) {
            if (!move) return null
            detachInternal(key)
        }
        val now = OffsetDateTime.now().toString()
        val refreshed = db.dorms.firstOrNull { it.id == dormId } ?: return null
        val updated = refreshed.copy(
            memberEmails = (refreshed.memberEmails + key).distinct(),
            joinedAt = refreshed.joinedAt + (key to now),
            // 空宿舍的第一个成员默认成为宿舍长
            leaderEmail = refreshed.leaderEmail.ifBlank { key },
        )
        db = db.copy(
            dorms = db.dorms.map { if (it.id == dormId) updated else it },
            assignments = db.assignments + (key to dormId),
        )
        persist()
        return updated
    }

    /** 把用户从所有宿舍里摘掉（后台「移出宿舍」）；返回原宿舍 id。 */
    @Synchronized
    fun detach(email: String): String? {
        val key = email.trim().lowercase()
        val former = dormIdOf(key) ?: return null
        detachInternal(key)
        persist()
        return former
    }

    /** 换一个新邀请码（旧码立刻失效）。 */
    @Synchronized
    fun rotateInvite(dormId: String): StoredDorm? =
        updateDorm(dormId) {
            it.copy(
                inviteCode = newInviteCode(),
                inviteCodeIssuedAt = OffsetDateTime.now().toString(),
            )
        }

    // ------------------------------------------------------------------ 多学期

    @Synchronized
    fun termsOf(dormId: String): List<StoredTerm> =
        db.dorms.firstOrNull { it.id == dormId }?.terms.orEmpty()

    @Synchronized
    fun addTerm(dormId: String, term: StoredTerm): StoredDorm? =
        updateDorm(dormId) { it.copy(terms = it.terms + term) }

    /** 整份替换（按 id 匹配）；宿舍或学期不存在返回 null。 */
    @Synchronized
    fun replaceTerm(dormId: String, term: StoredTerm): StoredDorm? {
        val dorm = db.dorms.firstOrNull { it.id == dormId } ?: return null
        if (dorm.terms.none { it.id == term.id }) return null
        return updateDorm(dormId) { it.copy(terms = it.terms.map { old -> if (old.id == term.id) term else old }) }
    }

    /** 删除一份学期；宿舍或学期不存在返回 null。 */
    @Synchronized
    fun deleteTerm(dormId: String, termId: String): StoredDorm? {
        val dorm = db.dorms.firstOrNull { it.id == dormId } ?: return null
        if (dorm.terms.none { it.id == termId }) return null
        return updateDorm(dormId) { it.copy(terms = it.terms.filterNot { old -> old.id == termId }) }
    }

    // ------------------------------------------------------------------ 邀请码有效期

    /**
     * 重新签发邀请码有效期：`inviteCodeIssuedAt` 改成当前时间，**邀请码字符串不动**。
     *
     * `ttlSeconds = null` → 永久有效。
     */
    @Synchronized
    fun reissueInvite(dormId: String, ttlSeconds: Long?): StoredDorm? =
        updateDorm(dormId) {
            it.copy(
                inviteCodeIssuedAt = OffsetDateTime.now().toString(),
                inviteCodeTtlSeconds = ttlSeconds,
            )
        }

    // ------------------------------------------------------------------ 内部

    private fun dormIdOf(email: String): String? =
        db.assignments.entries.firstOrNull { it.key.equals(email.trim(), ignoreCase = true) }?.value

    /** 从所有宿舍成员列表 + 归属映射里摘掉一个人（不落盘，调用方决定何时 persist）。 */
    private fun detachInternal(email: String) {
        val key = email.trim().lowercase()
        db = db.copy(
            dorms = db.dorms.map { dorm ->
                if (dorm.memberEmails.none { it.equals(key, ignoreCase = true) }) {
                    dorm
                } else {
                    val remaining = dorm.memberEmails.filterNot { it.equals(key, ignoreCase = true) }
                    dorm.copy(
                        memberEmails = remaining,
                        joinedAt = dorm.joinedAt.filterKeys { !it.equals(key, ignoreCase = true) },
                        // 宿舍长被移出时自动把最早加入的成员提上来，避免「有成员但没有宿舍长」
                        leaderEmail = if (dorm.leaderEmail.equals(key, ignoreCase = true)) {
                            remaining.firstOrNull().orEmpty()
                        } else {
                            dorm.leaderEmail
                        },
                    )
                }
            },
            assignments = db.assignments.filterKeys { !it.equals(key, ignoreCase = true) },
        )
    }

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

    /** 生成运营短编号：`D` + 6 位（同字符集，避免 I/O/0/1 看错）。 */
    private fun newUid(existing: Set<String>): String {
        val random = SecureRandom()
        val used = existing.map { it.uppercase() }.toSet()
        while (true) {
            val candidate = "D" + buildString {
                repeat(INVITE_LENGTH) { append(INVITE_CHARS[random.nextInt(INVITE_CHARS.length)]) }
            }
            if (candidate !in used) return candidate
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
        // 老数据迁移（幂等）：单学期 term → terms 一份；缺 id 的学期补 id；缺签发时间的邀请码用建宿舍时间；
        // 缺运营短编号（uid）的宿舍补一个，并保证库内唯一。
        val used = decoded.dorms.mapNotNull { it.uid.takeIf { uid -> uid.isNotBlank() } }.toMutableSet()
        val dorms = decoded.dorms.map { dorm ->
            val normalized = migrate(dorm)
            if (normalized.uid.isNotBlank()) {
                normalized
            } else {
                val uid = newUid(used)
                used += uid
                normalized.copy(uid = uid)
            }
        }
        return decoded.copy(dorms = dorms)
    }

    private fun migrate(dorm: StoredDorm): StoredDorm {
        val legacy = dorm.term
        val terms = when {
            dorm.terms.isNotEmpty() -> dorm.terms.map { if (it.id.isBlank()) it.copy(id = newTermId()) else it }
            legacy != null -> listOf(legacy.copy(id = legacy.id.ifBlank { newTermId() }))
            else -> emptyList()
        }
        return dorm.copy(
            terms = terms,
            term = null,
            inviteCodeIssuedAt = dorm.inviteCodeIssuedAt.ifBlank { dorm.createdAt },
        )
    }

    /** P18.1：清空全部宿舍（后台「清空所有数据」用）。 */
    @Synchronized
    fun reset() {
        db = DormDb()
        persist()
    }

    private fun persist() {
        val text = com.kernixdev.conest.server.http.ApiJson.json.encodeToString(DormDb.serializer(), db)
        StoreFiles.writeAtomically(file, text)
    }

    companion object {
        const val INVITE_LENGTH = 6

        /** 大写字母 + 数字，去掉易混淆的 I / O / 0 / 1。 */
        const val INVITE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        /** 生成学期 id：`term_<uuid8>`。 */
        fun newTermId(): String = "term_" + UUID.randomUUID().toString().replace("-", "").take(8)
    }
}

// ---------------------------------------------------------------------------------------------
// 学期排序 / 当前学期（宿舍与账单统计共用同一套规则，避免两处口径不一致）
// ---------------------------------------------------------------------------------------------

/**
 * 「当前学期」= `endDate` 最晚的那一份（同 `endDate` 再比 `startDate`、`id`，保证结果稳定）。
 *
 * 老接口 `GET /dorms/current/term` 与统计 `period=term` 缺省 `termId` 都用它。
 */
fun List<StoredTerm>.currentTerm(): StoredTerm? =
    maxWithOrNull(compareBy({ it.endDate }, { it.startDate }, { it.id }))

/** `GET /dorms/current/terms` 的固定顺序：`startDate` 升序（同起点按 `endDate`、`id`）。 */
fun List<StoredTerm>.sortedByStartDate(): List<StoredTerm> =
    sortedWith(compareBy({ it.startDate }, { it.endDate }, { it.id }))
