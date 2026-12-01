package com.kernixdev.conest.server.store

import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

/** 邮件日志事件类型（`GET /api/v1/admin/mail/logs?kind=` 的过滤白名单）。 */
object MailLogKinds {

    const val CODE_ISSUED = "code.issued"
    const val CODE_VERIFIED = "code.verified"
    const val CODE_REJECTED = "code.rejected"
    const val CODE_EXPIRED = "code.expired"
    const val CODE_LOCKED = "code.locked"
    const val CODE_INVALIDATED = "code.invalidated"
    const val MAIL_SENT = "mail.sent"
    const val MAIL_FAILED = "mail.failed"
    const val MAIL_TEST = "mail.test"
    const val CONFIG_UPDATED = "config.updated"
    const val TEMPLATE_UPDATED = "template.updated"

    val ALL: List<String> = listOf(
        CODE_ISSUED, CODE_VERIFIED, CODE_REJECTED, CODE_EXPIRED, CODE_LOCKED,
        CODE_INVALIDATED, MAIL_SENT, MAIL_FAILED, MAIL_TEST,
        CONFIG_UPDATED, TEMPLATE_UPDATED,
    )
}

/** 验证码状态：`active` 可用 / `used` 已用 / `expired` 过期 / `locked` 尝试过多 / `invalidated` 管理员作废。 */
object MailCodeStatus {
    const val ACTIVE = "active"
    const val USED = "used"
    const val EXPIRED = "expired"
    const val LOCKED = "locked"
    const val INVALIDATED = "invalidated"
}

/**
 * SMTP / 验证码策略（`mail.json` 的 `config` 段）。
 *
 * - [enabled] = false → **捕获模式**：不连 SMTP，只把生成的验证码写进日志，
 *   管理后台的邮箱页能直接看到，适合本地联调。
 * - [testMode] + [testTarget] → 所有验证码邮件都改投到这个地址（真实收件人仍记在日志里）。
 * - [acceptUniversalCode] → 额外接受万能码 `123456`（仅本地联调，默认关）。
 * - [exposeCodeInResponse] → `POST /auth/email/code` 出参回带 `devCode`（仅本地联调）。
 */
@Serializable
data class StoredMailConfig(
    val enabled: Boolean = false,
    val host: String = "",
    val port: Int = 465,
    /** `ssl`（465，隐式 TLS）/ `starttls`（587）/ `plain`（25，仅内网测试）。 */
    val security: String = "ssl",
    val username: String = "",
    val password: String = "",
    val fromAddress: String = "",
    val fromName: String = "CoNest",
    val replyTo: String = "",
    val testMode: Boolean = true,
    val testTarget: String = "",
    val codeLength: Int = 6,
    val codeTtlSeconds: Long = 600,
    val cooldownSeconds: Long = 60,
    val dailyLimitPerEmail: Int = 10,
    val maxAttempts: Int = 5,
    val acceptUniversalCode: Boolean = false,
    val exposeCodeInResponse: Boolean = true,
    val updatedAt: String = "",
)

/**
 * 邮件模板：`subject` / `text` / `html` 三段都支持占位符。
 *
 * 验证码位置由 `{{code}}` 标记（见 `MailTemplateRenderer`），改模板不用改代码。
 */
@Serializable
data class StoredMailTemplate(
    val subject: String = "【{{appName}}】验证码 {{code}}",
    val text: String = "你的验证码是 {{code}}，{{ttlMinutes}} 分钟内有效。\n用途：{{purposeLabel}}\n如非本人操作请忽略本邮件。",
    val html: String = """
        <div style="font-family:-apple-system,'PingFang SC',sans-serif;max-width:520px;margin:0 auto;padding:24px">
          <h2 style="font-size:18px;margin:0 0 12px">{{appName}} 邮箱验证</h2>
          <p style="color:#555;margin:0 0 16px">用途：{{purposeLabel}} · {{email}}</p>
          <div style="font:600 32px/1.2 ui-monospace,Consolas,monospace;letter-spacing:8px;
                      background:#f5f5f7;border-radius:10px;padding:18px 22px;text-align:center">{{code}}</div>
          <p style="color:#888;font-size:13px;margin:16px 0 0">{{ttlMinutes}} 分钟内有效，请勿转发给他人。</p>
        </div>
    """.trimIndent(),
    val updatedAt: String = "",
)

/** 一个验证码（`mail.json` 的 `codes` 段；只保留最近一批，过期会被清理）。 */
@Serializable
data class StoredMailCode(
    val id: String,
    val email: String,
    /** `register` / `login` / `reset` / `manual`。 */
    val purpose: String,
    val code: String,
    val issuedAt: String,
    val expiresAt: String,
    val attempts: Int = 0,
    val maxAttempts: Int = 5,
    val status: String = MailCodeStatus.ACTIVE,
    /** 实际投递地址（测试模式改投时与 [email] 不同）。 */
    val deliveredTo: String = "",
    val channel: String = "",
    val consumedAt: String? = null,
    val lastAttemptAt: String? = null,
)

/** 一条邮件/验证码日志（append-only，管理后台「邮箱系统」的大框直接读它）。 */
@Serializable
data class StoredMailLog(
    val id: String,
    val at: String,
    val kind: String,
    /** `info` / `success` / `warn` / `error`。 */
    val level: String = "info",
    val email: String = "",
    val deliveredTo: String = "",
    val purpose: String = "",
    val code: String = "",
    /** `smtp` / `capture` / `universal`。 */
    val channel: String = "",
    val result: String = "",
    val message: String = "",
    val ip: String = "",
    val requestId: String = "",
    val durationMs: Long = 0,
    val attempt: Int = 0,
)

/** `mail.json` 顶层结构。 */
@Serializable
data class MailDb(
    val config: StoredMailConfig = StoredMailConfig(),
    val template: StoredMailTemplate = StoredMailTemplate(),
    val codes: List<StoredMailCode> = emptyList(),
    val logs: List<StoredMailLog> = emptyList(),
)

/**
 * 邮件系统存储（`<dataDir>/mail.json`）：配置 + 模板 + 在途验证码 + 全量日志。
 *
 * 写路径只有本类，所有方法 `@Synchronized`；配合 `Main` 的单线程处理不会有并发写坏 JSON 的窗口。
 * 日志是 append-only 的**展示用**记录（不是审计凭据），超过 [LOG_CAP] 条时丢最旧的；
 * 验证码只保留最近 [CODE_CAP] 条，过期清理在建码/落盘时做。
 */
class MailStore(dataDir: File) {

    private val file = File(dataDir, "mail.json")

    private var db: MailDb = load()

    // ------------------------------------------------------------------ 配置 / 模板

    @Synchronized
    fun config(): StoredMailConfig = db.config

    @Synchronized
    fun template(): StoredMailTemplate = db.template

    @Synchronized
    fun updateConfig(transform: (StoredMailConfig) -> StoredMailConfig): StoredMailConfig {
        val updated = transform(db.config).copy(updatedAt = OffsetDateTime.now().toString())
        db = db.copy(config = updated)
        persist()
        return updated
    }

    @Synchronized
    fun updateTemplate(transform: (StoredMailTemplate) -> StoredMailTemplate): StoredMailTemplate {
        val updated = transform(db.template).copy(updatedAt = OffsetDateTime.now().toString())
        db = db.copy(template = updated)
        persist()
        return updated
    }

    // ------------------------------------------------------------------ 日志

    @Synchronized
    fun addLog(entry: StoredMailLog): StoredMailLog {
        val logs = (db.logs + entry).takeLast(LOG_CAP)
        db = db.copy(logs = logs)
        persist()
        return entry
    }

    /** 日志分页：`at` 倒序 → 写入顺序倒序；可按 `kind` / 邮箱 / 关键词过滤。 */
    @Synchronized
    fun logs(limit: Int, cursor: String?, kind: String?, email: String?, query: String?): Pair<List<StoredMailLog>, String?> {
        val needle = query?.trim()?.lowercase().orEmpty()
        val target = email?.trim()?.lowercase().orEmpty()
        val filtered = db.logs
            .withIndex()
            .filter { kind.isNullOrBlank() || it.value.kind == kind }
            .filter { target.isEmpty() || it.value.email.equals(target, ignoreCase = true) || it.value.deliveredTo.equals(target, ignoreCase = true) }
            .filter { entry ->
                needle.isEmpty() || listOf(entry.value.email, entry.value.deliveredTo, entry.value.code,
                    entry.value.message, entry.value.requestId, entry.value.ip)
                    .any { it.lowercase().contains(needle) }
            }
            .sortedWith(NEWEST_LOG_FIRST)
            .map { it.value }

        val offset = cursorOffset(cursor)
        val page = filtered.drop(offset).take(limit.coerceIn(1, MAX_PAGE_SIZE))
        val consumed = offset + page.size
        return page to if (consumed < filtered.size) "$CURSOR_PREFIX$consumed" else null
    }

    @Synchronized
    fun logCount(): Int = db.logs.size

    @Synchronized
    fun countLogs(kind: String): Int = db.logs.count { it.kind == kind }

    /** 从 [sinceMillis] 起某类日志的条数（后台「今日」统计）。 */
    @Synchronized
    fun countLogsSince(kind: String, sinceMillis: Long): Int =
        db.logs.count { it.kind == kind && instantOf(it.at).toEpochMilli() >= sinceMillis }

    /** 某类日志最近一条的时间（没有返回 null）。 */
    @Synchronized
    fun lastLogAt(kind: String): String? =
        db.logs.filter { it.kind == kind }.maxByOrNull { instantOf(it.at) }?.at

    /** 清空日志（可按 kind 只清一类）；返回删掉的条数。 */
    @Synchronized
    fun clearLogs(kind: String?): Int {
        val before = db.logs.size
        db = db.copy(logs = if (kind.isNullOrBlank()) emptyList() else db.logs.filterNot { it.kind == kind })
        persist()
        return before - db.logs.size
    }

    // ------------------------------------------------------------------ 验证码

    @Synchronized
    fun addCode(code: StoredMailCode): StoredMailCode {
        val kept = (db.codes + code).takeLast(CODE_CAP)
        db = db.copy(codes = kept)
        persist()
        return code
    }

    @Synchronized
    fun codeById(id: String): StoredMailCode? = db.codes.firstOrNull { it.id == id }

    /** 某邮箱某用途最近一个**未过期且仍 active** 的验证码。 */
    @Synchronized
    fun activeCode(email: String, purpose: String): StoredMailCode? =
        db.codes
            .filter { it.email.equals(email.trim(), ignoreCase = true) }
            .filter { purpose.isBlank() || it.purpose.equals(purpose, ignoreCase = true) }
            .filter { it.status == MailCodeStatus.ACTIVE }
            .maxByOrNull { instantOf(it.issuedAt) }

    /** 某邮箱某用途最近一条（不区分状态，用于冷却判定）。 */
    @Synchronized
    fun latestCode(email: String, purpose: String): StoredMailCode? =
        db.codes
            .filter { it.email.equals(email.trim(), ignoreCase = true) }
            .filter { purpose.isBlank() || it.purpose.equals(purpose, ignoreCase = true) }
            .maxByOrNull { instantOf(it.issuedAt) }

    @Synchronized
    fun replaceCode(code: StoredMailCode): StoredMailCode? {
        if (db.codes.none { it.id == code.id }) return null
        db = db.copy(codes = db.codes.map { if (it.id == code.id) code else it })
        persist()
        return code
    }

    /** 验证码列表：默认只看 active，`includeInactive = true` 时给最近的一批（倒序）。 */
    @Synchronized
    fun codes(includeInactive: Boolean, limit: Int): List<StoredMailCode> {
        val source = if (includeInactive) db.codes else db.codes.filter { it.status == MailCodeStatus.ACTIVE }
        return source.sortedByDescending { instantOf(it.issuedAt) }.take(limit.coerceIn(1, MAX_PAGE_SIZE))
    }

    @Synchronized
    fun countCodes(activeOnly: Boolean): Int =
        if (activeOnly) db.codes.count { it.status == MailCodeStatus.ACTIVE } else db.codes.size

    /** 某邮箱在 [sinceMillis] 之后签发过多少条验证码（日限流用）。 */
    @Synchronized
    fun countIssuedSince(email: String, sinceMillis: Long): Int =
        db.codes.count {
            it.email.equals(email.trim(), ignoreCase = true) && instantOf(it.issuedAt).toEpochMilli() >= sinceMillis
        }

    // ------------------------------------------------------------------ 内部

    private fun load(): MailDb {
        val text = StoreFiles.read(file) ?: return MailDb()
        val decoded = runCatching {
            com.kernixdev.conest.server.http.ApiJson.json.decodeFromString(MailDb.serializer(), text)
        }.getOrNull()
        if (decoded == null) {
            System.err.println("mail.json 解析失败，按默认邮件配置启动（旧文件保留未覆盖）：${file.absolutePath}")
            return MailDb()
        }
        // 只保留最近 CODE_CAP 条验证码；超过 1 天的终态验证码顺手清掉（省得文件越滚越大）
        val cutoff = Instant.now().minusSeconds(CODE_KEEP_SECONDS)
        val kept = decoded.codes
            .filter { it.status == MailCodeStatus.ACTIVE || instantOf(it.issuedAt).isAfter(cutoff) }
            .takeLast(CODE_CAP)
        return decoded.copy(codes = kept)
    }

    /** P18.1：清空在途验证码与日志（SMTP 配置与模板保留；后台「清空所有数据」用）。 */
    @Synchronized
    fun resetRuntime(): Int {
        val removed = db.codes.size + db.logs.size
        db = db.copy(codes = emptyList(), logs = emptyList())
        persist()
        return removed
    }

    private fun persist() {
        val text = com.kernixdev.conest.server.http.ApiJson.json.encodeToString(MailDb.serializer(), db)
        StoreFiles.writeAtomically(file, text)
    }

    private fun cursorOffset(cursor: String?): Int {
        if (cursor.isNullOrBlank()) return 0
        return cursor.removePrefix(CURSOR_PREFIX).trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
    }

    companion object {
        const val CODE_CAP = 500
        const val LOG_CAP = 3000
        private const val CODE_KEEP_SECONDS = 24 * 3600L
        private const val CURSOR_PREFIX = "idx:"
        private const val MAX_PAGE_SIZE = 200

        fun newId(prefix: String): String = prefix + UUID.randomUUID().toString().replace("-", "").take(12)

        fun instantOf(iso: String): Instant =
            runCatching { OffsetDateTime.parse(iso).toInstant() }.getOrDefault(Instant.EPOCH)

        val NEWEST_LOG_FIRST: Comparator<IndexedValue<StoredMailLog>> =
            compareByDescending<IndexedValue<StoredMailLog>> { instantOf(it.value.at) }
                .thenByDescending { it.index }
    }
}
