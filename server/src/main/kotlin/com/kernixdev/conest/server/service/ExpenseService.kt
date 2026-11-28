package com.kernixdev.conest.server.service

import com.kernixdev.conest.core.validation.ExpenseChain
import com.kernixdev.conest.core.validation.ExpenseCommitEntry
import com.kernixdev.conest.core.validation.ExpenseCommitPayload
import com.kernixdev.conest.core.validation.ExpenseValidation
import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.CreateExpenseBody
import com.kernixdev.conest.server.http.CurrencyTotalDto
import com.kernixdev.conest.server.http.ExpenseChangeDto
import com.kernixdev.conest.server.http.ExpenseCommitDto
import com.kernixdev.conest.server.http.ExpenseDto
import com.kernixdev.conest.server.http.ExpenseHistoryDto
import com.kernixdev.conest.server.http.ExpenseListDto
import com.kernixdev.conest.server.http.ExpenseSnapshotDto
import com.kernixdev.conest.server.http.ExpenseSplitDto
import com.kernixdev.conest.server.http.ExpenseSummaryDto
import com.kernixdev.conest.server.http.ExpenseVerifyDto
import com.kernixdev.conest.server.http.UpdateExpenseBody
import com.kernixdev.conest.server.store.DormStore
import com.kernixdev.conest.server.store.ExpenseStore
import com.kernixdev.conest.server.store.IdempotencyStore
import com.kernixdev.conest.server.store.ProfileStore
import com.kernixdev.conest.server.store.StoredCommit
import com.kernixdev.conest.server.store.StoredDorm
import com.kernixdev.conest.server.store.StoredExpense
import com.kernixdev.conest.server.store.UserIds
import com.kernixdev.conest.server.store.currentTerm
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.TemporalAdjusters

/**
 * 账单（`docs/api.md` §6 + `docs/expense-versions.md`）。
 *
 * 版本数据的写入只有这一处：**hash 与版本号一律服务端生成**，客户端只提交「改成什么」。
 * 哈希算法全部走 `:shared` 的 [ExpenseChain]（canonical + sha256 + 整链校验），本文件不重写。
 *
 * 字段规则（金额 / 币种 / 说明 / 类别 / 分摊）走 `:shared` 的 [ExpenseValidation]，
 * 保证「前端拦下的」与「服务端拒掉的」一致。
 */
class ExpenseService(
    private val dorms: DormStore,
    private val expenses: ExpenseStore,
    private val profiles: ProfileStore,
    private val idempotency: IdempotencyStore,
) {

    /** `GET /expenses`：`occurredAt` 倒序 → `createdAt` 倒序 → `id` 倒序，游标 `idx:<offset>`。 */
    fun list(viewerEmail: String, limit: Int, cursor: String?, tz: String): ExpenseListDto {
        val dorm = requireDorm(viewerEmail)
        val pageSize = limit.coerceIn(1, MAX_PAGE_SIZE)
        val offset = cursorOffset(cursor)
        val all = expenses.listOf(dorm.id)
        val page = all.drop(offset).take(pageSize)
        val consumed = offset + page.size
        return ExpenseListDto(
            items = page.map { it.toDto() },
            nextCursor = if (consumed < all.size) "$CURSOR_PREFIX$consumed" else null,
        )
    }

    /**
     * `POST /expenses`：写 `version = 1` 的创世 commit。
     *
     * `Idempotency-Key` 24h 内重放直接返回首次结果（幂等表落盘，重启后仍然有效）。
     */
    @Synchronized
    fun create(viewerEmail: String, idempotencyKey: String?, body: CreateExpenseBody): ExpenseDto {
        val dorm = requireDorm(viewerEmail)

        if (!idempotencyKey.isNullOrBlank()) {
            idempotency.find(idempotencyKey)?.let { existingId ->
                expenses.findById(existingId)?.let { return it.toDto() }
            }
        }

        ExpenseValidation.amountError(body.amountMinor)?.let { throw ApiException(ApiCodes.BAD_AMOUNT, it) }
        val currency = body.currency.trim().ifBlank { "CNY" }
        ExpenseValidation.currencyError(currency)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        val category = body.category.trim()
        ExpenseValidation.categoryError(category)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        val note = body.note.trim()
        ExpenseValidation.noteError(note)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }

        if (body.payerId.isBlank()) throw ApiException(ApiCodes.BAD_PARAM, "请选择付款人")
        val payerEmail = memberEmailOf(dorm, body.payerId)
            ?: throw ApiException(ApiCodes.NOT_MEMBER, "付款人不是本宿舍成员")
        val splitEmails = resolveSplitEmails(dorm, body.splitMemberIds)
        val occurredAt = normalizeOccurredAt(body.occurredAt)

        val now = OffsetDateTime.now().toString()
        val expenseId = expenses.nextId()
        val genesisPayload = ExpenseCommitPayload(
            expenseId = expenseId,
            version = 1,
            authorId = UserIds.of(viewerEmail),
            createdAt = now,
            op = OP_CREATE,
            fields = ExpenseChain.CREATE_FIELDS,
            prevHash = ExpenseChain.GENESIS_PREV_HASH,
            amountMinor = body.amountMinor,
            currency = currency,
            note = note,
            occurredAt = occurredAt,
            payerId = UserIds.of(payerEmail),
        )
        val headHash = ExpenseChain.hash(genesisPayload)
        val genesis = StoredCommit(
            version = 1,
            hash = headHash,
            prevHash = ExpenseChain.GENESIS_PREV_HASH,
            authorEmail = viewerEmail.trim().lowercase(),
            createdAt = now,
            op = OP_CREATE,
            fields = ExpenseChain.CREATE_FIELDS,
            amountMinor = body.amountMinor,
            currency = currency,
            note = note,
            occurredAt = occurredAt,
            payerId = UserIds.of(payerEmail),
        )

        val record = StoredExpense(
            id = expenseId,
            dormId = dorm.id,
            amountMinor = body.amountMinor,
            currency = currency,
            note = note,
            payerEmail = payerEmail,
            occurredAt = occurredAt,
            createdAt = now,
            updatedAt = now,
            version = 1,
            headHash = headHash,
            authorEmail = viewerEmail.trim().lowercase(),
            commits = listOf(genesis),
            category = category,
            splitEmails = splitEmails,
            status = STATUS_ACTIVE,
            lastOp = OP_CREATE,
        )
        expenses.add(record)
        if (!idempotencyKey.isNullOrBlank()) idempotency.put(idempotencyKey, expenseId)
        return record.toDto()
    }

    /** `GET /expenses/{id}`：别的宿舍的账一律 `3001`（不泄露存在性）。 */
    fun detail(viewerEmail: String, id: String): ExpenseDto {
        val dorm = requireDorm(viewerEmail)
        return requireExpense(id, dorm).toDto()
    }

    /**
     * `PATCH /expenses/{id}`：只有宿舍长（`3005`）；已作废 `3006`；版本不符 `3002`。
     *
     * 只比较**实际变化**的字段生成 `change.fields`（含 `category` / `splitMemberIds`）；
     * 没有任何变化就不写 commit，直接返回当前状态。
     */
    @Synchronized
    fun patch(
        viewerEmail: String,
        id: String,
        body: UpdateExpenseBody,
        rawBody: JsonObject,
    ): ExpenseDto {
        val dorm = requireDorm(viewerEmail)
        val record = requireExpense(id, dorm)

        // 客户端不得提交版本数据（docs/api.md §6.4：只有服务器能写版本数据）
        SERVER_ONLY_FIELDS.firstOrNull { it in rawBody }?.let { field ->
            throw ApiException(ApiCodes.BAD_PARAM, "请求体不能包含 $field，版本数据只由服务端生成")
        }

        requireLeader(dorm, viewerEmail, "只有宿舍长可以修改账单")
        if (record.status == STATUS_REVOKED) {
            throw ApiException(ApiCodes.EXPENSE_REVOKED, "这笔账已作废，不能再修改")
        }
        requireExpectedVersion(body.expectedVersion)
        if (body.expectedVersion != record.version) throw versionConflict(record)

        val newAmount = body.amountMinor ?: record.amountMinor
        ExpenseValidation.amountError(newAmount)?.let { throw ApiException(ApiCodes.BAD_AMOUNT, it) }
        val newCurrency = body.currency?.trim()?.ifBlank { record.currency } ?: record.currency
        ExpenseValidation.currencyError(newCurrency)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        val newNote = (body.note ?: record.note).trim()
        ExpenseValidation.noteError(newNote)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        val newCategory = body.category?.trim() ?: record.category
        ExpenseValidation.categoryError(newCategory)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }

        val newPayerEmail = when {
            body.payerId == null || body.payerId.isBlank() -> record.payerEmail
            body.payerId == UserIds.of(record.payerEmail) -> record.payerEmail
            else -> memberEmailOf(dorm, body.payerId)
                ?: throw ApiException(ApiCodes.NOT_MEMBER, "付款人不是本宿舍成员")
        }
        val newSplitEmails = body.splitMemberIds?.let { resolveSplitEmails(dorm, it) } ?: record.splitEmails
        val newOccurredAt = body.occurredAt?.takeIf { it.isNotBlank() }?.let { normalizeOccurredAt(it) }
            ?: record.occurredAt

        val changedFields = buildList {
            if (newAmount != record.amountMinor) add("amountMinor")
            if (newCurrency != record.currency) add("currency")
            if (newNote != record.note) add("note")
            if (newOccurredAt != record.occurredAt) add("occurredAt")
            if (!newPayerEmail.equals(record.payerEmail, ignoreCase = true)) add("payerId")
            if (newCategory != record.category) add("category")
            if (newSplitEmails != record.splitEmails) add("splitMemberIds")
        }.sorted()

        // 没有任何实际变化：不写 commit，返回当前状态（免得链上堆满空改）
        if (changedFields.isEmpty()) return record.toDto()

        val now = OffsetDateTime.now().toString()
        val version = record.version + 1
        val commit = commitOf(
            expenseId = record.id,
            version = version,
            op = OP_EDIT,
            fields = changedFields,
            prevHash = record.headHash,
            authorEmail = viewerEmail,
            createdAt = now,
            amountMinor = newAmount,
            currency = newCurrency,
            note = newNote,
            occurredAt = newOccurredAt,
            payerEmail = newPayerEmail,
        )
        val updated = record.copy(
            amountMinor = newAmount,
            currency = newCurrency,
            note = newNote,
            payerEmail = newPayerEmail,
            occurredAt = newOccurredAt,
            category = newCategory,
            splitEmails = newSplitEmails,
            updatedAt = now,
            version = version,
            headHash = commit.hash,
            lastOp = OP_EDIT,
            commits = record.commits + commit,
        )
        if (!expenses.replace(updated)) throw ApiException(ApiCodes.EXPENSE_NOT_FOUND, "账单不存在")
        return updated.toDto()
    }

    /**
     * `POST /expenses/{id}/revoke`：追加 `op = revoke`、`fields = []` 的 commit。
     *
     * 快照原样保留，`status = revoked`、`lastOp = revoke`，**不删任何 commit**。
     */
    @Synchronized
    fun revoke(viewerEmail: String, id: String, expectedVersion: Int): ExpenseDto {
        val dorm = requireDorm(viewerEmail)
        val record = requireExpense(id, dorm)
        requireLeader(dorm, viewerEmail, "只有宿舍长可以作废账单")
        if (record.status == STATUS_REVOKED) throw ApiException(ApiCodes.EXPENSE_REVOKED, "这笔账已经作废了")
        requireExpectedVersion(expectedVersion)
        if (expectedVersion != record.version) throw versionConflict(record)

        val now = OffsetDateTime.now().toString()
        val version = record.version + 1
        val commit = commitOf(
            expenseId = record.id,
            version = version,
            op = OP_REVOKE,
            fields = emptyList(),
            prevHash = record.headHash,
            authorEmail = viewerEmail,
            createdAt = now,
            amountMinor = record.amountMinor,
            currency = record.currency,
            note = record.note,
            occurredAt = record.occurredAt,
            payerEmail = record.payerEmail,
        )
        val updated = record.copy(
            updatedAt = now,
            version = version,
            headHash = commit.hash,
            status = STATUS_REVOKED,
            lastOp = OP_REVOKE,
            commits = record.commits + commit,
        )
        if (!expenses.replace(updated)) throw ApiException(ApiCodes.EXPENSE_NOT_FOUND, "账单不存在")
        return updated.toDto()
    }

    /**
     * `POST /expenses/{id}/restore`：撤销作废。
     *
     * 只有宿舍长（`3005`）；当前不是 revoked → `1001`（这笔账没有作废）；版本不符 → `3002`。
     * 追加 `op = restore`、`fields = []` 的 commit，`status = active`、`lastOp = restore`，
     * 历史里同时留着「作废」和「恢复」两条记录。
     */
    @Synchronized
    fun restore(viewerEmail: String, id: String, expectedVersion: Int): ExpenseDto {
        val dorm = requireDorm(viewerEmail)
        val record = requireExpense(id, dorm)
        requireLeader(dorm, viewerEmail, "只有宿舍长可以恢复账单")
        if (record.status != STATUS_REVOKED) {
            throw ApiException(ApiCodes.BAD_PARAM, "这笔账没有作废，不需要恢复")
        }
        requireExpectedVersion(expectedVersion)
        if (expectedVersion != record.version) throw versionConflict(record)

        val now = OffsetDateTime.now().toString()
        val version = record.version + 1
        val commit = commitOf(
            expenseId = record.id,
            version = version,
            op = OP_RESTORE,
            fields = emptyList(),
            prevHash = record.headHash,
            authorEmail = viewerEmail,
            createdAt = now,
            amountMinor = record.amountMinor,
            currency = record.currency,
            note = record.note,
            occurredAt = record.occurredAt,
            payerEmail = record.payerEmail,
        )
        val updated = record.copy(
            updatedAt = now,
            version = version,
            headHash = commit.hash,
            status = STATUS_ACTIVE,
            lastOp = OP_RESTORE,
            commits = record.commits + commit,
        )
        if (!expenses.replace(updated)) throw ApiException(ApiCodes.EXPENSE_NOT_FOUND, "账单不存在")
        return updated.toDto()
    }

    /** `GET /expenses/{id}/history`：默认 version 倒序，`order=asc` 升序。 */
    fun history(viewerEmail: String, id: String, limit: Int, cursor: String?, order: String?): ExpenseHistoryDto {
        val dorm = requireDorm(viewerEmail)
        val record = requireExpense(id, dorm)

        val ascending = record.commits.sortedBy { it.version }
        val ordered = if (order == "asc") ascending else ascending.reversed()
        val pageSize = limit.coerceIn(1, MAX_PAGE_SIZE)
        val offset = cursorOffset(cursor)
        val page = ordered.drop(offset).take(pageSize)
        val consumed = offset + page.size
        return ExpenseHistoryDto(
            items = page.map { it.toHistoryDto(record.id) },
            nextCursor = if (consumed < ordered.size) "$CURSOR_PREFIX$consumed" else null,
        )
    }

    /** `GET /expenses/{id}/verify`：用服务端存的**全部** commit 重算整条链。 */
    fun verify(viewerEmail: String, id: String): ExpenseVerifyDto {
        val dorm = requireDorm(viewerEmail)
        val record = requireExpense(id, dorm)

        val entries = record.commits.map { commit ->
            ExpenseCommitEntry(
                payload = ExpenseCommitPayload(
                    expenseId = record.id,
                    version = commit.version,
                    authorId = UserIds.of(commit.authorEmail),
                    createdAt = commit.createdAt,
                    op = commit.op,
                    fields = commit.fields,
                    prevHash = commit.prevHash,
                    amountMinor = commit.amountMinor,
                    currency = commit.currency,
                    note = commit.note,
                    occurredAt = commit.occurredAt,
                    payerId = commit.payerId,
                ),
                hash = commit.hash,
            )
        }
        val result = ExpenseChain.verify(record.id, entries)
        return ExpenseVerifyDto(
            valid = result.valid,
            checkedVersions = result.checkedVersions,
            brokenAtVersion = result.brokenAtVersion,
        )
    }

    /**
     * `GET /expenses/summary`：按币种汇总（不做汇率换算），已作废不计入。
     *
     * `week` 以周一为起点；`term` 用宿舍学期区间（可选 `termId` 指定某一份，缺省取「当前学期」
     * = `endDate` 最晚的一份），没有配置学期时回落本月 + `fallback = true`。
     * `termId` 给了但本宿舍没有这份学期 → `1001`「学期不存在」。
     */
    fun summary(viewerEmail: String, period: String, tz: String, termId: String? = null): ExpenseSummaryDto {
        val dorm = requireDorm(viewerEmail)
        val zone = runCatching { ZoneId.of(tz.ifBlank { "Asia/Shanghai" }) }.getOrDefault(ZoneId.systemDefault())
        val today = LocalDate.now(zone)

        var fallback = false
        val (start, end) = when (period) {
            "day" -> today to today
            "week" -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).let { monday -> monday to monday.plusDays(6) }
            "month" -> today.withDayOfMonth(1) to today.with(TemporalAdjusters.lastDayOfMonth())
            "year" -> LocalDate.of(today.year, 1, 1) to LocalDate.of(today.year, 12, 31)
            "term" -> {
                val terms = dorms.termsOf(dorm.id)
                val term = if (!termId.isNullOrBlank()) {
                    // 指定了某份学期：找不到就报错（不能悄悄回落到本月，否则统计口径会骗人）
                    terms.firstOrNull { it.id == termId }
                        ?: throw ApiException(ApiCodes.BAD_PARAM, "学期不存在")
                } else {
                    terms.currentTerm()
                }
                val termStart = term?.startDate?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                val termEnd = term?.endDate?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                if (termStart != null && termEnd != null && termStart.isBefore(termEnd)) {
                    termStart to termEnd
                } else {
                    // 没配置学期：回落本月并标记，客户端据此提示「按本月统计」
                    fallback = true
                    today.withDayOfMonth(1) to today.with(TemporalAdjusters.lastDayOfMonth())
                }
            }

            else -> throw ApiException(ApiCodes.BAD_PARAM, "不支持的统计周期")
        }

        val currencyOrder = ExpenseValidation.currencies
        val totals = expenses.listOf(dorm.id)
            .asSequence()
            .filter { it.status != STATUS_REVOKED }
            .mapNotNull { record ->
                val date = localDateOf(record.occurredAt, zone) ?: return@mapNotNull null
                if (date in start..end) record else null
            }
            .groupBy { it.currency }
            .map { (currency, list) ->
                CurrencyTotalDto(
                    currency = currency,
                    totalMinor = list.sumOf { it.amountMinor },
                    count = list.size,
                )
            }
            .sortedBy { total ->
                val index = currencyOrder.indexOf(total.currency)
                if (index < 0) Int.MAX_VALUE else index
            }

        return ExpenseSummaryDto(
            period = period,
            start = start.toString(),
            end = end.toString(),
            totals = totals,
            fallback = fallback,
        )
    }

    // ------------------------------------------------------------------ 内部：取数与校验

    private fun requireDorm(viewerEmail: String): StoredDorm =
        dorms.currentDormOf(viewerEmail) ?: throw ApiException(ApiCodes.NO_DORM, "还没有加入宿舍")

    private fun requireExpense(id: String, dorm: StoredDorm): StoredExpense =
        expenses.findById(id)?.takeIf { it.dormId == dorm.id }
            ?: throw ApiException(ApiCodes.EXPENSE_NOT_FOUND, "账单不存在")

    private fun requireLeader(dorm: StoredDorm, viewerEmail: String, message: String) {
        if (!dorm.leaderEmail.equals(viewerEmail.trim(), ignoreCase = true)) {
            throw ApiException(ApiCodes.NOT_LEADER, message)
        }
    }

    /** `expectedVersion` 必填（从 1 开始）；没带就是参数问题，不该被当成版本冲突。 */
    private fun requireExpectedVersion(expectedVersion: Int) {
        if (expectedVersion <= 0) {
            throw ApiException(ApiCodes.BAD_PARAM, "缺少 expectedVersion（客户端当前看到的版本号）")
        }
    }

    private fun versionConflict(record: StoredExpense): ApiException = ApiException(
        code = ApiCodes.VERSION_CONFLICT,
        message = "账单已被修改，请刷新后重试",
        data = buildJsonObject {
            put("latestVersion", record.version)
            put("latestHeadHash", record.headHash)
        },
    )

    private fun memberEmailOf(dorm: StoredDorm, memberId: String): String? =
        dorm.memberEmails.firstOrNull { UserIds.of(it) == memberId }

    /** 成员 id 列表 → 邮箱列表（去重保序）；任何一个不属于本宿舍就 `3004`。 */
    private fun resolveSplitEmails(dorm: StoredDorm, memberIds: List<String>): List<String> {
        if (memberIds.isEmpty()) return emptyList()
        return memberIds.distinct().map { memberId ->
            memberEmailOf(dorm, memberId)
                ?: throw ApiException(ApiCodes.NOT_MEMBER, "分摊成员里有不属于本宿舍的人")
        }
    }

    private fun cursorOffset(cursor: String?): Int {
        if (cursor.isNullOrBlank()) return 0
        return cursor.removePrefix(CURSOR_PREFIX).trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
    }

    private fun normalizeOccurredAt(raw: String): String {
        if (raw.isBlank()) return OffsetDateTime.now().toString()
        return try {
            OffsetDateTime.parse(raw).toString()
        } catch (_: DateTimeParseException) {
            throw ApiException(ApiCodes.BAD_PARAM, "记账时间格式不正确")
        }
    }

    private fun localDateOf(iso: String, zone: ZoneId): LocalDate? = runCatching {
        OffsetDateTime.parse(iso).atZoneSameInstant(zone).toLocalDate()
    }.getOrNull()

    /** 造一版 commit：canonical + hash 全部交给 `ExpenseChain`（不在这里重写哈希逻辑）。 */
    private fun commitOf(
        expenseId: String,
        version: Int,
        op: String,
        fields: List<String>,
        prevHash: String,
        authorEmail: String,
        createdAt: String,
        amountMinor: Long,
        currency: String,
        note: String,
        occurredAt: String,
        payerEmail: String,
    ): StoredCommit {
        val author = authorEmail.trim().lowercase()
        val payload = ExpenseCommitPayload(
            expenseId = expenseId,
            version = version,
            authorId = UserIds.of(author),
            createdAt = createdAt,
            op = op,
            fields = fields,
            prevHash = prevHash,
            amountMinor = amountMinor,
            currency = currency,
            note = note,
            occurredAt = occurredAt,
            payerId = UserIds.of(payerEmail),
        )
        return StoredCommit(
            version = version,
            hash = ExpenseChain.hash(payload),
            prevHash = prevHash,
            authorEmail = author,
            createdAt = createdAt,
            op = op,
            fields = fields,
            amountMinor = amountMinor,
            currency = currency,
            note = note,
            occurredAt = occurredAt,
            payerId = payload.payerId,
        )
    }

    // ------------------------------------------------------------------ 内部：出参映射

    private fun StoredExpense.toDto(): ExpenseDto = ExpenseDto(
        id = id,
        amountMinor = amountMinor,
        currency = currency,
        note = note,
        payerId = UserIds.of(payerEmail),
        payerName = profiles.displayName(payerEmail),
        occurredAt = occurredAt,
        createdAt = createdAt,
        updatedAt = updatedAt,
        version = version,
        headHash = headHash,
        historyCount = commits.size,
        status = status,
        lastOp = lastOp,
        category = category,
        splits = splitDtos(),
    )

    /** 分摊出参：按 `splitEmails` 顺序均分，余数从前往后各 +1 分（[ExpenseValidation.splitShares]）。 */
    private fun StoredExpense.splitDtos(): List<ExpenseSplitDto> {
        if (splitEmails.isEmpty()) return emptyList()
        val shares = ExpenseValidation.splitShares(amountMinor, splitEmails.size)
        return splitEmails.mapIndexed { index, email ->
            ExpenseSplitDto(
                memberId = UserIds.of(email),
                memberName = profiles.displayName(email),
                amountMinor = shares.getOrElse(index) { 0L },
            )
        }
    }

    private fun StoredCommit.toHistoryDto(expenseId: String): ExpenseCommitDto = ExpenseCommitDto(
        version = version,
        hash = hash,
        prevHash = prevHash,
        authorId = UserIds.of(authorEmail),
        authorName = profiles.displayName(authorEmail),
        createdAt = createdAt,
        change = ExpenseChangeDto(op = op, fields = fields),
        snapshot = ExpenseSnapshotDto(
            amountMinor = amountMinor,
            currency = currency,
            note = note,
            occurredAt = occurredAt,
            payerId = payerId,
        ),
    )

    private companion object {
        const val MAX_PAGE_SIZE = 100
        const val CURSOR_PREFIX = "idx:"
        const val STATUS_ACTIVE = "active"
        const val STATUS_REVOKED = "revoked"
        const val OP_CREATE = "create"
        const val OP_EDIT = "edit"
        const val OP_REVOKE = "revoke"
        const val OP_RESTORE = "restore"

        /** 客户端不能提交的版本数据（出现即 `1001`）。 */
        val SERVER_ONLY_FIELDS = listOf(
            "version",
            "hash",
            "prevHash",
            "authorId",
            "authorEmail",
            "createdAt",
            "expenseId",
        )
    }
}
