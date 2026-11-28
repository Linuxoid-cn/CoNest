package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.CreateDormBody
import com.kernixdev.conest.server.http.DormDto
import com.kernixdev.conest.server.http.DormMemberDto
import com.kernixdev.conest.server.http.JoinDormBody
import com.kernixdev.conest.server.http.MemberListDto
import com.kernixdev.conest.server.http.RenameDormBody
import com.kernixdev.conest.server.http.TermDto
import com.kernixdev.conest.server.http.TransferLeaderBody
import com.kernixdev.conest.server.http.UpdateTermBody
import com.kernixdev.conest.server.store.DormStore
import com.kernixdev.conest.server.store.ProfileStore
import com.kernixdev.conest.server.store.StoredDorm
import com.kernixdev.conest.server.store.StoredTerm
import com.kernixdev.conest.server.store.UserIds
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/**
 * 宿舍（`docs/api.md` §4 / §5 / P9 角色规则）。
 *
 * 关键规则：
 * - 一个用户只能属于一个宿舍（`2001`）；
 * - 创建者默认是宿舍长；改名 / 移除成员 / 转让宿舍长只允许现任宿舍长（`3005`）；
 * - 移除成员只改成员关系，历史账单与版本链一律保留。
 */
class DormService(
    private val dorms: DormStore,
    private val profiles: ProfileStore,
) {

    /** `POST /dorms`：名字 1–20 字，已在宿舍 `2001`。 */
    @Synchronized
    fun create(viewerEmail: String, body: CreateDormBody): DormDto {
        val name = body.name.trim()
        if (name.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "请输入宿舍名")
        if (name.length > DORM_NAME_MAX) throw ApiException(ApiCodes.BAD_PARAM, "宿舍名最多 20 个字符")
        if (dorms.isInDorm(viewerEmail)) throw ApiException(ApiCodes.ALREADY_IN_DORM, "你已经在宿舍里了")

        val dorm = dorms.create(viewerEmail, name)
        return dorm.toDto(viewerEmail)
    }

    /** `POST /dorms/join`：邀请码 6 位，无效 `2002`，已在宿舍 `2001`。 */
    @Synchronized
    fun join(viewerEmail: String, body: JoinDormBody): DormDto {
        val code = body.inviteCode.trim().uppercase()
        if (code.length != INVITE_LENGTH) {
            throw ApiException(ApiCodes.BAD_PARAM, "邀请码为 6 位大写字母或数字")
        }
        if (dorms.isInDorm(viewerEmail)) throw ApiException(ApiCodes.ALREADY_IN_DORM, "你已经在宿舍里了")

        val target = dorms.findByCode(code) ?: throw ApiException(ApiCodes.INVALID_INVITE, "邀请码无效")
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
            )
        }.sortedWith(compareBy({ it.joinedAt }, { it.id }))
        return MemberListDto(items = items)
    }

    /** `PATCH /dorms/current`：改名，只有宿舍长（`3005`）。 */
    @Synchronized
    fun rename(viewerEmail: String, body: RenameDormBody): DormDto {
        val dorm = requireDorm(viewerEmail)
        requireLeader(dorm, viewerEmail, "只有宿舍长可以修改宿舍名")

        val name = body.name.trim()
        if (name.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "请输入宿舍名")
        if (name.length > DORM_NAME_MAX) throw ApiException(ApiCodes.BAD_PARAM, "宿舍名最多 20 个字符")

        val updated = dorms.rename(dorm.id, name) ?: throw noDorm()
        return updated.toDto(viewerEmail)
    }

    /**
     * `DELETE /dorms/current/members/{memberId}`：移除成员。
     *
     * 只有宿舍长可调（`3005`）；不能移除自己（宿舍长）→ `1001`；成员不存在 → `3004`。
     * 被移除的人不再是该宿舍成员，历史账单与 commit 全部保留。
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

        val updated = dorms.removeMember(dorm.id, targetEmail) ?: throw noDorm()
        return updated.toDto(viewerEmail)
    }

    /** `POST /dorms/current/leader`：转让宿舍长。 */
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

        val updated = dorms.transferLeader(dorm.id, newLeaderEmail)
            ?: throw ApiException(ApiCodes.NOT_MEMBER, "该成员不在本宿舍")
        return updated.toDto(viewerEmail)
    }

    /** `GET /dorms/current/term`：未配置时返回空串字段（**不返回 data:null**）。 */
    fun term(viewerEmail: String): TermDto {
        val dorm = requireDorm(viewerEmail)
        return dorms.termOf(dorm.id)?.toDto() ?: TermDto()
    }

    /** `PUT /dorms/current/term`：`startDate < endDate`、跨度 ≤ 400 天。 */
    @Synchronized
    fun updateTerm(viewerEmail: String, body: UpdateTermBody): TermDto {
        val dorm = requireDorm(viewerEmail)
        val name = body.name.trim().ifBlank { "本学期" }
        if (name.length > TERM_NAME_MAX) throw ApiException(ApiCodes.BAD_PARAM, "学期名称最多 20 个字符")
        termRangeError(body.startDate, body.endDate)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }

        val term = StoredTerm(
            name = name,
            startDate = body.startDate.trim(),
            endDate = body.endDate.trim(),
            updatedAt = OffsetDateTime.now().toString(),
            updatedByEmail = viewerEmail.trim().lowercase(),
        )
        dorms.updateTerm(dorm.id, term) ?: throw noDorm()
        return term.toDto()
    }

    // ------------------------------------------------------------------ 内部

    private fun requireDorm(viewerEmail: String): StoredDorm =
        dorms.currentDormOf(viewerEmail) ?: throw noDorm()

    private fun requireLeader(dorm: StoredDorm, viewerEmail: String, message: String) {
        if (!dorm.leaderEmail.equals(viewerEmail.trim(), ignoreCase = true)) {
            throw ApiException(ApiCodes.NOT_LEADER, message)
        }
    }

    private fun noDorm() = ApiException(ApiCodes.NO_DORM, "还没有加入宿舍")

    private fun StoredDorm.toDto(viewerEmail: String): DormDto {
        val leader = leaderEmail.takeIf { it.isNotBlank() } ?: memberEmails.firstOrNull().orEmpty()
        val isLeader = leader.equals(viewerEmail.trim(), ignoreCase = true)
        return DormDto(
            id = id,
            name = name,
            inviteCode = inviteCode,
            memberCount = memberEmails.size,
            createdAt = createdAt,
            role = if (isLeader) ROLE_LEADER else ROLE_MEMBER,
            leaderId = leader.takeIf { it.isNotBlank() }?.let(UserIds::of).orEmpty(),
            leaderName = leader.takeIf { it.isNotBlank() }?.let(profiles::displayName).orEmpty(),
        )
    }

    private fun StoredTerm.toDto(): TermDto = TermDto(
        name = name,
        startDate = startDate,
        endDate = endDate,
        updatedAt = updatedAt,
        updatedBy = updatedByEmail?.let(UserIds::of),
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
        const val ROLE_LEADER = "leader"
        const val ROLE_MEMBER = "member"
    }
}
