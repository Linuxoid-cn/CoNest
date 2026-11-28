package com.kernixdev.conest.server.service

import com.kernixdev.conest.core.validation.ExpenseChain
import com.kernixdev.conest.core.validation.ExpenseCommitEntry
import com.kernixdev.conest.core.validation.ExpenseCommitPayload
import com.kernixdev.conest.core.validation.ExpenseValidation
import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.AttachFileBody
import com.kernixdev.conest.server.http.CreateExpenseBody
import com.kernixdev.conest.server.http.CurrencyTotalDto
import com.kernixdev.conest.server.http.DebtItemDto
import com.kernixdev.conest.server.http.DebtListDto
import com.kernixdev.conest.server.http.ExpenseAttachmentDto
import com.kernixdev.conest.server.http.ExpenseChangeDto
import com.kernixdev.conest.server.http.ExpenseCommitDto
import com.kernixdev.conest.server.http.ExpenseDto
import com.kernixdev.conest.server.http.ExpenseHistoryDto
import com.kernixdev.conest.server.http.ExpenseListDto
import com.kernixdev.conest.server.http.ExpenseSettlementDto
import com.kernixdev.conest.server.http.ExpenseSnapshotDto
import com.kernixdev.conest.server.http.ExpenseSplitDto
import com.kernixdev.conest.server.http.ExpenseSummaryDto
import com.kernixdev.conest.server.http.ExpenseVerifyDto
import com.kernixdev.conest.server.http.RepaymentItemDto
import com.kernixdev.conest.server.http.RepaymentOverviewDto
import com.kernixdev.conest.server.http.SettleRejectBody
import com.kernixdev.conest.server.http.SettleRequestBody
import com.kernixdev.conest.server.http.UpdateExpenseBody
import com.kernixdev.conest.server.store.AdminActor
import com.kernixdev.conest.server.store.DormEventStore
import com.kernixdev.conest.server.store.DormEventTypes
import com.kernixdev.conest.server.store.DormStore
import com.kernixdev.conest.server.store.ExpenseStore
import com.kernixdev.conest.server.store.FileStore
import com.kernixdev.conest.server.store.IdempotencyStore
import com.kernixdev.conest.server.store.ProfileStore
import com.kernixdev.conest.server.store.StoredAttachment
import com.kernixdev.conest.server.store.StoredCommit
import com.kernixdev.conest.server.store.StoredDorm
import com.kernixdev.conest.server.store.StoredExpense
import com.kernixdev.conest.server.store.StoredSettlement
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
    private val files: FileStore,
    private val events: DormEventStore,
) {

    /**
     * `GET /expenses`：`occurredAt` 倒序 → `createdAt` 倒序 → `id` 倒序，游标 `idx:<offset>`
     *
     * `settle`（P15）可按还款状态过滤：`unsettled`（未还）/`pending`（待确认）/`settled`（已还），
     * 空 = 不过滤。作废的账照常出现在列表里（客户端用删除线区分）。
     */
    fun list(viewerEmail: String, limit: Int, cursor: String?, tz: String, settle: String? = null): ExpenseListDto {
        val dorm = requireDorm(viewerEmail)
        val pageSize = limit.coerceIn(1, MAX_PAGE_SIZE)
        val offset = cursorOffset(cursor)
        val filter = settle?.trim()?.lowercase()?.takeIf { it in SETTLE_STATUSES }
        val all = expenses.listOf(dorm.id).filter { filter == null || it.settlement.status == filter }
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

        // P15：不传付款人 = 宿舍长垫付（默认垫付人就是宿舍长）；传了就必须是本宿舍成员
        val payerEmail = if (body.payerId.isBlank()) {
            dorm.leaderEmail
        } else {
            memberEmailOf(dorm, body.payerId)
                ?: throw ApiException(ApiCodes.NOT_MEMBER, "付款人不是本宿舍成员")
        }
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
        val inRange = expenses.listOf(dorm.id)
            .filter { it.status != STATUS_REVOKED }
            .mapNotNull { record ->
                val date = localDateOf(record.occurredAt, zone) ?: return@mapNotNull null
                if (date in start..end) record else null
            }

        fun totalsOf(records: List<StoredExpense>): List<CurrencyTotalDto> = records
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
            totals = totalsOf(inRange),
            fallback = fallback,
            // P15：同区间内「还没还」的合计与笔数，账单页顶部直接显示「这个月还欠 ¥x」
            unsettledTotals = totalsOf(inRange.filter { it.settlement.status == SETTLE_UNSETTLED }),
            pendingCount = inRange.count { it.settlement.status == SETTLE_PENDING },
            settledCount = inRange.count { it.settlement.status == SETTLE_SETTLED },
        )
    }

    // ------------------------------------------------------------------ P15：附件（支付凭据）

    /**
     * `POST /expenses/{id}/attachments`：把已上传的文件挂到账单上。
     *
     * 任何宿舍成员都能挂（付钱的人、垫付的人、被分摊的人都要能上传自己的转账截图）；
     * 只有上传者本人或宿舍长能删。附件**不写 commit**（属于展示元数据，和类别同级），
     * 但会写一条宿舍审计事件，事后能查到「谁在什么时候挂了什么」。
     */
    @Synchronized
    fun attach(viewerEmail: String, id: String, body: AttachFileBody): ExpenseDto {
        val dorm = requireDorm(viewerEmail)
        val record = requireExpense(id, dorm)
        if (record.status == STATUS_REVOKED) {
            throw ApiException(ApiCodes.EXPENSE_REVOKED, "已作废的账不能再挂附件")
        }
        if (record.attachments.size >= MAX_ATTACHMENTS) {
            throw ApiException(ApiCodes.ATTACHMENT_LIMIT, "一笔账最多 $MAX_ATTACHMENTS 个附件")
        }
        val file = files.find(body.fileId) ?: throw ApiException(ApiCodes.BAD_PARAM, "文件不存在或已过期")
        if (!file.uploaded) throw ApiException(ApiCodes.BAD_PARAM, "文件还没上传完成")
        if (file.sizeBytes > FileStore.MAX_BYTES) {
            throw ApiException(ApiCodes.FILE_TOO_LARGE, "文件不能超过 5 MB")
        }
        // 只能挂自己上传的文件（防止拿别人的私有文件 id 挂到自己宿舍的账上）
        if (!file.ownerEmail.equals(viewerEmail.trim(), ignoreCase = true)) {
            throw ApiException(ApiCodes.FORBIDDEN, "只能添加自己上传的文件")
        }
        val name = body.name.trim().ifBlank { file.name }
        val attachment = StoredAttachment(
            id = "att_" + java.util.UUID.randomUUID().toString().replace("-", "").take(10),
            fileId = file.id,
            name = name.take(FileStore.NAME_MAX),
            mime = file.mime,
            sizeBytes = file.sizeBytes,
            uploadedByEmail = viewerEmail.trim().lowercase(),
            createdAt = OffsetDateTime.now().toString(),
        )
        val updated = record.copy(
            attachments = record.attachments + attachment,
            updatedAt = attachment.createdAt,
        )
        if (!expenses.replace(updated)) throw ApiException(ApiCodes.EXPENSE_NOT_FOUND, "账单不存在")
        events.append(
            dormId = dorm.id,
            dormName = dorm.name,
            type = DormEventTypes.EXPENSE_ATTACHMENT_ADDED,
            actorEmail = viewerEmail,
            actorName = profiles.displayName(viewerEmail),
            detail = "给「${record.note.ifBlank { "未命名账单" }}」加了附件 ${attachment.name}",
        )
        return updated.toDto()
    }

    /** `DELETE /expenses/{id}/attachments/{attachmentId}`：上传者本人或宿舍长可删。 */
    @Synchronized
    fun detach(viewerEmail: String, id: String, attachmentId: String): ExpenseDto {
        val dorm = requireDorm(viewerEmail)
        val record = requireExpense(id, dorm)
        val attachment = record.attachments.firstOrNull { it.id == attachmentId }
            ?: throw ApiException(ApiCodes.NOT_FOUND, "附件不存在", status = 404)
        val isOwner = attachment.uploadedByEmail.equals(viewerEmail.trim(), ignoreCase = true)
        val isLeader = dorm.leaderEmail.equals(viewerEmail.trim(), ignoreCase = true)
        if (!isOwner && !isLeader) throw ApiException(ApiCodes.FORBIDDEN, "只有上传者或宿舍长能删除附件")
        val updated = record.copy(
            attachments = record.attachments.filterNot { it.id == attachmentId },
            updatedAt = OffsetDateTime.now().toString(),
        )
        if (!expenses.replace(updated)) throw ApiException(ApiCodes.EXPENSE_NOT_FOUND, "账单不存在")
        files.delete(attachment.fileId)
        events.append(
            dormId = dorm.id,
            dormName = dorm.name,
            type = DormEventTypes.EXPENSE_ATTACHMENT_REMOVED,
            actorEmail = viewerEmail,
            actorName = profiles.displayName(viewerEmail),
            detail = "删除了附件 ${attachment.name}",
        )
        return updated.toDto()
    }

    // ------------------------------------------------------------------ P15：还款状态

    /**
     * `POST /expenses/{id}/settle/request`：**欠款成员**提交还款申请（「我已转账」）。
     *
     * 规则（用户口径：成员提交 → 垫付人审核）：
     * - 只有**分摊到这笔账、且不是垫付人**的成员能提交 —— 垫付人不能给自己提交申请；
     * - 同一笔账同时只挂一份申请：别人已经提交、还在待审核时不能再抢一单；
     * - 已还清的不允许再发起；被驳回（回到 `unsettled`）后可以重新提交并换凭据。
     */
    @Synchronized
    fun requestSettle(viewerEmail: String, id: String, body: SettleRequestBody): ExpenseDto {
        val dorm = requireDorm(viewerEmail)
        val record = requireExpense(id, dorm)
        if (record.status == STATUS_REVOKED) throw ApiException(ApiCodes.EXPENSE_REVOKED, "已作废的账不用还款")
        val me = viewerEmail.trim().lowercase()
        val isPayer = record.payerEmail.equals(me, ignoreCase = true)
        if (isPayer) {
            throw ApiException(ApiCodes.FORBIDDEN, "这笔账是你垫付的，等成员提交还款申请后由你审核", 403)
        }
        if (!isParticipant(record, dorm, me)) {
            throw ApiException(ApiCodes.FORBIDDEN, "这笔账没有分摊给你，不用还款", 403)
        }
        if (record.settlement.status == SETTLE_SETTLED) {
            throw ApiException(ApiCodes.SETTLE_INVALID, "这笔账已经还清了")
        }
        if (record.settlement.status == SETTLE_PENDING &&
            !record.settlement.requestedByEmail.equals(me, ignoreCase = true)
        ) {
            throw ApiException(ApiCodes.SETTLE_INVALID, "已经有成员提交了还款申请，等垫付人审核")
        }
        val proof = body.proofFileId.trim().takeIf { it.isNotEmpty() }?.let { fileId ->
            val file = files.find(fileId) ?: throw ApiException(ApiCodes.BAD_PARAM, "凭据文件不存在或已过期")
            if (!file.uploaded) throw ApiException(ApiCodes.BAD_PARAM, "凭据还没上传完成")
            if (!file.ownerEmail.equals(viewerEmail.trim(), ignoreCase = true)) {
                throw ApiException(ApiCodes.FORBIDDEN, "只能上传自己的凭据")
            }
            file
        }
        val now = OffsetDateTime.now().toString()
        val settlement = record.settlement.copy(
            status = SETTLE_PENDING,
            requestedAt = now,
            requestedByEmail = me,
            requestNote = body.note.trim().take(NOTE_MAX),
            proofFileId = proof?.id.orEmpty(),
            proofName = proof?.name.orEmpty(),
            rejectReason = "",
            rejectedAt = null,
        )
        val updated = record.copy(settlement = settlement, updatedAt = now)
        if (!expenses.replace(updated)) throw ApiException(ApiCodes.EXPENSE_NOT_FOUND, "账单不存在")
        events.append(
            dormId = dorm.id,
            dormName = dorm.name,
            type = DormEventTypes.EXPENSE_SETTLE_REQUESTED,
            actorEmail = viewerEmail,
            actorName = profiles.displayName(viewerEmail),
            detail = "提交还款申请（${formatMinor(shareOf(record, dorm, me), record.currency)}），等待 " +
                "${profiles.displayName(record.payerEmail)} 审核",
        )
        return updated.toDto()
    }

    /**
     * `POST /expenses/{id}/settle/confirm`：**垫付人**审核通过，账单标记已还清。
     *
     * 只有垫付人（`payerEmail`）能审核；宿舍长也不行 —— 钱是垫付人自己掏的。
     * 必须存在待审核的还款申请（`pending`），不能凭空空确认一笔。
     */
    @Synchronized
    fun confirmSettle(viewerEmail: String, id: String): ExpenseDto {
        val dorm = requireDorm(viewerEmail)
        val record = requireExpense(id, dorm)
        if (record.status == STATUS_REVOKED) throw ApiException(ApiCodes.EXPENSE_REVOKED, "已作废的账不用还款")
        val isPayer = record.payerEmail.equals(viewerEmail.trim(), ignoreCase = true)
        if (!isPayer) throw ApiException(ApiCodes.FORBIDDEN, "只有这笔账的垫付人能审核还款申请", 403)
        if (record.settlement.status == SETTLE_SETTLED) {
            throw ApiException(ApiCodes.SETTLE_INVALID, "这笔账已经还清了")
        }
        if (record.settlement.status != SETTLE_PENDING) {
            throw ApiException(ApiCodes.SETTLE_INVALID, "还没有成员提交还款申请，不能确认收款")
        }
        val now = OffsetDateTime.now().toString()
        val settlement = record.settlement.copy(
            status = SETTLE_SETTLED,
            settledAt = now,
            settledByEmail = viewerEmail.trim().lowercase(),
            rejectReason = "",
            rejectedAt = null,
        )
        val updated = record.copy(settlement = settlement, updatedAt = now)
        if (!expenses.replace(updated)) throw ApiException(ApiCodes.EXPENSE_NOT_FOUND, "账单不存在")
        events.append(
            dormId = dorm.id,
            dormName = dorm.name,
            type = DormEventTypes.EXPENSE_SETTLE_CONFIRMED,
            actorEmail = viewerEmail,
            actorName = profiles.displayName(viewerEmail),
            detail = "审核通过 ${profiles.displayName(settlement.requestedByEmail)} 的还款申请，账单标记已还清",
        )
        return updated.toDto()
    }

    /** `POST /expenses/{id}/settle/reject`：垫付人驳回还款申请（附原因），回到未还。 */
    @Synchronized
    fun rejectSettle(viewerEmail: String, id: String, body: SettleRejectBody): ExpenseDto {
        val dorm = requireDorm(viewerEmail)
        val record = requireExpense(id, dorm)
        val isPayer = record.payerEmail.equals(viewerEmail.trim(), ignoreCase = true)
        if (!isPayer) throw ApiException(ApiCodes.FORBIDDEN, "只有这笔账的垫付人能驳回还款申请", 403)
        if (record.settlement.status != SETTLE_PENDING) {
            throw ApiException(ApiCodes.SETTLE_INVALID, "这笔账现在没有待审核的还款申请")
        }
        val now = OffsetDateTime.now().toString()
        val settlement = record.settlement.copy(
            status = SETTLE_UNSETTLED,
            rejectReason = body.reason.trim().take(NOTE_MAX).ifBlank { "没有收到这笔转账" },
            rejectedAt = now,
        )
        val updated = record.copy(settlement = settlement, updatedAt = now)
        if (!expenses.replace(updated)) throw ApiException(ApiCodes.EXPENSE_NOT_FOUND, "账单不存在")
        events.append(
            dormId = dorm.id,
            dormName = dorm.name,
            type = DormEventTypes.EXPENSE_SETTLE_REJECTED,
            actorEmail = viewerEmail,
            actorName = profiles.displayName(viewerEmail),
            detail = "驳回了还款申请：${settlement.rejectReason}",
        )
        return updated.toDto()
    }

    // ------------------------------------------------------------------ 还款中心（主页「还款」）

    /**
     * `GET /settlements/mine`：主页还款页需要的全部数据，一次拉完。
     *
     * 三个方向：
     * - `pay`：**我该还的**（别人垫付、我分摊到了、还没提交申请）；
     * - `review`：**等我审核的**（我垫付、别人提交了还款申请）；
     * - `waiting`：**我提交的**（已提交、等垫付人审核）。
     *
     * `myShareMinor` 是这笔账里我这一份（按分摊人头均分，垫付人自己那份不算欠款）。
     */
    fun repayments(viewerEmail: String): RepaymentOverviewDto {
        val dorm = requireDorm(viewerEmail)
        val me = viewerEmail.trim().lowercase()
        val items = expenses.listOf(dorm.id)
            .asSequence()
            .filter { it.status != STATUS_REVOKED }
            .mapNotNull { bill ->
                val isPayer = bill.payerEmail.equals(me, ignoreCase = true)
                val myShare = if (!isPayer && isParticipant(bill, dorm, me)) shareOf(bill, dorm, me) else 0L
                val pending = bill.settlement.status == SETTLE_PENDING
                val direction = when {
                    pending && isPayer -> "review"
                    pending && bill.settlement.requestedByEmail.equals(me, ignoreCase = true) -> "waiting"
                    bill.settlement.status == SETTLE_UNSETTLED && !isPayer && myShare > 0 -> "pay"
                    else -> null
                } ?: return@mapNotNull null
                RepaymentItemDto(
                    expenseId = bill.id,
                    note = bill.note,
                    currency = bill.currency,
                    amountMinor = bill.amountMinor,
                    myShareMinor = myShare,
                    payerId = UserIds.of(bill.payerEmail),
                    payerName = profiles.displayName(bill.payerEmail),
                    payerPayQrUrl = profiles.payQrOf(bill.payerEmail),
                    status = bill.settlement.status,
                    direction = direction,
                    occurredAt = bill.occurredAt,
                    requestedAt = bill.settlement.requestedAt,
                    requestedByName = profiles.displayName(bill.settlement.requestedByEmail),
                    requestNote = bill.settlement.requestNote,
                    proofUrl = bill.settlement.proofFileId.takeIf { it.isNotBlank() }?.let(files::publicPath),
                    rejectReason = bill.settlement.rejectReason,
                )
            }
            .sortedWith(compareBy<RepaymentItemDto> { it.direction != "review" }.thenByDescending { it.occurredAt })
            .toList()

        val owes = LinkedHashMap<String, LongArray>()
        items.filter { it.direction == "pay" }.forEach { item ->
            val slot = owes.getOrPut(item.currency) { LongArray(2) }
            slot[0] += item.myShareMinor
            slot[1] += 1
        }

        return RepaymentOverviewDto(
            items = items,
            owesTotals = owes.map { (currency, value) ->
                CurrencyTotalDto(currency = currency, totalMinor = value[0], count = value[1].toInt())
            },
            toPayCount = items.count { it.direction == "pay" },
            toReviewCount = items.count { it.direction == "review" },
            waitingCount = items.count { it.direction == "waiting" },
        )
    }

    // ------------------------------------------------------------------ P16：谁欠谁 / 催收

    /**
     * `GET /expenses/debts`：把**未还**的账单按分摊人头拆成「谁欠谁多少」。
     *
     * 口径与账单页一致：有分摊就按分摊人头，没分摊就按「宿舍其余成员」人均分；
     * 付款人自己那一份不算欠款。已还清（`settled`）和已作废的不计入。
     */
    fun debts(viewerEmail: String): DebtListDto {
        val dorm = requireDorm(viewerEmail)
        val unpaid = expenses.listOf(dorm.id).filter {
            it.status != STATUS_REVOKED && it.settlement.status != SETTLE_SETTLED
        }
        data class Key(val from: String, val to: String, val currency: String)
        val totals = LinkedHashMap<Key, LongArray>() // [amountMinor, count]

        unpaid.forEach { bill ->
            val participants = bill.splitEmails.ifEmpty {
                dorm.memberEmails.filterNot { it.equals(bill.payerEmail, ignoreCase = true) }
            }
            if (participants.isEmpty()) return@forEach
            val shares = ExpenseValidation.splitShares(bill.amountMinor, participants.size)
            participants.forEachIndexed { index, email ->
                if (email.equals(bill.payerEmail, ignoreCase = true)) return@forEachIndexed
                val key = Key(from = email.lowercase(), to = bill.payerEmail.lowercase(), currency = bill.currency)
                val slot = totals.getOrPut(key) { LongArray(2) }
                slot[0] += shares.getOrElse(index) { 0L }
                slot[1] += 1
            }
        }

        return DebtListDto(
            items = totals.map { (key, value) ->
                DebtItemDto(
                    fromMemberId = UserIds.of(key.from),
                    fromName = profiles.displayName(key.from),
                    toMemberId = UserIds.of(key.to),
                    toName = profiles.displayName(key.to),
                    currency = key.currency,
                    amountMinor = value[0],
                    count = value[1].toInt(),
                )
            }.sortedByDescending { it.amountMinor },
        )
    }

    /**
     * `POST /expenses/{id}/remind`：一键催收。
     *
     * 服务端没有推送通道，所以这里做的是「留痕 + 让对方下次打开能看到」：
     * 写一条宿舍审计（`expense.reminded`），返回最新账单。
     */
    @Synchronized
    fun remind(viewerEmail: String, id: String): ExpenseDto {
        val dorm = requireDorm(viewerEmail)
        val record = requireExpense(id, dorm)
        if (record.status == STATUS_REVOKED) throw ApiException(ApiCodes.EXPENSE_REVOKED, "已作废的账不用催收")
        if (record.settlement.status == SETTLE_SETTLED) {
            throw ApiException(ApiCodes.SETTLE_INVALID, "这笔账已经还清了")
        }
        if (record.payerEmail.equals(viewerEmail.trim(), ignoreCase = true)) {
            throw ApiException(ApiCodes.BAD_PARAM, "自己垫付的账不用催自己")
        }
        events.append(
            dormId = dorm.id,
            dormName = dorm.name,
            type = DormEventTypes.EXPENSE_REMINDED,
            actorEmail = viewerEmail,
            actorName = profiles.displayName(viewerEmail),
            detail = "催收「${record.note.ifBlank { "未命名账单" }}」：" +
                "请还给 ${profiles.displayName(record.payerEmail)}",
        )
        return record.toDto()
    }

    // ------------------------------------------------------------------ 内部：取数与校验
    private fun requireDorm(viewerEmail: String): StoredDorm =
        dorms.currentDormOf(viewerEmail) ?: throw ApiException(ApiCodes.NO_DORM, "还没有加入宿舍")

    private fun requireExpense(id: String, dorm: StoredDorm): StoredExpense =
        expenses.findById(id)?.takeIf { it.dormId == dorm.id }
            ?: throw ApiException(ApiCodes.EXPENSE_NOT_FOUND, "账单不存在")

    /**
     * 这个人在这笔账里是不是「欠款成员」= 分摊到了、且不是垫付人。
     *
     * 没有填分摊时，口径与 `debts()` 一致：宿舍里除垫付人之外的所有人都算。
     */
    private fun isParticipant(record: StoredExpense, dorm: StoredDorm, email: String): Boolean {
        val me = email.trim()
        if (record.payerEmail.equals(me, ignoreCase = true)) return false
        val participants = record.splitEmails.ifEmpty {
            dorm.memberEmails.filterNot { it.equals(record.payerEmail, ignoreCase = true) }
        }
        return participants.any { it.equals(me, ignoreCase = true) }
    }

    /** 我在这笔账里该还多少（分摊人头均分，余数从前往后各 +1 分）。 */
    private fun shareOf(record: StoredExpense, dorm: StoredDorm, email: String): Long {
        val participants = record.splitEmails.ifEmpty {
            dorm.memberEmails.filterNot { it.equals(record.payerEmail, ignoreCase = true) }
        }
        if (participants.isEmpty()) return 0L
        val index = participants.indexOfFirst { it.equals(email.trim(), ignoreCase = true) }
        if (index < 0) return 0L
        return ExpenseValidation.splitShares(record.amountMinor, participants.size).getOrElse(index) { 0L }
    }

    /** 金额展示：整数「分」→ `¥12.34`（只用于审计文案，不参与任何计算）。 */
    private fun formatMinor(amountMinor: Long, currency: String): String {
        val symbol = when (currency.uppercase()) {
            "CNY", "RMB" -> "¥"
            "USD" -> "$"
            "EUR" -> "€"
            "JPY" -> "¥"
            "GBP" -> "£"
            else -> "$currency "
        }
        val sign = if (amountMinor < 0) "-" else ""
        val abs = kotlin.math.abs(amountMinor)
        return "$sign$symbol${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
    }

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
        settlement = settlement.toDto(),
        attachments = attachments.map { it.toDto() },
    )

    /** 还款状态出参：邮箱转成 id + 昵称，附件的文件 id 换成带签名的相对路径。 */
    private fun StoredSettlement.toDto(): ExpenseSettlementDto = ExpenseSettlementDto(
        status = status,
        settledAt = settledAt,
        settledByEmail = settledByEmail,
        settledByName = settledByEmail.takeIf { it.isNotBlank() }?.let(profiles::displayName).orEmpty(),
        requestedAt = requestedAt,
        requestedByEmail = requestedByEmail,
        requestedByName = requestedByEmail.takeIf { it.isNotBlank() }?.let(profiles::displayName).orEmpty(),
        requestNote = requestNote,
        proofUrl = proofFileId.takeIf { it.isNotBlank() }?.let(files::publicPath),
        proofName = proofName,
        rejectReason = rejectReason,
        rejectedAt = rejectedAt,
    )

    private fun StoredAttachment.toDto(): ExpenseAttachmentDto = ExpenseAttachmentDto(
        id = id,
        name = name,
        mime = mime,
        sizeBytes = sizeBytes,
        url = files.publicPath(fileId),
        uploadedByEmail = uploadedByEmail,
        uploadedByName = profiles.displayName(uploadedByEmail),
        createdAt = createdAt,
        isImage = FileStore.isImage(mime),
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

    /**
     * 版本历史出参：`origin` 区分「用户自己操作」与「管理后台远程操作」，
     * 后台写的那一版作者固定显示「系统管理员」（不落到 `admin@conest.local` 的前缀）。
     */
    private fun StoredCommit.toHistoryDto(expenseId: String): ExpenseCommitDto = ExpenseCommitDto(
        version = version,
        hash = hash,
        prevHash = prevHash,
        authorId = UserIds.of(authorEmail),
        authorName = if (authorEmail.equals(AdminActor.EMAIL, ignoreCase = true)) {
            AdminActor.NAME
        } else {
            profiles.displayName(authorEmail)
        },
        createdAt = createdAt,
        origin = origin.ifBlank { "user" },
        reason = reason,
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

        /** P15：还款状态取值与上限。 */
        const val SETTLE_UNSETTLED = "unsettled"
        const val SETTLE_PENDING = "pending"
        const val SETTLE_SETTLED = "settled"
        val SETTLE_STATUSES = setOf(SETTLE_UNSETTLED, SETTLE_PENDING, SETTLE_SETTLED)

        /** 单笔账单最多 6 个附件（凭据 + 小票够用了，再多说明该拆账）。 */
        const val MAX_ATTACHMENTS = 6

        /** 留言 / 驳回原因长度上限。 */
        const val NOTE_MAX = 200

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
