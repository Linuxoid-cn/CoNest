package com.kernixdev.conest.server.store

import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

/** 运营后台的操作者身份（没有登录体系，这里是一个固定标记，写进链与审计里）。 */
object AdminActor {

    /** 写进 commit 的 `authorEmail`：与真实用户邮箱不冲突（不会有 `admin@conest.local` 的注册用户）。 */
    const val EMAIL = "admin@conest.local"

    /** 展示名。 */
    const val NAME = "系统管理员"
}

/** 运营后台动作类型（`GET /api/v1/admin/audit-ops?action=` 的过滤白名单）。 */
object AdminAuditActions {

    const val DORM_CREATE = "dorm.create"
    const val DORM_RENAME = "dorm.rename"
    const val DORM_NOTE = "dorm.note"
    const val DORM_ARCHIVE = "dorm.archive"
    const val DORM_RESTORE = "dorm.restore"
    const val DORM_MEMBER_ADD = "dorm.member.add"
    const val DORM_MEMBER_REMOVE = "dorm.member.remove"
    const val DORM_LEADER_TRANSFER = "dorm.leader.transfer"
    const val DORM_INVITE = "dorm.invite"
    const val USER_CREATE = "user.create"
    const val USER_UPDATE = "user.update"
    const val USER_DISABLE = "user.disable"
    const val USER_ENABLE = "user.enable"
    const val USER_PASSWORD = "user.password"
    const val USER_MOVE = "user.move"
    const val BILL_PATCH = "bill.patch"
    const val BILL_REVOKE = "bill.revoke"
    const val BILL_RESTORE = "bill.restore"
    const val BILL_REWRITE = "bill.rewrite"
    const val BILL_TAGS = "bill.tags"
    const val MAIL_CONFIG = "mail.config"
    const val MAIL_TEMPLATE = "mail.template"
    const val MAIL_TEST = "mail.test"
    const val MAIL_CODE = "mail.code"
    const val MAIL_INVALIDATE = "mail.invalidate"
    const val MAIL_CLEAR_LOGS = "mail.logs.clear"
    /** Web 终端执行命令（命令原文写进 summary，输出不落库）。 */
    const val TERMINAL_EXEC = "terminal.exec"

    val ALL: List<String> = listOf(
        DORM_CREATE, DORM_RENAME, DORM_NOTE, DORM_ARCHIVE, DORM_RESTORE, DORM_MEMBER_ADD, DORM_MEMBER_REMOVE,
        DORM_LEADER_TRANSFER, DORM_INVITE, USER_CREATE, USER_UPDATE, USER_DISABLE, USER_ENABLE,
        USER_PASSWORD, USER_MOVE, BILL_PATCH, BILL_REVOKE, BILL_RESTORE, BILL_REWRITE, BILL_TAGS,
        MAIL_CONFIG, MAIL_TEMPLATE, MAIL_TEST, MAIL_CODE, MAIL_INVALIDATE, MAIL_CLEAR_LOGS,
        TERMINAL_EXEC,
    )
}

/**
 * 一条运营后台操作留痕（`admin_audit.json`）。
 *
 * 与 `dorm_events.json` 的区别：那份是**宿舍内**给客户端看的业务审计；
 * 这份是**后台管理员**改数据用的，带 `before` / `after` 快照（JSON 字符串），
 * 用来回答「这条账原来是 ¥32，谁在什么时候改成 ¥35，理由是什么」。
 */
@Serializable
data class StoredAdminAudit(
    val id: String,
    val at: String,
    val action: String,
    /** `dorm` / `user` / `bill` / `mail` / `system`。 */
    val targetType: String,
    val targetId: String = "",
    val targetName: String = "",
    val summary: String = "",
    val before: String = "",
    val after: String = "",
    val actor: String = AdminActor.NAME,
    val ip: String = "",
    val requestId: String = "",
)

/** `admin_audit.json` 顶层结构。 */
@Serializable
data class AdminAuditDb(
    val entries: List<StoredAdminAudit> = emptyList(),
)

/**
 * 运营后台操作日志（`<dataDir>/admin_audit.json`）。
 *
 * 默认 append-only：后台改账必须留痕，包括「改了审计」这件事本身。
 * P16 起**超级管理员**可以改 `summary`、删单条、按 action/targetType 清空
 * （用户要求「审计可清空，不然越堆越多」）；清空动作本身会写一条 `audit.clear`。
 *
 * 排序：`at` 倒序 → 写入顺序倒序，分页游标 `idx:<offset>`。
 */
class AdminAuditStore(dataDir: File) {

    private val file = File(dataDir, "admin_audit.json")

    private var db: AdminAuditDb = load()

    @Synchronized
    fun append(
        action: String,
        targetType: String,
        targetId: String = "",
        targetName: String = "",
        summary: String = "",
        before: String = "",
        after: String = "",
        ip: String = "",
        requestId: String = "",
    ): StoredAdminAudit {
        val entry = StoredAdminAudit(
            id = "aa_" + UUID.randomUUID().toString().replace("-", "").take(12),
            at = OffsetDateTime.now().toString(),
            action = action,
            targetType = targetType,
            targetId = targetId,
            targetName = targetName,
            summary = summary,
            before = before,
            after = after,
            ip = ip,
            requestId = requestId,
        )
        db = AdminAuditDb(entries = db.entries + entry)
        persist()
        return entry
    }

    /** 分页：`at` 倒序；可按 `action` / `targetType` / 关键词过滤。 */
    @Synchronized
    fun page(
        limit: Int,
        cursor: String?,
        action: String?,
        targetType: String?,
        query: String?,
    ): Pair<List<StoredAdminAudit>, String?> {
        val needle = query?.trim()?.lowercase().orEmpty()
        val filtered = db.entries
            .withIndex()
            .filter { action.isNullOrBlank() || it.value.action == action }
            .filter { targetType.isNullOrBlank() || it.value.targetType == targetType }
            .filter { entry ->
                needle.isEmpty() || listOf(entry.value.targetName, entry.value.summary, entry.value.targetId,
                    entry.value.requestId, entry.value.action)
                    .any { it.lowercase().contains(needle) }
            }
            .sortedWith(NEWEST_FIRST)
            .map { it.value }

        val offset = cursorOffset(cursor)
        val page = filtered.drop(offset).take(limit.coerceIn(1, MAX_PAGE_SIZE))
        val consumed = offset + page.size
        return page to if (consumed < filtered.size) "$CURSOR_PREFIX$consumed" else null
    }

    @Synchronized
    fun count(): Int = db.entries.size

    @Synchronized
    fun countOf(action: String): Int = db.entries.count { it.action == action }

    @Synchronized
    fun recent(limit: Int): List<StoredAdminAudit> =
        db.entries.withIndex().sortedWith(NEWEST_FIRST).take(limit).map { it.value }

    /** P16：改一条的说明 / 动作名（超管）。 */
    @Synchronized
    fun update(id: String, summary: String? = null, action: String? = null): StoredAdminAudit? {
        val current = db.entries.firstOrNull { it.id == id } ?: return null
        val updated = current.copy(
            summary = summary?.takeIf { it.isNotBlank() } ?: current.summary,
            action = action?.trim()?.takeIf { it.isNotEmpty() } ?: current.action,
        )
        db = AdminAuditDb(entries = db.entries.map { if (it.id == id) updated else it })
        persist()
        return updated
    }

    /** P16：删一条。 */
    @Synchronized
    fun delete(id: String): Boolean {
        if (db.entries.none { it.id == id }) return false
        db = AdminAuditDb(entries = db.entries.filterNot { it.id == id })
        persist()
        return true
    }

    /** P16：清空（可按 action / targetType 过滤）；返回删掉多少条。 */
    @Synchronized
    fun clear(action: String? = null, targetType: String? = null): Int {
        val keep = db.entries.filter { entry ->
            val actionMatch = !action.isNullOrBlank() && entry.action != action
            val typeMatch = !targetType.isNullOrBlank() && entry.targetType != targetType
            // 只要命中任一过滤条件就保留（= 只删同时满足过滤的那些）
            (!action.isNullOrBlank() || !targetType.isNullOrBlank()) && (actionMatch || typeMatch)
        }
        val removed = db.entries.size - keep.size
        if (removed > 0) {
            db = AdminAuditDb(entries = keep)
            persist()
        }
        return removed
    }

    // ------------------------------------------------------------------ 内部

    private fun cursorOffset(cursor: String?): Int {
        if (cursor.isNullOrBlank()) return 0
        return cursor.removePrefix(CURSOR_PREFIX).trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
    }

    private fun load(): AdminAuditDb {
        val text = StoreFiles.read(file) ?: return AdminAuditDb()
        val decoded = runCatching {
            com.kernixdev.conest.server.http.ApiJson.json.decodeFromString(AdminAuditDb.serializer(), text)
        }.getOrNull()
        if (decoded == null) {
            System.err.println("admin_audit.json 解析失败，按空日志启动（旧文件保留未覆盖）：${file.absolutePath}")
            return AdminAuditDb()
        }
        return decoded
    }

    /** P18.1：清空全部运营审计（后台「清空所有数据」用；清空动作本身由调用方先写一条）。 */
    @Synchronized
    fun reset() {
        db = AdminAuditDb()
        persist()
    }

    private fun persist() {
        val text = com.kernixdev.conest.server.http.ApiJson.json.encodeToString(AdminAuditDb.serializer(), db)
        StoreFiles.writeAtomically(file, text)
    }

    private companion object {
        const val CURSOR_PREFIX = "idx:"
        const val MAX_PAGE_SIZE = 200

        fun instantOf(iso: String): Instant =
            runCatching { OffsetDateTime.parse(iso).toInstant() }.getOrDefault(Instant.EPOCH)

        val NEWEST_FIRST: Comparator<IndexedValue<StoredAdminAudit>> =
            compareByDescending<IndexedValue<StoredAdminAudit>> { instantOf(it.value.at) }
                .thenByDescending { it.index }
    }
}
