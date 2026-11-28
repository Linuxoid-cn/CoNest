package com.kernixdev.conest.data.mock

import android.content.Context
import com.kernixdev.conest.core.net.AppJson
import com.kernixdev.conest.core.validation.ExpenseChain
import com.kernixdev.conest.core.validation.ExpenseCommitPayload
import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime

/** Mock 里一版账单（= 一条 commit）。`authorEmail` / `payer...` 存邮箱，出参再映射成 id/昵称。 */
@Serializable
data class MockCommitRecord(
    val version: Int,
    val hash: String,
    val prevHash: String,
    val authorEmail: String,
    val createdAt: String,
    /** `create` / `edit`。 */
    val op: String,
    /** 本次实际变化的字段名，按字段名升序。 */
    val fields: List<String> = emptyList(),
    val amountMinor: Long,
    val currency: String,
    val note: String = "",
    val occurredAt: String,
    val payerId: String,
)

/**
 * Mock 里的「当前账单快照 + 链头」（`docs/expense-versions.md` §2）。
 *
 * 快照字段（金额/币种/说明/时间/付款人）与链头 `version`/`headHash` 冗余保存，
 * 列表/详情不用回放历史；`commits` 是只追加的版本日志。
 *
 * 类别（`category`）、分摊（`splitEmails`）、作废状态（`status`/`lastOp`）是**展示元数据**，
 * 不参与链哈希（链只覆盖五个快照字段），但每次变更都会写进 `change.fields`。
 */
@Serializable
data class MockExpenseRecord(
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
    /** 创建者（版本链 v1 的 author）。 */
    val authorEmail: String = "",
    val commits: List<MockCommitRecord> = emptyList(),
    /** 类别 apiValue；空串 = 未分类。 */
    val category: String = "",
    /** 参与分摊的成员邮箱；空列表 = 不分摊。 */
    val splitEmails: List<String> = emptyList(),
    /** `active` / `revoked`（作废不删除，历史与链一律保留）。 */
    val status: String = "active",
    /** 最后一版的动作：`create` / `edit` / `revoke`。 */
    val lastOp: String = "create",
)

/** Mock 的账单库快照。 */
@Serializable
data class MockExpenseDb(
    val expenses: List<MockExpenseRecord> = emptyList(),
)

/**
 * Mock 阶段的「服务端账单表」，落盘到 `filesDir/mock_expenses.json`
 * （与 `mock_profiles` / `mock_dorms` 同一种做法：重启后账单还在）。
 *
 * 排序固定为 `occurredAt` 倒序 → `createdAt` 倒序 → `id` 倒序，
 * 与 `docs/api.md` §6.1 一致；时间按 Instant 比较，不同时区偏移也能排对。
 */
class MockExpenseStore(context: Context) {

    private val file = File(context.filesDir, MOCK_EXPENSE_FILE)
    private var db: MockExpenseDb = MockExpenseDb()

    init {
        db = load()
    }

    fun add(record: MockExpenseRecord) {
        db = db.copy(expenses = db.expenses + record)
        persist()
    }

    /** 整体替换一条（编辑后快照 + 链头 + 新 commit 一起写）。 */
    fun replace(record: MockExpenseRecord): Boolean {
        if (db.expenses.none { it.id == record.id }) return false
        db = db.copy(expenses = db.expenses.map { if (it.id == record.id) record else it })
        persist()
        return true
    }

    fun findById(id: String): MockExpenseRecord? = db.expenses.firstOrNull { it.id == id }

    /**
     * 供 Mock 实时通道「造一笔室友的账」用（`MockRealtimeClient`）。
     *
     * 与 `POST /expenses` 走同一套创世 commit（同样的 `ExpenseChain` canonical 规则），
     * 所以造出来的账在详情页也能通过链校验，不会污染演示数据。
     */
    fun addGenerated(
        dormId: String,
        payerEmail: String,
        authorEmail: String,
        amountMinor: Long,
        note: String,
        category: String = "",
        currency: String = "CNY",
        splitEmails: List<String> = emptyList(),
    ): MockExpenseRecord {
        val now = OffsetDateTime.now().toString()
        val id = nextId()
        val payerId = MockUserIds.of(payerEmail)
        val payload = ExpenseCommitPayload(
            expenseId = id,
            version = 1,
            authorId = MockUserIds.of(authorEmail),
            createdAt = now,
            op = "create",
            fields = ExpenseChain.CREATE_FIELDS,
            prevHash = ExpenseChain.GENESIS_PREV_HASH,
            amountMinor = amountMinor,
            currency = currency,
            note = note,
            occurredAt = now,
            payerId = payerId,
        )
        val hash = ExpenseChain.hash(payload)
        val genesis = MockCommitRecord(
            version = 1,
            hash = hash,
            prevHash = payload.prevHash,
            authorEmail = authorEmail,
            createdAt = now,
            op = "create",
            fields = ExpenseChain.CREATE_FIELDS,
            amountMinor = amountMinor,
            currency = currency,
            note = note,
            occurredAt = now,
            payerId = payerId,
        )
        val record = MockExpenseRecord(
            id = id,
            dormId = dormId,
            amountMinor = amountMinor,
            currency = currency,
            note = note,
            payerEmail = payerEmail,
            occurredAt = now,
            createdAt = now,
            updatedAt = now,
            version = 1,
            headHash = hash,
            authorEmail = authorEmail,
            commits = listOf(genesis),
            category = category,
            splitEmails = splitEmails,
            lastOp = "create",
        )
        add(record)
        return record
    }

    /** 某宿舍的账单，按契约排序（最新在前）。 */
    fun listOf(dormId: String): List<MockExpenseRecord> =
        db.expenses.filter { it.dormId == dormId }.sortedWith(NEWEST_FIRST)

    /** 生成账单 id：时间戳 + 序号，避免同一毫秒内连点重复。 */
    fun nextId(): String {
        val stamp = System.currentTimeMillis()
        var candidate = "exp_$stamp"
        var suffix = 1
        while (db.expenses.any { it.id == candidate }) {
            candidate = "exp_${stamp}_$suffix"
            suffix += 1
        }
        return candidate
    }

    // ------------------------------------------------------------------ 落盘

    private fun load(): MockExpenseDb {
        val decoded = runCatching {
            if (!file.exists()) {
                MockExpenseDb()
            } else {
                AppJson.decodeFromString(MockExpenseDb.serializer(), file.readText())
            }
        }.getOrDefault(MockExpenseDb())

        // P5 的数据只有快照、没有 commit 日志：按当前快照补一条 v1 的创世 commit 并重算链头。
        // 同时把 `lastOp` 对齐到最后一版（老数据没有这个字段，默认 create 会让「改」徽标丢失）。
        val normalized = decoded.expenses.map { record ->
            val withGenesis = record.withGenesisCommit()
            val lastOp = withGenesis.commits.lastOrNull()?.op ?: withGenesis.lastOp
            if (record.commits.isNotEmpty() && lastOp == record.lastOp) record else withGenesis.copy(lastOp = lastOp)
        }
        if (normalized == decoded.expenses) return decoded
        val migrated = MockExpenseDb(normalized)
        write(migrated)
        return migrated
    }

    private fun persist() = write(db)

    private fun write(snapshot: MockExpenseDb) {
        runCatching { file.writeText(AppJson.encodeToString(MockExpenseDb.serializer(), snapshot)) }
    }

    private fun MockExpenseRecord.withGenesisCommit(): MockExpenseRecord {
        if (commits.isNotEmpty()) return this
        val author = authorEmail.ifBlank { payerEmail }
        val payerId = MockUserIds.of(payerEmail)
        val payload = ExpenseCommitPayload(
            expenseId = id,
            version = 1,
            authorId = MockUserIds.of(author),
            createdAt = createdAt,
            op = "create",
            fields = ExpenseChain.CREATE_FIELDS,
            prevHash = ExpenseChain.GENESIS_PREV_HASH,
            amountMinor = amountMinor,
            currency = currency,
            note = note,
            occurredAt = occurredAt,
            payerId = payerId,
        )
        val chainHash = ExpenseChain.hash(payload)
        val genesis = MockCommitRecord(
            version = 1,
            hash = chainHash,
            prevHash = payload.prevHash,
            authorEmail = author,
            createdAt = createdAt,
            op = "create",
            fields = ExpenseChain.CREATE_FIELDS,
            amountMinor = amountMinor,
            currency = currency,
            note = note,
            occurredAt = occurredAt,
            payerId = payerId,
        )
        return copy(
            authorEmail = author,
            version = 1,
            headHash = chainHash,
            commits = listOf(genesis),
            updatedAt = updatedAt.ifBlank { createdAt },
        )
    }

    private companion object {
        const val MOCK_EXPENSE_FILE = "mock_expenses.json"

        val NEWEST_FIRST: Comparator<MockExpenseRecord> =
            compareByDescending<MockExpenseRecord> { instantOf(it.occurredAt) }
                .thenByDescending { instantOf(it.createdAt) }
                .thenByDescending { it.id }

        fun instantOf(iso: String): Instant = runCatching {
            OffsetDateTime.parse(iso).toInstant()
        }.getOrDefault(Instant.EPOCH)
    }
}
