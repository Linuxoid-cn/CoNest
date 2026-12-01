package com.kernixdev.conest.server.store

import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime

/**
 * 一版 commit（版本链的一条，只追加不修改）。
 *
 * `payerId` 是用户 id（不是邮箱），与链哈希的 canonical 字段对齐；
 * `authorEmail` 落盘用邮箱，出参时再映射成 id（见 `UserIds`）。
 */
@Serializable
data class StoredCommit(
    val version: Int,
    val hash: String,
    val prevHash: String,
    val authorEmail: String,
    val createdAt: String,
    /** `create` / `edit` / `revoke` / `restore` / `admin_edit` / `admin_revoke` / `admin_restore`。 */
    val op: String,
    /** 本次实际变化的字段名，按字段名升序；`revoke` / `restore` 为空数组。 */
    val fields: List<String> = emptyList(),
    val amountMinor: Long,
    val currency: String,
    val note: String = "",
    val occurredAt: String,
    val payerId: String,
    /** `client`（宿舍长在 App 里操作）/ `admin`（运营后台操作）。 */
    val origin: String = "client",
    /** 后台操作的说明（为什么改）。 */
    val reason: String = "",
    /** 该版本的快照快照被后台重写并重算过链（链仍自洽，但不是原始值）。 */
    val rewritten: Boolean = false,
)

/**
 * 一条账单：**当前快照 + 链头 + 全部 commit**。
 *
 * 类别（`category`）、分摊（`splitEmails`）、作废状态（`status` / `lastOp`）属于展示元数据，
 * 不参与链哈希（链只覆盖金额/币种/说明/时间/付款人五项），但每次变更都写进 `change.fields`。
 *
 * P15 新增两组**不参与链哈希**的元数据：
 * - [attachments]：支付凭据 / 小票（图片或 ≤5 MB 的文件）；
 * - [settlement]：还款状态机（未还 → 待确认 → 已还）。
 */
@Serializable
data class StoredExpense(
    val id: String,
    val dormId: String,
    val amountMinor: Long,
    val currency: String,
    val note: String = "",
    val payerEmail: String,
    val occurredAt: String,
    val createdAt: String,
    val updatedAt: String,
    val version: Int = 1,
    val headHash: String = "",
    val authorEmail: String = "",
    val commits: List<StoredCommit> = emptyList(),
    val category: String = "",
    val splitEmails: List<String> = emptyList(),
    val status: String = "active",
    val lastOp: String = "create",
    /** 后台打的自由标签（例如 `待复核` / `已对账`；`admin-patched` 由服务端自动加）。 */
    val tags: List<String> = emptyList(),
    /** 后台改过几次（0 = 只有客户端操作）。 */
    val adminPatchCount: Int = 0,
    val adminEditedAt: String? = null,
    val adminEditedBy: String = "",
    /** 附件（凭据 / 小票），最多 6 个。 */
    val attachments: List<StoredAttachment> = emptyList(),
    /** 还款状态（默认未还）。 */
    val settlement: StoredSettlement = StoredSettlement(),
)

/** 账单附件（P15）：文件本体在 `FileStore`，这里只存展示信息 + 文件 id。 */
@Serializable
data class StoredAttachment(
    val id: String,
    val fileId: String,
    val name: String = "",
    val mime: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val uploadedByEmail: String = "",
    val createdAt: String = "",
)

/**
 * 还款状态（P15）。默认未还，付款人 = 垫付人。
 *
 * `unsettled` →（欠款人「我已转账」+ 凭据）`pending` →（付款人确认）`settled`
 * 付款人驳回则回到 `unsettled` 并留下原因。
 */
@Serializable
data class StoredSettlement(
    val status: String = "unsettled",
    val settledAt: String? = null,
    val settledByEmail: String = "",
    val requestedAt: String? = null,
    val requestedByEmail: String = "",
    val requestNote: String = "",
    val proofFileId: String = "",
    val proofName: String = "",
    val rejectReason: String = "",
    val rejectedAt: String? = null,
)

/** `expenses.json` 的顶层结构（字段名与需求文档一致）。 */
@Serializable
data class ExpenseDb(
    val expenses: List<StoredExpense> = emptyList(),
)

/**
 * 账单表（`<dataDir>/expenses.json`）：进程重启后账单与版本链都还在。
 *
 * 排序固定 `occurredAt` 倒序 → `createdAt` 倒序 → `id` 倒序（时间按 Instant 比较，
 * 不同时区偏移也能排对），与 `docs/api.md` §6.1 一致。
 */
class ExpenseStore(dataDir: File) {

    private val file = File(dataDir, "expenses.json")

    private var db: ExpenseDb = load()

    @Synchronized
    fun add(record: StoredExpense) {
        db = db.copy(expenses = db.expenses + record)
        persist()
    }

    /** 整体替换一条（编辑/作废/恢复后，快照 + 链头 + 新 commit 一起写）。 */
    @Synchronized
    fun replace(record: StoredExpense): Boolean {
        if (db.expenses.none { it.id == record.id }) return false
        db = db.copy(expenses = db.expenses.map { if (it.id == record.id) record else it })
        persist()
        return true
    }

    @Synchronized
    fun findById(id: String): StoredExpense? = db.expenses.firstOrNull { it.id == id }

    /** 账单总数（仪表盘计数用）。 */
    @Synchronized
    fun count(): Int = db.expenses.size

    /** 全部账单快照（只读，管理后台用，按契约倒序）。 */
    @Synchronized
    fun all(): List<StoredExpense> = db.expenses.sortedWith(NEWEST_FIRST)

    /** 全部账单的 commit 总数（仪表盘计数用）。 */
    @Synchronized
    fun commitCount(): Int = db.expenses.sumOf { it.commits.size }

    /** 某宿舍的账单，按契约排序（最新在前）。 */
    @Synchronized
    fun listOf(dormId: String): List<StoredExpense> =
        db.expenses.filter { it.dormId == dormId }.sortedWith(NEWEST_FIRST)

    /** 生成账单 id：`exp_` + 纳秒时间戳 + 短随机串，避免同一毫秒内连点重复。 */
    @Synchronized
    fun nextId(): String {
        val stamp = System.currentTimeMillis()
        val suffix = java.util.UUID.randomUUID().toString().replace("-", "").take(6)
        var candidate = "exp_${stamp}$suffix"
        var index = 1
        while (db.expenses.any { it.id == candidate }) {
            candidate = "exp_${stamp}${suffix}_$index"
            index += 1
        }
        return candidate
    }

    // ------------------------------------------------------------------ 内部

    private fun load(): ExpenseDb {
        val text = StoreFiles.read(file) ?: return ExpenseDb()
        val decoded = runCatching {
            com.kernixdev.conest.server.http.ApiJson.json.decodeFromString(ExpenseDb.serializer(), text)
        }.getOrNull()
        if (decoded == null) {
            System.err.println("expenses.json 解析失败，按空账单库启动（旧文件保留未覆盖）：${file.absolutePath}")
            return ExpenseDb()
        }
        return decoded
    }

    /** P18.1：清空全部账单与版本链（后台「清空所有数据」用）。 */
    @Synchronized
    fun reset() {
        db = ExpenseDb()
        persist()
    }

    private fun persist() {
        val text = com.kernixdev.conest.server.http.ApiJson.json.encodeToString(ExpenseDb.serializer(), db)
        StoreFiles.writeAtomically(file, text)
    }

    private companion object {

        val NEWEST_FIRST: Comparator<StoredExpense> =
            compareByDescending<StoredExpense> { instantOf(it.occurredAt) }
                .thenByDescending { instantOf(it.createdAt) }
                .thenByDescending { it.id }

        fun instantOf(iso: String): Instant =
            runCatching { OffsetDateTime.parse(iso).toInstant() }.getOrDefault(Instant.EPOCH)
    }
}
