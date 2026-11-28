package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.CreateDormBody
import com.kernixdev.conest.server.http.CreateTermBody
import com.kernixdev.conest.server.http.DormAuditDto
import com.kernixdev.conest.server.http.DormDto
import com.kernixdev.conest.server.http.DormEventDto
import com.kernixdev.conest.server.http.DormMemberDto
import com.kernixdev.conest.server.http.InviteTtlBody
import com.kernixdev.conest.server.http.JoinDormBody
import com.kernixdev.conest.server.http.MemberListDto
import com.kernixdev.conest.server.http.PatchTermBody
import com.kernixdev.conest.server.http.RemovedDormDto
import com.kernixdev.conest.server.http.RemovedDormListDto
import com.kernixdev.conest.server.http.RenameDormBody
import com.kernixdev.conest.server.http.TermDto
import com.kernixdev.conest.server.http.TermListDto
import com.kernixdev.conest.server.http.TransferLeaderBody
import com.kernixdev.conest.server.http.UpdateTermBody
import com.kernixdev.conest.server.store.DormEventStore
import com.kernixdev.conest.server.store.DormEventTypes
import com.kernixdev.conest.server.store.DormStore
import com.kernixdev.conest.server.store.ProfileStore
import com.kernixdev.conest.server.store.StoredDorm
import com.kernixdev.conest.server.store.StoredDormEvent
import com.kernixdev.conest.server.store.StoredTerm
import com.kernixdev.conest.server.store.UserIds
import com.kernixdev.conest.server.store.currentTerm
import com.kernixdev.conest.server.store.sortedByStartDate
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/**
 * 宿舍（`docs/api.md` §4 / §5 / P9 角色规则 + 本期多学期、邀请码有效期、审计日志）。
 *
 * 关键规则：
 * - 一个用户只能属于一个宿舍（`2001`）；
 * - 创建者默认是宿舍长；改名 / 移除成员 / 转让宿舍长 / 学期写入 / 邀请码有效期只允许现任宿舍长（`3005`）；
 * - 移除成员只改成员关系，历史账单与版本链一律保留；
 * - 所有「对应写操作」都往 [DormEventStore] 追加一条审计事件（append-only，客户端只读）。
 */
class DormService(
    private val dorms: DormStore,
    private val profiles: ProfileStore,
    private val events: DormEventStore,
) {

    /** `POST /dorms`：名字 1–20 字，已在宿舍 `2001`；成功记一条 `dorm.created`。 */
    @Synchronized
    fun create(viewerEmail: String, body: CreateDormBody): DormDto {
        val name = body.name.trim()
        if (name.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "请输入宿舍名")
        if (name.length > DORM_NAME_MAX) throw ApiException(ApiCodes.BAD_PARAM, "宿舍名最多 20 个字符")
        if (dorms.isInDorm(viewerEmail)) throw ApiException(ApiCodes.ALREADY_IN_DORM, "你已经在宿舍里了")

        val dorm = dorms.create(viewerEmail, name)
        record(dorm, DormEventTypes.DORM_CREATED, viewerEmail, detail = dorm.name)
        return dorm.toDto(viewerEmail)
    }

    /** `POST /dorms/join`：邀请码 6 位，无效 `2002`，已过期 `2004`，已在宿舍 `2001`。 */
    @Synchronized
    fun join(viewerEmail: String, body: JoinDormBody): DormDto {
        val code = body.inviteCode.trim().uppercase()
        if (code.length != INVITE_LENGTH) {
            throw ApiException(ApiCodes.BAD_PARAM, "邀请码为 6 位大写字母或数字")
        }
        if (dorms.isInDorm(viewerEmail)) throw ApiException(ApiCodes.ALREADY_IN_DORM, "你已经在宿舍里了")

        val target = dorms.findByCode(code) ?: throw ApiException(ApiCodes.INVALID_INVITE, "邀请码无效")
        // 码本身有效、但超过宿舍长设置的有效期：单独一个错误码，方便客户端提示「要新码」
        if (target.isInviteExpired()) {
            throw ApiException(ApiCodes.INVITE_EXPIRED, "邀请码已过期，请向宿舍长要新码")
        }
        val joined = dorms.join(viewerEmail, target.id) ?: throw ApiException(ApiCodes.INVALID_INVITE, "邀请码无效")
        return joined.toDto(viewerEmail)
    }

    /** `GET /dorms/current`：没有宿舍 `2003`。 */
    fun current(viewerEmail: String): DormDto = requireDorm(viewerEmail).toDto(viewerEmail)

    /** `GET /dorms/current/members`：`joinedAt` 升序，同时间按 `id`（保证 UI 顺序稳定）。 */
    fun members(viewerEmail: String): MemberListDto {
        val dorm = requireDorm(viewerEmail)
        val items = dorm.memberEmails.map { email ->
            DormMemberDto(
                id = UserIds.of(email),
                nickname = profiles.displayName(email),
                avatarUrl = profiles.avatarOf(email),
                joinedAt = dorm.joinedAt[email] ?: dorm.createdAt,
                // P15：默认由宿舍长垫付 + 每人自己的收款码（还钱时直接扫）
                isLeader = dorm.leaderEmail.equals(email, ignoreCase = true),
                payQrUrl = profiles.payQrOf(email),
            )
        }.sortedWith(compareBy({ it.joinedAt }, { it.id }))
        return MemberListDto(items = items)
    }

    /** `PATCH /dorms/current`：改名，只有宿舍长（`3005`）；记 `dorm.renamed`。 */
    @Synchronized
    fun rename(viewerEmail: String, body: RenameDormBody): DormDto {
        val dorm = requireDorm(viewerEmail)
        requireLeader(dorm, viewerEmail, "只有宿舍长可以修改宿舍名")

        val name = body.name.trim()
        if (name.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "请输入宿舍名")
        if (name.length > DORM_NAME_MAX) throw ApiException(ApiCodes.BAD_PARAM, "宿舍名最多 20 个字符")
        val oldName = dorm.name

        val updated = dorms.rename(dorm.id, name) ?: throw noDorm()
        record(updated, DormEventTypes.DORM_RENAMED, viewerEmail, detail = "\"$oldName\" -> \"$name\"")
        return updated.toDto(viewerEmail)
    }

    /**
     * `DELETE /dorms/current/members/{memberId}`：移除成员。
     *
     * 只有宿舍长可调（`3005`）；不能移除自己（宿舍长）→ `1001`；成员不存在 → `3004`。
     * 被移除的人不再是该宿舍成员，历史账单与 commit 全部保留，但会留一条 `dorm.member_removed`
     * 审计事件（`targetId` = 被移除者），供 `GET /me/removed` 回显。
     */
    @Synchronized
    fun removeMember(viewerEmail: String, memberId: String): DormDto {
        val dorm = requireDorm(viewerEmail)
        requireLeader(dorm, viewerEmail, "只有宿舍长可以移除成员")

        if (memberId == UserIds.of(dorm.leaderEmail)) {
            throw ApiException(ApiCodes.BAD_PARAM, "不能移除自己（宿舍长），请先转让宿舍长")
        }
        val targetEmail = dorm.memberEmails.firstOrNull { UserIds.of(it) == memberId }
            ?: throw ApiException(ApiCodes.NOT_MEMBER, "该成员不在本宿舍")
        val targetName = profiles.displayName(targetEmail)

        val updated = dorms.removeMember(dorm.id, targetEmail) ?: throw noDorm()
        record(
            updated,
            DormEventTypes.DORM_MEMBER_REMOVED,
            viewerEmail,
            targetEmail = targetEmail,
            targetName = targetName,
            detail = "移除了成员 $targetName",
        )
        return updated.toDto(viewerEmail)
    }

    /** `POST /dorms/current/leader`：转让宿舍长；记 `dorm.leader_transferred`。 */
    @Synchronized
    fun transferLeader(viewerEmail: String, body: TransferLeaderBody): DormDto {
        val dorm = requireDorm(viewerEmail)
        requireLeader(dorm, viewerEmail, "只有宿舍长可以转让宿舍长")

        if (body.memberId.isBlank()) throw ApiException(ApiCodes.BAD_PARAM, "请选择新的宿舍长")
        val newLeaderEmail = dorm.memberEmails.firstOrNull { UserIds.of(it) == body.memberId }
            ?: throw ApiException(ApiCodes.NOT_MEMBER, "该成员不在本宿舍")
        if (newLeaderEmail.equals(viewerEmail, ignoreCase = true)) {
            throw ApiException(ApiCodes.BAD_PARAM, "你已经是宿舍长了")
        }
        val oldLeaderName = profiles.displayName(dorm.leaderEmail)
        val newLeaderName = profiles.displayName(newLeaderEmail)

        val updated = dorms.transferLeader(dorm.id, newLeaderEmail)
            ?: throw ApiException(ApiCodes.NOT_MEMBER, "该成员不在本宿舍")
        record(
            updated,
            DormEventTypes.DORM_LEADER_TRANSFERRED,
            viewerEmail,
            targetEmail = newLeaderEmail,
            targetName = newLeaderName,
            detail = "宿舍长 $oldLeaderName -> $newLeaderName",
        )
        return updated.toDto(viewerEmail)
    }

    // ------------------------------------------------------------------ 多学期

    /** `GET /dorms/current/terms`：`startDate` 升序。 */
    fun terms(viewerEmail: String): TermListDto {
        val dorm = requireDorm(viewerEmail)
        return TermListDto(items = dorms.termsOf(dorm.id).sortedByStartDate().map { it.toDto() })
    }

    /** `POST /dorms/current/terms`：只有宿舍长；name 1–20 字、`startDate < endDate`、跨度 ≤ 400 天。 */
    @Synchronized
    fun createTerm(viewerEmail: String, body: CreateTermBody): TermDto {
        val dorm = requireDorm(viewerEmail)
        requireLeader(dorm, viewerEmail, "只有宿舍长可以新增学期")

        val name = body.name.trim()
        val startDate = body.startDate.trim()
        val endDate = body.endDate.trim()
        requireTermName(name)
        termRangeError(startDate, endDate)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }

        val term = StoredTerm(
            id = DormStore.newTermId(),
            name = name,
            startDate = startDate,
            endDate = endDate,
            updatedAt = OffsetDateTime.now().toString(),
            updatedByEmail = viewerEmail.trim().lowercase(),
        )
        dorms.addTerm(dorm.id, term) ?: throw noDorm()
        record(dorm, DormEventTypes.TERM_CREATED, viewerEmail, detail = term.describe())
        return term.toDto()
    }

    /** `PATCH /dorms/current/terms/{id}`：部分字段更新；学期不存在 → `1001`「学期不存在」。 */
    @Synchronized
    fun patchTerm(viewerEmail: String, termId: String, body: PatchTermBody): TermDto {
        val dorm = requireDorm(viewerEmail)
        requireLeader(dorm, viewerEmail, "只有宿舍长可以修改学期")

        val current = dorms.termsOf(dorm.id).firstOrNull { it.id == termId } ?: throw termNotFound()
        val name = (body.name ?: current.name).trim()
        val startDate = (body.startDate ?: current.startDate).trim()
        val endDate = (body.endDate ?: current.endDate).trim()
        requireTermName(name)
        termRangeError(startDate, endDate)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }

        val changedFields = buildList {
            if (name != current.name) add("name")
            if (startDate != current.startDate) add("startDate")
            if (endDate != current.endDate) add("endDate")
        }
        // 没有任何实际变化：不写盘、不记事件，直接回当前值
        if (changedFields.isEmpty()) return current.toDto()

        val updated = current.copy(
            name = name,
            startDate = startDate,
            endDate = endDate,
            updatedAt = OffsetDateTime.now().toString(),
            updatedByEmail = viewerEmail.trim().lowercase(),
        )
        val written = dorms.replaceTerm(dorm.id, updated) ?: throw termNotFound()
        record(
            written,
            DormEventTypes.TERM_UPDATED,
            viewerEmail,
            detail = updated.describe() + "；变更字段 " + changedFields.joinToString(","),
        )
        return updated.toDto()
    }

    /** `DELETE /dorms/current/terms/{id}`：只有宿舍长；不存在 → `1001`「学期不存在」。 */
    @Synchronized
    fun deleteTerm(viewerEmail: String, termId: String) {
        val dorm = requireDorm(viewerEmail)
        requireLeader(dorm, viewerEmail, "只有宿舍长可以删除学期")

        val current = dorms.termsOf(dorm.id).firstOrNull { it.id == termId } ?: throw termNotFound()
        dorms.deleteTerm(dorm.id, termId) ?: throw termNotFound()
        record(dorm, DormEventTypes.TERM_DELETED, viewerEmail, detail = current.describe())
    }

    /** `GET /dorms/current/term`（兼容旧接口）：返回「当前学期」= `endDate` 最晚的一份；没有 → 空串。 */
    fun term(viewerEmail: String): TermDto {
        val dorm = requireDorm(viewerEmail)
        return dorms.termsOf(dorm.id).currentTerm()?.toDto() ?: TermDto()
    }

    /**
     * `PUT /dorms/current/term`（兼容旧接口）：更新「当前学期」，没有则创建。
     *
     * **刻意保持老语义**：老接口原本不校验宿舍长（P6 的客户端是「谁都能保存学期」），
     * 这里不改行为，避免老客户端突然 403；新接口（`POST/PATCH/DELETE /dorms/current/terms`）
     * 才强制「只有宿舍长」（`3005`）。`name` 为空时沿用老行为回落成「本学期」。
     */
    @Synchronized
    fun updateTerm(viewerEmail: String, body: UpdateTermBody): TermDto {
        val dorm = requireDorm(viewerEmail)

        val name = body.name.trim().ifBlank { DEFAULT_TERM_NAME }
        if (name.length > TERM_NAME_MAX) throw ApiException(ApiCodes.BAD_PARAM, "学期名称最多 20 个字符")
        val startDate = body.startDate.trim()
        val endDate = body.endDate.trim()
        termRangeError(startDate, endDate)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }

        val now = OffsetDateTime.now().toString()
        val existing = dorms.termsOf(dorm.id).currentTerm()
        val term = if (existing == null) {
            StoredTerm(
                id = DormStore.newTermId(),
                name = name,
                startDate = startDate,
                endDate = endDate,
                updatedAt = now,
                updatedByEmail = viewerEmail.trim().lowercase(),
            )
        } else {
            existing.copy(
                name = name,
                startDate = startDate,
                endDate = endDate,
                updatedAt = now,
                updatedByEmail = viewerEmail.trim().lowercase(),
            )
        }
        val written = if (existing == null) {
            dorms.addTerm(dorm.id, term) ?: throw noDorm()
        } else {
            dorms.replaceTerm(dorm.id, term) ?: throw noDorm()
        }
        record(
            written,
            if (existing == null) DormEventTypes.TERM_CREATED else DormEventTypes.TERM_UPDATED,
            viewerEmail,
            detail = term.describe(),
        )
        return term.toDto()
    }

    // ------------------------------------------------------------------ 邀请码有效期

    /**
     * `PATCH /dorms/current/invite`：设置邀请码有效期（只有宿舍长）。
     *
     * `ttlSeconds = null` = 永久；否则必须 `0 < ttl ≤ 10 年`。设置后以**当前时间**重新签发，
     * **邀请码字符串不变**。记一条 `dorm.invite_ttl_changed`。
     */
    @Synchronized
    fun patchInvite(viewerEmail: String, body: InviteTtlBody): DormDto {
        val dorm = requireDorm(viewerEmail)
        requireLeader(dorm, viewerEmail, "只有宿舍长可以修改邀请码有效期")

        val ttl = body.ttlSeconds
        if (ttl != null && (ttl <= 0L || ttl > INVITE_TTL_MAX_SECONDS)) {
            throw ApiException(ApiCodes.BAD_PARAM, "邀请码有效期需在 1 秒到 10 年之间（传 null 表示永久有效）")
        }
        val updated = dorms.reissueInvite(dorm.id, ttl) ?: throw noDorm()
        record(
            updated,
            DormEventTypes.DORM_INVITE_TTL_CHANGED,
            viewerEmail,
            detail = "ttlSeconds=" + (ttl?.toString() ?: "null（永久）"),
        )
        return updated.toDto(viewerEmail)
    }

    // ------------------------------------------------------------------ 审计 / 被移除提示

    /**
     * `GET /dorms/current/audit`：本宿舍管理审计，`createdAt` 倒序，可按 `type` 过滤。
     *
     * 只有本宿舍成员能读：没有宿舍 / 已被移除 → `2003`（[requireDorm] 抛）。
     * **没有写接口**：审计只能由服务端业务动作追加。
     */
    fun audit(viewerEmail: String, limit: Int, cursor: String?, type: String?): DormAuditDto {
        val dorm = requireDorm(viewerEmail)
        val pageSize = limit.coerceIn(1, MAX_AUDIT_PAGE_SIZE)
        val (items, nextCursor) = events.page(
            dormId = dorm.id,
            type = type?.trim()?.takeIf { it.isNotEmpty() },
            limit = pageSize,
            cursor = cursor,
        )
        return DormAuditDto(items = items.map { it.toDto() }, nextCursor = nextCursor)
    }

    /**
     * `GET /me/removed`：该用户最近 5 条「被移除」记录，倒序；没有 → 空数组。
     *
     * **不要求当前有宿舍**（被移除的人正好没有宿舍，这正是它存在的意义）。
     */
    fun removedDorms(viewerEmail: String): RemovedDormListDto {
        val userId = UserIds.of(viewerEmail)
        val items = events.removedFor(userId, REMOVED_HINT_LIMIT).map { event ->
            RemovedDormDto(
                dormId = event.dormId,
                dormName = event.dormName,
                removedAt = event.createdAt,
                removedBy = event.actorName,
            )
        }
        return RemovedDormListDto(items = items)
    }

    // ------------------------------------------------------------------ 内部

    /** 记一条审计事件：actor = 当前操作者，target 可选（被移除/被转让的人）。 */
    private fun record(
        dorm: StoredDorm,
        type: String,
        actorEmail: String,
        targetEmail: String? = null,
        targetName: String = "",
        detail: String = "",
    ) {
        events.append(
            dormId = dorm.id,
            dormName = dorm.name,
            type = type,
            actorEmail = actorEmail,
            actorName = profiles.displayName(actorEmail),
            targetEmail = targetEmail,
            targetName = targetName,
            detail = detail,
        )
    }

    private fun requireDorm(viewerEmail: String): StoredDorm =
        dorms.currentDormOf(viewerEmail) ?: throw noDorm()

    private fun requireLeader(dorm: StoredDorm, viewerEmail: String, message: String) {
        if (!dorm.leaderEmail.equals(viewerEmail.trim(), ignoreCase = true)) {
            throw ApiException(ApiCodes.NOT_LEADER, message)
        }
    }

    private fun noDorm() = ApiException(ApiCodes.NO_DORM, "还没有加入宿舍")

    private fun termNotFound() = ApiException(ApiCodes.BAD_PARAM, "学期不存在")

    private fun requireTermName(name: String) {
        if (name.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "请输入学期名称")
        if (name.length > TERM_NAME_MAX) throw ApiException(ApiCodes.BAD_PARAM, "学期名称最多 20 个字符")
    }

    private fun StoredDorm.toDto(viewerEmail: String): DormDto {
        val leader = leaderEmail.takeIf { it.isNotBlank() } ?: memberEmails.firstOrNull().orEmpty()
        val isLeader = leader.equals(viewerEmail.trim(), ignoreCase = true)
        return DormDto(
            id = id,
            name = name,
            inviteCode = inviteCode,
            inviteCodeIssuedAt = inviteCodeIssuedAt,
            inviteCodeTtlSeconds = inviteCodeTtlSeconds,
            inviteCodeExpiresAt = inviteCodeExpiresAt(),
            memberCount = memberEmails.size,
            createdAt = createdAt,
            role = if (isLeader) ROLE_LEADER else ROLE_MEMBER,
            leaderId = leader.takeIf { it.isNotBlank() }?.let(UserIds::of).orEmpty(),
            leaderName = leader.takeIf { it.isNotBlank() }?.let(profiles::displayName).orEmpty(),
        )
    }

    /** `issuedAt + ttl`；`ttl == null`（永久）或签发时间不可解析 → `null`。 */
    private fun StoredDorm.inviteCodeExpiresAt(): String? {
        val ttl = inviteCodeTtlSeconds ?: return null
        if (inviteCodeIssuedAt.isBlank()) return null
        return runCatching {
            OffsetDateTime.parse(inviteCodeIssuedAt).plusSeconds(ttl).toString()
        }.getOrNull()
    }

    /** 邀请码是否已过期：只有设置了 TTL 才可能过期（`null` = 永久有效）。 */
    private fun StoredDorm.isInviteExpired(): Boolean {
        val ttl = inviteCodeTtlSeconds ?: return false
        val issuedAt = runCatching { OffsetDateTime.parse(inviteCodeIssuedAt) }.getOrNull() ?: return false
        return !OffsetDateTime.now().isBefore(issuedAt.plusSeconds(ttl))
    }

    private fun StoredTerm.toDto(): TermDto = TermDto(
        id = id,
        name = name,
        startDate = startDate,
        endDate = endDate,
        updatedAt = updatedAt,
        updatedBy = updatedByEmail?.takeIf { it.isNotBlank() }?.let(UserIds::of),
    )

    /** 学期的人类可读描述（审计 detail 用）：`第一学期 2026-09-01 ~ 2027-01-31`。 */
    private fun StoredTerm.describe(): String = "$name $startDate ~ $endDate"

    private fun StoredDormEvent.toDto(): DormEventDto = DormEventDto(
        id = id,
        dormId = dormId,
        dormName = dormName,
        type = type,
        actorId = actorId,
        actorName = actorName,
        targetId = targetId,
        targetName = targetName,
        detail = detail,
        createdAt = createdAt,
    )

    /**
     * 学期区间校验（与客户端 `TermValidation` 同一套规则；那份在 `:app` 模块，这里等价实现）。
     *
     * `null` = 通过；返回中文提示供客户端直接展示。
     */
    private fun termRangeError(startText: String, endText: String): String? {
        val start = parseDate(startText) ?: return "日期格式应为 YYYY-MM-DD"
        val end = parseDate(endText) ?: return "日期格式应为 YYYY-MM-DD"
        if (!start.isBefore(end)) return "开始日期必须早于结束日期"
        if (ChronoUnit.DAYS.between(start, end) > TERM_MAX_SPAN_DAYS) return "一学期最多 $TERM_MAX_SPAN_DAYS 天"
        return null
    }

    private fun parseDate(text: String): LocalDate? = try {
        LocalDate.parse(text.trim())
    } catch (_: DateTimeParseException) {
        null
    }

    private companion object {
        const val DORM_NAME_MAX = 20
        const val INVITE_LENGTH = 6
        const val TERM_NAME_MAX = 20
        const val TERM_MAX_SPAN_DAYS = 400L
        const val DEFAULT_TERM_NAME = "本学期"

        /** 邀请码有效期上限：10 年（秒）。 */
        const val INVITE_TTL_MAX_SECONDS = 315_360_000L

        const val MAX_AUDIT_PAGE_SIZE = 100
        const val REMOVED_HINT_LIMIT = 5

        const val ROLE_LEADER = "leader"
        const val ROLE_MEMBER = "member"
    }
}
