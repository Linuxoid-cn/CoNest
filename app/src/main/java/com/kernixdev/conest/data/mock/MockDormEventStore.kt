package com.kernixdev.conest.data.mock

import android.content.Context
import com.kernixdev.conest.core.net.AppJson
import kotlinx.serialization.Serializable
import java.io.File
import java.time.OffsetDateTime

/** Mock 的宿舍审计事件类型（与 `docs/api.md` §9 的 `type` 一一对应）。 */
object MockDormEventType {
    const val DORM_CREATED = "dorm.created"
    const val DORM_RENAMED = "dorm.renamed"
    const val DORM_LEADER_TRANSFERRED = "dorm.leader_transferred"
    const val DORM_MEMBER_REMOVED = "dorm.member_removed"
    const val DORM_INVITE_TTL_CHANGED = "dorm.invite_ttl_changed"
    const val TERM_CREATED = "term.created"
    const val TERM_UPDATED = "term.updated"
    const val TERM_DELETED = "term.deleted"
}

/**
 * 一条 Mock 审计事件。
 *
 * 存邮箱而不是 id：Mock 里用户 id = `MockUserIds.of(email)`，落盘用邮箱可读性更好，
 * 出参时再映射成 id / 昵称（与成员列表、账单付款人同一套映射）。
 */
@Serializable
data class MockDormEventRecord(
    val id: String,
    val dormId: String,
    /** 发生时的宿舍名（宿舍改名后旧事件仍然显示当时的名字）。 */
    val dormName: String,
    val type: String,
    val actorEmail: String,
    /** 被操作对象是「人」时填邮箱（移除成员）；否则为空串。 */
    val targetEmail: String = "",
    /** 被操作对象是「物」时的展示名（学期名等）。 */
    val targetName: String = "",
    /** 人类可读细节，例如 `"3 号楼 512" -> "3 号楼 512B"`。 */
    val detail: String = "",
    val createdAt: String,
)

/** Mock 审计事件库快照（append-only 语义：只往里加，不改不删）。 */
@Serializable
data class MockDormEventDb(
    val events: List<MockDormEventRecord> = emptyList(),
)

/**
 * Mock 阶段的「服务端审计日志表」，落盘到 `filesDir/mock_dorm_events.json`（P10）。
 *
 * 与真实服务端的 `server/data/dorm_events.json` 同构：宿舍的所有管理动作都由数据源追加一条，
 * 客户端只能读（`GET /dorms/current/audit`），没有任何写接口。
 *
 * `GET /me/removed` 也从这里取（该用户最近 5 条 `dorm.member_removed`），
 * 这样「被移出」的提示页与审计日志在 Mock 下永远是同一份事实。
 */
class MockDormEventStore(context: Context) {

    private val file = File(context.filesDir, MOCK_EVENT_FILE)
    private var db: MockDormEventDb = load()

    /**
     * 追加一条事件。
     *
     * @param targetEmail 被移除成员的邮箱（只有 `dorm.member_removed` 用）
     * @param targetName 被操作对象的名字（学期名等，可空）
     */
    fun append(
        dormId: String,
        dormName: String,
        type: String,
        actorEmail: String,
        targetEmail: String = "",
        targetName: String = "",
        detail: String = "",
        createdAt: String = OffsetDateTime.now().toString(),
    ): MockDormEventRecord {
        val event = MockDormEventRecord(
            id = nextId(),
            dormId = dormId,
            dormName = dormName,
            type = type,
            actorEmail = actorEmail,
            targetEmail = targetEmail,
            targetName = targetName,
            detail = detail,
            createdAt = createdAt,
        )
        db = db.copy(events = db.events + event)
        persist()
        return event
    }

    /** 某宿舍的事件，`createdAt` 倒序（同日按写入顺序倒序，保证「最新在最前」）。 */
    fun listOf(dormId: String, type: String? = null): List<MockDormEventRecord> =
        db.events
            .withIndex()
            .filter { (_, event) -> event.dormId == dormId }
            .filter { (_, event) -> type.isNullOrBlank() || event.type == type }
            .sortedWith(
                compareByDescending<IndexedValue<MockDormEventRecord>> { it.value.createdAt }
                    .thenByDescending { it.index },
            )
            .map { it.value }

    /** 某人最近被移出宿舍的事件（倒序，默认 5 条，`docs/api.md` §3.1）。 */
    fun removalsOf(email: String, limit: Int = REMOVED_LIMIT): List<MockDormEventRecord> =
        db.events
            .withIndex()
            .filter { (_, event) ->
                event.type == MockDormEventType.DORM_MEMBER_REMOVED &&
                    event.targetEmail.equals(email, ignoreCase = true)
            }
            .sortedWith(
                compareByDescending<IndexedValue<MockDormEventRecord>> { it.value.createdAt }
                    .thenByDescending { it.index },
            )
            .take(limit)
            .map { it.value }

    private fun nextId(): String {
        val stamp = System.currentTimeMillis()
        var candidate = "evt_$stamp"
        var suffix = 1
        while (db.events.any { it.id == candidate }) {
            candidate = "evt_${stamp}_$suffix"
            suffix += 1
        }
        return candidate
    }

    private fun load(): MockDormEventDb = runCatching {
        if (!file.exists()) {
            MockDormEventDb()
        } else {
            AppJson.decodeFromString(MockDormEventDb.serializer(), file.readText())
        }
    }.getOrDefault(MockDormEventDb())

    private fun persist() {
        runCatching { file.writeText(AppJson.encodeToString(MockDormEventDb.serializer(), db)) }
    }

    private companion object {
        const val MOCK_EVENT_FILE = "mock_dorm_events.json"
        const val REMOVED_LIMIT = 5
    }
}
