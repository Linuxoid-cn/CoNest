package com.kernixdev.conest.server.store

import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

/** 审计事件类型（客户端只读；服务端只有 append，没有任何修改/删除入口）。 */
object DormEventTypes {

    const val DORM_CREATED = "dorm.created"
    const val DORM_RENAMED = "dorm.renamed"
    const val DORM_LEADER_TRANSFERRED = "dorm.leader_transferred"
    const val DORM_MEMBER_REMOVED = "dorm.member_removed"
    const val DORM_INVITE_TTL_CHANGED = "dorm.invite_ttl_changed"
    const val TERM_CREATED = "term.created"
    const val TERM_UPDATED = "term.updated"
    const val TERM_DELETED = "term.deleted"

    /** 全部合法取值（`GET /dorms/current/audit?type=` 的过滤白名单）。 */
    val ALL: List<String> = listOf(
        DORM_CREATED,
        DORM_RENAMED,
        DORM_LEADER_TRANSFERRED,
        DORM_MEMBER_REMOVED,
        DORM_INVITE_TTL_CHANGED,
        TERM_CREATED,
        TERM_UPDATED,
        TERM_DELETED,
    )
}

/**
 * 一条宿舍管理审计事件。
 *
 * 契约字段：`id / type / actorId / actorName / targetId / targetName / detail / createdAt`；
 * 另外补 `dormId` / `dormName` 两个字段——审计按宿舍隔离（别人的宿舍看不到），
 * `/me/removed` 也要用它回显「被哪个宿舍移除」，所以必须落在事件里（宿舍改名后也不能变）。
 */
@Serializable
data class StoredDormEvent(
    val id: String,
    val dormId: String = "",
    val dormName: String = "",
    val type: String,
    val actorId: String = "",
    val actorName: String = "",
    val targetId: String = "",
    val targetName: String = "",
    val detail: String = "",
    val createdAt: String,
)

/** `dorm_events.json` 的顶层结构。 */
@Serializable
data class DormEventDb(
    val events: List<StoredDormEvent> = emptyList(),
)

/**
 * 宿舍管理审计日志（`<dataDir>/dorm_events.json`）：**append-only**。
 *
 * 只有 [append] 会写文件，没有 update / delete 方法——审计不可改，这是设计约束，不是遗漏。
 * 排序口径：`createdAt` 倒序，同一时间戳按写入顺序倒序（`withIndex` 兜底），保证分页稳定。
 */
class DormEventStore(dataDir: File) {

    private val file = File(dataDir, "dorm_events.json")

    private var db: DormEventDb = load()

    /** 追加一条事件并落盘（原子写）。 */
    @Synchronized
    fun append(
        dormId: String,
        dormName: String,
        type: String,
        actorEmail: String,
        actorName: String,
        targetEmail: String? = null,
        targetName: String = "",
        detail: String = "",
    ): StoredDormEvent {
        val event = StoredDormEvent(
            id = "evt_" + UUID.randomUUID().toString().replace("-", "").take(12),
            dormId = dormId,
            dormName = dormName,
            type = type,
            actorId = UserIds.of(actorEmail),
            actorName = actorName,
            targetId = targetEmail?.takeIf { it.isNotBlank() }?.let(UserIds::of).orEmpty(),
            targetName = targetName,
            detail = detail,
            createdAt = OffsetDateTime.now().toString(),
        )
        db = DormEventDb(events = db.events + event)
        persist()
        return event
    }

    /** 某宿舍的审计：`createdAt` 倒序，可选按 `type` 过滤，游标 `idx:<offset>`。 */
    @Synchronized
    fun page(
        dormId: String,
        type: String?,
        limit: Int,
        cursor: String?,
    ): Pair<List<StoredDormEvent>, String?> {
        val filtered = db.events
            .withIndex()
            .filter { it.value.dormId == dormId }
            .filter { type.isNullOrBlank() || it.value.type == type }
            .sortedWith(NEWEST_FIRST)
            .map { it.value }

        val offset = cursorOffset(cursor)
        val page = filtered.drop(offset).take(limit)
        val consumed = offset + page.size
        return page to if (consumed < filtered.size) "$CURSOR_PREFIX$consumed" else null
    }

    /** 某用户「被移除」的最近 [limit] 条事件（`targetId` = 该用户 id），倒序。 */
    @Synchronized
    fun removedFor(userId: String, limit: Int): List<StoredDormEvent> =
        db.events
            .withIndex()
            .filter { it.value.type == DormEventTypes.DORM_MEMBER_REMOVED && it.value.targetId == userId }
            .sortedWith(NEWEST_FIRST)
            .take(limit)
            .map { it.value }

    /** 全部宿舍的最近 [limit] 条事件（仪表盘用）。 */
    @Synchronized
    fun recent(limit: Int): List<StoredDormEvent> =
        db.events.withIndex().sortedWith(NEWEST_FIRST).take(limit).map { it.value }

    @Synchronized
    fun count(): Int = db.events.size

    // ------------------------------------------------------------------ 内部

    private fun cursorOffset(cursor: String?): Int {
        if (cursor.isNullOrBlank()) return 0
        return cursor.removePrefix(CURSOR_PREFIX).trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
    }

    private fun load(): DormEventDb {
        val text = StoreFiles.read(file) ?: return DormEventDb()
        val decoded = runCatching {
            com.kernixdev.conest.server.http.ApiJson.json.decodeFromString(DormEventDb.serializer(), text)
        }.getOrNull()
        if (decoded == null) {
            System.err.println("dorm_events.json 解析失败，按空审计日志启动（旧文件保留未覆盖）：${file.absolutePath}")
            return DormEventDb()
        }
        return decoded
    }

    private fun persist() {
        val text = com.kernixdev.conest.server.http.ApiJson.json.encodeToString(DormEventDb.serializer(), db)
        StoreFiles.writeAtomically(file, text)
    }

    private companion object {
        const val CURSOR_PREFIX = "idx:"

        fun instantOf(iso: String): Instant =
            runCatching { OffsetDateTime.parse(iso).toInstant() }.getOrDefault(Instant.EPOCH)

        /** `createdAt` 倒序 → 写入顺序倒序（同一时间戳也稳定）。 */
        val NEWEST_FIRST: Comparator<IndexedValue<StoredDormEvent>> =
            compareByDescending<IndexedValue<StoredDormEvent>> { instantOf(it.value.createdAt) }
                .thenByDescending { it.index }
    }
}
