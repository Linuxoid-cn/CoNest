package com.kernixdev.conest.server.service

import com.kernixdev.conest.core.validation.ExpenseChain
import com.kernixdev.conest.core.validation.ExpenseCommitEntry
import com.kernixdev.conest.core.validation.ExpenseCommitPayload
import com.kernixdev.conest.core.validation.ExpenseValidation
import com.kernixdev.conest.server.http.AdminActionResultDto
import com.kernixdev.conest.server.http.AdminAuditPatchBody
import com.kernixdev.conest.server.http.AdminClearResultDto
import com.kernixdev.conest.server.http.AdminDormEventListDto
import com.kernixdev.conest.server.http.AdminAddMemberBody
import com.kernixdev.conest.server.http.AdminBillCommitDto
import com.kernixdev.conest.server.http.AdminBillDto
import com.kernixdev.conest.server.http.AdminBillListDto
import com.kernixdev.conest.server.http.AdminBillTagsBody
import com.kernixdev.conest.server.http.AdminCreateDormBody
import com.kernixdev.conest.server.http.AdminCreateUserBody
import com.kernixdev.conest.server.http.AdminDormDetailDto
import com.kernixdev.conest.server.http.AdminDormMemberDto
import com.kernixdev.conest.server.http.AdminInviteBody
import com.kernixdev.conest.server.http.AdminLedgerDormDto
import com.kernixdev.conest.server.http.AdminLedgerDto
import com.kernixdev.conest.server.http.AdminMoveUserBody
import com.kernixdev.conest.server.http.AdminOpsAuditListDto
import com.kernixdev.conest.server.http.AdminPatchBillBody
import com.kernixdev.conest.server.http.AdminPatchDormBody
import com.kernixdev.conest.server.http.AdminPatchUserBody
import com.kernixdev.conest.server.http.AdminResetPasswordBody
import com.kernixdev.conest.server.http.AdminRewriteCommitBody
import com.kernixdev.conest.server.http.AdminTransferLeaderBody
import com.kernixdev.conest.server.http.AdminUserDetailDto
import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.ApiJson
import com.kernixdev.conest.server.http.CurrencyTotalDto
import com.kernixdev.conest.server.http.ExpenseSnapshotDto
import com.kernixdev.conest.server.http.ExpenseSplitDto
import com.kernixdev.conest.server.http.TermDto
import com.kernixdev.conest.server.store.AdminActor
import com.kernixdev.conest.server.store.AdminAuditActions
import com.kernixdev.conest.server.store.AdminAuditStore
import com.kernixdev.conest.server.store.DormEventStore
import com.kernixdev.conest.server.store.DormStore
import com.kernixdev.conest.server.store.ExpenseStore
import com.kernixdev.conest.server.store.ProfileStore
import com.kernixdev.conest.server.store.StoredCommit
import com.kernixdev.conest.server.store.StoredAdminAudit
import com.kernixdev.conest.server.store.StoredDorm
import com.kernixdev.conest.server.store.StoredDormEvent
import com.kernixdev.conest.server.store.StoredExpense
import com.kernixdev.conest.server.store.StoredTerm
import com.kernixdev.conest.server.store.StoredUser
import com.kernixdev.conest.server.store.UserIds
import com.kernixdev.conest.server.store.sortedByStartDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 运营后台的写操作 + 账单审计（`/api/v1/admin/dorms|users|expenses|ledger|audit-ops`）。
 *
 * 三条硬规则：
 * 1. **不物理删除任何东西**：宿舍是「归档」，用户是「禁用」，账单只追加 commit；
 *    只有后台才能看到这些状态位。
 * 2. **改账必须留痕**：每次写操作都往 `admin_audit.json` 追加一条带 before/after 的记录；
 *    改账本身走版本链（`admin_edit`），链依旧 `verify` 得通。
 * 3. **链只能由服务端重算**：`rewrite` 会重写某一版快照并重算从该版往后的 `prevHash` / `hash`，
 *    这是唯一会「改历史」的入口，且会把 commit 标成 `rewritten = true`、账单打上 `chain-rewritten` 标签。
 */
class AdminOpsService(
    private val dorms: DormStore,
    private val profiles: ProfileStore,
    private val expenses: ExpenseStore,
    private val audit: AdminAuditStore,
    private val events: DormEventStore,
) {

    // ==========================================================================================
    // 宿舍
    // ==========================================================================================

    /** `GET /api/v1/admin/dorms/{id}`：成员、学期、账单规模、链状态。 */
    fun dormDetail(dormId: String): AdminDormDetailDto {
        val dorm = dorms.byId(dormId) ?: throw notFound("宿舍不存在")
        val bills = expenses.all().filter { it.dormId == dorm.id }
        val verification = verifyBills(bills)
        return AdminDormDetailDto(
            id = dorm.id,
            uid = dorm.uid,
            name = dorm.name,
            inviteCode = dorm.inviteCode,
            inviteExpiresAt = inviteExpiry(dorm),
            createdAt = dorm.createdAt,
            archived = dorm.archived,
            archivedAt = dorm.archivedAt,
            note = dorm.note,
            leaderId = UserIds.of(dorm.leaderEmail),
            leaderName = if (dorm.leaderEmail.isBlank()) "" else profiles.displayName(dorm.leaderEmail),
            members = dorm.memberEmails.map { email ->
                val user = profiles.byEmail(email)
                AdminDormMemberDto(
                    userId = UserIds.of(email),
                    email = email,
                    nickname = user?.nickname?.takeIf { it.isNotBlank() } ?: email.substringBefore('@'),
                    avatarUrl = user?.avatarUrl,
                    joinedAt = dorm.joinedAt[email] ?: dorm.createdAt,
                    isLeader = dorm.leaderEmail.equals(email, ignoreCase = true),
                    disabled = user?.disabled ?: false,
                )
            }.sortedWith(compareBy<AdminDormMemberDto> { it.joinedAt }.thenBy { it.userId }),
            terms = dorms.termsOf(dorm.id).sortedByStartDate().map { it.toDto() },
            billCount = bills.size,
            activeBillCount = bills.count { it.status != STATUS_REVOKED },
            revokedBillCount = bills.count { it.status == STATUS_REVOKED },
            commitCount = bills.sumOf { it.commits.size },
            adminPatchCount = bills.sumOf { it.adminPatchCount },
            totalByCurrency = totalsOf(bills),
            chainOk = verification.first,
            chainBrokenAt = verification.second,
        )
    }

    /** `POST /api/v1/admin/dorms`：建宿舍（可指定已有账号当宿舍长）。 */
    @Synchronized
    fun createDorm(body: AdminCreateDormBody, ip: String, requestId: String): AdminDormDetailDto {
        val name = body.name.trim()
        if (name.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "请输入宿舍名")
        if (name.length > 20) throw ApiException(ApiCodes.BAD_PARAM, "宿舍名最多 20 个字符")

        val leaderEmail = body.leaderEmail.trim().lowercase()
        if (leaderEmail.isNotBlank()) {
            AuthRules.emailError(leaderEmail)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
            if (profiles.byEmail(leaderEmail) == null) {
                throw ApiException(ApiCodes.BAD_PARAM, "宿舍长账号不存在：$leaderEmail")
            }
            if (dorms.isInDorm(leaderEmail)) throw ApiException(ApiCodes.ALREADY_IN_DORM, "该用户已在其他宿舍")
        }

        val created = dorms.createByAdmin(name, leaderEmail, body.note)
        audit.append(
            action = AdminAuditActions.DORM_CREATE,
            targetType = "dorm",
            targetId = created.id,
            targetName = created.name,
            summary = "后台创建宿舍 ${created.uid}（${if (leaderEmail.isBlank()) "无成员" else "宿舍长 $leaderEmail"}）",
            after = describeDorm(created),
            ip = ip,
            requestId = requestId,
        )
        return dormDetail(created.id)
    }

    /** `PATCH /api/v1/admin/dorms/{id}`：改名 / 归档 / 备注。 */
    @Synchronized
    fun patchDorm(dormId: String, body: AdminPatchDormBody, ip: String, requestId: String): AdminDormDetailDto {
        val dorm = dorms.byId(dormId) ?: throw notFound("宿舍不存在")
        var updated = dorm

        body.name?.let { raw ->
            val name = raw.trim()
            if (name.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "宿舍名不能为空")
            if (name.length > 20) throw ApiException(ApiCodes.BAD_PARAM, "宿舍名最多 20 个字符")
            updated = dorms.rename(dormId, name) ?: throw notFound("宿舍不存在")
            audit.append(
                action = AdminAuditActions.DORM_RENAME,
                targetType = "dorm", targetId = dormId, targetName = name,
                summary = "后台改名：\"${dorm.name}\" → \"$name\"",
                before = dorm.name, after = name, ip = ip, requestId = requestId,
            )
        }

        body.archived?.let { archived ->
            if (archived && !dorm.archived) {
                updated = dorms.setArchived(dormId, true) ?: throw notFound("宿舍不存在")
                audit.append(
                    action = AdminAuditActions.DORM_ARCHIVE,
                    targetType = "dorm", targetId = dormId, targetName = updated.name,
                    summary = "后台归档宿舍（账单与审计保留，客户端不再可见）",
                    before = "archived=false", after = "archived=true", ip = ip, requestId = requestId,
                )
            } else if (!archived && dorm.archived) {
                updated = dorms.setArchived(dormId, false) ?: throw notFound("宿舍不存在")
                audit.append(
                    action = AdminAuditActions.DORM_RESTORE,
                    targetType = "dorm", targetId = dormId, targetName = updated.name,
                    summary = "后台恢复宿舍",
                    before = "archived=true", after = "archived=false", ip = ip, requestId = requestId,
                )
            }
        }

        body.note?.let { note ->
            updated = dorms.setNote(dormId, note) ?: throw notFound("宿舍不存在")
            audit.append(
                action = AdminAuditActions.DORM_NOTE,
                targetType = "dorm", targetId = dormId, targetName = updated.name,
                summary = "后台备注更新",
                before = dorm.note, after = note, ip = ip, requestId = requestId,
            )
        }

        return dormDetail(dormId)
    }

    /** `POST /api/v1/admin/dorms/{id}/members`：加人（`move` = 从原宿舍移出）。 */
    @Synchronized
    fun addMember(dormId: String, body: AdminAddMemberBody, ip: String, requestId: String): AdminDormDetailDto {
        val dorm = dorms.byId(dormId) ?: throw notFound("宿舍不存在")
        val email = body.email.trim().lowercase()
        AuthRules.emailError(email)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        if (profiles.byEmail(email) == null) throw ApiException(ApiCodes.BAD_PARAM, "账号不存在：$email")

        val currentDormId = dorms.dormIdOfEmail(email)
        if (currentDormId == dormId) throw ApiException(ApiCodes.BAD_PARAM, "该用户已在这个宿舍里")
        if (currentDormId != null && !body.move) {
            throw ApiException(ApiCodes.ALREADY_IN_DORM, "该用户已在其他宿舍（勾选「同时移出原宿舍」可强制迁移）")
        }

        val updated = dorms.addMemberByAdmin(dormId, email, body.move) ?: throw notFound("宿舍不存在")
        audit.append(
            action = AdminAuditActions.DORM_MEMBER_ADD,
            targetType = "dorm", targetId = dormId, targetName = updated.name,
            summary = "后台把 $email 加入宿舍" + if (currentDormId != null && currentDormId != dormId) "（从原宿舍移出）" else "",
            before = "memberCount=${dorm.memberEmails.size}", after = "memberCount=${updated.memberEmails.size}",
            ip = ip, requestId = requestId,
        )
        return dormDetail(dormId)
    }

    /** `DELETE /api/v1/admin/dorms/{id}/members/{userId}`：移出成员（历史账保留）。 */
    @Synchronized
    fun removeMember(dormId: String, userId: String, ip: String, requestId: String): AdminDormDetailDto {
        val dorm = dorms.byId(dormId) ?: throw notFound("宿舍不存在")
        val email = dorm.memberEmails.firstOrNull { UserIds.of(it) == userId }
            ?: throw ApiException(ApiCodes.NOT_MEMBER, "该用户不在此宿舍")
        if (dorm.leaderEmail.equals(email, ignoreCase = true)) {
            throw ApiException(ApiCodes.BAD_PARAM, "宿舍长要先转让或先把别人设成宿舍长")
        }
        dorms.removeMember(dormId, email)
        audit.append(
            action = AdminAuditActions.DORM_MEMBER_REMOVE,
            targetType = "dorm", targetId = dormId, targetName = dorm.name,
            summary = "后台把 $email 移出宿舍（账单与 commit 保留）",
            before = "memberCount=${dorm.memberEmails.size}",
            after = "memberCount=${dorm.memberEmails.size - 1}",
            ip = ip, requestId = requestId,
        )
        return dormDetail(dormId)
    }

    /** `POST /api/v1/admin/dorms/{id}/leader`。 */
    @Synchronized
    fun transferLeader(dormId: String, body: AdminTransferLeaderBody, ip: String, requestId: String): AdminDormDetailDto {
        val dorm = dorms.byId(dormId) ?: throw notFound("宿舍不存在")
        val email = dorm.memberEmails.firstOrNull { UserIds.of(it) == body.memberId.trim() }
            ?: throw ApiException(ApiCodes.NOT_MEMBER, "目标不是本宿舍成员")
        if (dorm.leaderEmail.equals(email, ignoreCase = true)) throw ApiException(ApiCodes.BAD_PARAM, "ta 已经是宿舍长")
        val updated = dorms.transferLeader(dormId, email) ?: throw notFound("宿舍不存在")
        audit.append(
            action = AdminAuditActions.DORM_LEADER_TRANSFER,
            targetType = "dorm", targetId = dormId, targetName = updated.name,
            summary = "后台转让宿舍长：$email",
            before = dorm.leaderEmail, after = email, ip = ip, requestId = requestId,
        )
        return dormDetail(dormId)
    }

    /** `POST /api/v1/admin/dorms/{id}/invite`：设有效期 / 换新码。 */
    @Synchronized
    fun patchInvite(dormId: String, body: AdminInviteBody, ip: String, requestId: String): AdminDormDetailDto {
        val dorm = dorms.byId(dormId) ?: throw notFound("宿舍不存在")
        body.ttlSeconds?.let {
            if (it < 0 || it > MAX_INVITE_TTL_SECONDS) {
                throw ApiException(ApiCodes.BAD_PARAM, "有效期必须是 0–$MAX_INVITE_TTL_SECONDS 秒")
            }
        }
        var updated = if (body.rotate) {
            dorms.rotateInvite(dormId) ?: throw notFound("宿舍不存在")
        } else {
            dorm
        }
        body.ttlSeconds?.let { ttl ->
            updated = dorms.reissueInvite(dormId, ttl.takeIf { it > 0 }) ?: throw notFound("宿舍不存在")
        }
        audit.append(
            action = AdminAuditActions.DORM_INVITE,
            targetType = "dorm", targetId = dormId, targetName = updated.name,
            summary = "邀请码更新（${if (body.rotate) "已换新码 " + updated.inviteCode else "未换码"}，有效期 ${body.ttlSeconds ?: "不变"}）",
            before = dorm.inviteCode, after = updated.inviteCode, ip = ip, requestId = requestId,
        )
        return dormDetail(dormId)
    }

    // ==========================================================================================
    // 用户
    // ==========================================================================================

    fun userDetail(userId: String): AdminUserDetailDto {
        val user = profiles.byId(userId) ?: profiles.all().firstOrNull { it.id == userId } ?: throw notFound("用户不存在")
        val dorm = dorms.currentDormOf(user.email)
        val bills = expenses.all().filter { it.payerEmail.equals(user.email, ignoreCase = true) }
        return AdminUserDetailDto(
            id = user.id,
            email = user.email,
            nickname = user.nickname,
            school = user.school,
            avatarUrl = user.avatarUrl,
            createdAt = user.createdAt,
            updatedAt = user.updatedAt,
            disabled = user.disabled,
            disabledAt = user.disabledAt,
            dormId = dorm?.id,
            dormUid = dorm?.uid,
            dormName = dorm?.name,
            isLeader = dorm?.leaderEmail?.equals(user.email, ignoreCase = true) == true,
            billCount = bills.size,
            commitCount = bills.sumOf { it.commits.size },
            lastLoginAt = user.lastLoginAt,
        )
    }

    /** `POST /api/v1/admin/users`：后台补一个账号（可指定初始宿舍）。 */
    @Synchronized
    fun createUser(body: AdminCreateUserBody, ip: String, requestId: String): AdminUserDetailDto {
        val email = body.email.trim().lowercase()
        AuthRules.emailError(email)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        AuthRules.passwordError(body.password)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        val nickname = body.nickname.trim().ifBlank { email.substringBefore('@') }
        AuthRules.nicknameError(nickname)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        if (profiles.byEmail(email) != null) throw ApiException(ApiCodes.EMAIL_TAKEN, "该邮箱已注册")

        val dormId = body.dormId?.takeIf { it.isNotBlank() }
        dormId?.let { if (dorms.byId(it) == null) throw ApiException(ApiCodes.BAD_PARAM, "目标宿舍不存在") }

        val user = profiles.create(email, nickname, body.password, body.school)
        if (dormId != null) dorms.addMemberByAdmin(dormId, email, move = true)
        audit.append(
            action = AdminAuditActions.USER_CREATE,
            targetType = "user", targetId = user.id, targetName = user.email,
            summary = "后台创建账号 ${user.email}（昵称 ${user.nickname}${if (dormId != null) "，已加入宿舍" else ""}）",
            after = describeUser(user), ip = ip, requestId = requestId,
        )
        return userDetail(user.id)
    }

    /** `PATCH /api/v1/admin/users/{id}`：昵称 / 学校 / 禁用。 */
    @Synchronized
    fun patchUser(userId: String, body: AdminPatchUserBody, ip: String, requestId: String): AdminUserDetailDto {
        val user = requireUser(userId)
        val before = describeUser(user)
        body.nickname?.let { raw ->
            val nickname = raw.trim()
            AuthRules.nicknameError(nickname)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        }
        body.school?.let { raw ->
            if (raw.trim().length > 40) throw ApiException(ApiCodes.BAD_PARAM, "学校名最多 40 个字符")
        }
        profiles.patchProfile(user.email, body.nickname, body.school)

        body.disabled?.let { disabled ->
            if (disabled != user.disabled) {
                profiles.setDisabled(user.email, disabled)
                audit.append(
                    action = if (disabled) AdminAuditActions.USER_DISABLE else AdminAuditActions.USER_ENABLE,
                    targetType = "user", targetId = user.id, targetName = user.email,
                    summary = if (disabled) "后台禁用账号（登录返回 1004）" else "后台启用账号",
                    before = "disabled=${user.disabled}", after = "disabled=$disabled",
                    ip = ip, requestId = requestId,
                )
            }
        }

        val updated = profiles.byEmail(user.email) ?: user
        audit.append(
            action = AdminAuditActions.USER_UPDATE,
            targetType = "user", targetId = user.id, targetName = user.email,
            summary = "账号资料变更",
            before = before, after = describeUser(updated), ip = ip, requestId = requestId,
        )
        return userDetail(user.id)
    }

    /** `POST /api/v1/admin/users/{id}/password`：重置密码。 */
    @Synchronized
    fun resetPassword(userId: String, body: AdminResetPasswordBody, ip: String, requestId: String): AdminUserDetailDto {
        val user = requireUser(userId)
        AuthRules.passwordError(body.password)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        profiles.resetPassword(user.email, body.password)
        audit.append(
            action = AdminAuditActions.USER_PASSWORD,
            targetType = "user", targetId = user.id, targetName = user.email,
            summary = "后台重置密码（PBKDF2 重新加盐）",
            before = "passwordHash=…", after = "passwordHash=(new)", ip = ip, requestId = requestId,
        )
        return userDetail(user.id)
    }

    /** `POST /api/v1/admin/users/{id}/dorm`：调整宿舍（空 = 移出）。 */
    @Synchronized
    fun moveUser(userId: String, body: AdminMoveUserBody, ip: String, requestId: String): AdminUserDetailDto {
        val user = requireUser(userId)
        val targetDormId = body.dormId?.takeIf { it.isNotBlank() }
        val beforeDorm = dorms.currentDormOf(user.email)
        if (targetDormId == null) {
            dorms.detach(user.email)
            audit.append(
                action = AdminAuditActions.USER_MOVE,
                targetType = "user", targetId = user.id, targetName = user.email,
                summary = "后台把用户移出宿舍",
                before = beforeDorm?.name.orEmpty(), after = "（无宿舍）", ip = ip, requestId = requestId,
            )
            return userDetail(user.id)
        }
        val target = dorms.byId(targetDormId) ?: throw ApiException(ApiCodes.BAD_PARAM, "目标宿舍不存在")
        if (target.archived) throw ApiException(ApiCodes.BAD_PARAM, "目标宿舍已归档")
        dorms.addMemberByAdmin(targetDormId, user.email, move = true)
        audit.append(
            action = AdminAuditActions.USER_MOVE,
            targetType = "user", targetId = user.id, targetName = user.email,
            summary = "后台调整宿舍：${beforeDorm?.name ?: "（无）"} → ${target.name}",
            before = beforeDorm?.id.orEmpty(), after = targetDormId, ip = ip, requestId = requestId,
        )
        return userDetail(user.id)
    }

    // ==========================================================================================
    // 账单审计
    // ==========================================================================================

    /** `GET /api/v1/admin/ledger`：按宿舍分组的账单 / commit 汇总。 */
    fun ledger(): AdminLedgerDto {
        val all = expenses.all()
        val dormList = dorms.all()
        val groups = dormList.map { dorm ->
            val bills = all.filter { it.dormId == dorm.id }
            val verification = verifyBills(bills)
            AdminLedgerDormDto(
                dormId = dorm.id,
                dormUid = dorm.uid,
                dormName = dorm.name,
                archived = dorm.archived,
                memberCount = dorm.memberEmails.size,
                billCount = bills.size,
                activeBillCount = bills.count { it.status != STATUS_REVOKED },
                revokedBillCount = bills.count { it.status == STATUS_REVOKED },
                commitCount = bills.sumOf { it.commits.size },
                adminPatchCount = bills.sumOf { it.adminPatchCount },
                modifiedBillCount = bills.count { it.isModified() },
                totalByCurrency = totalsOf(bills),
                chainOk = verification.first,
                chainBrokenAt = verification.second,
                lastActivityAt = bills.maxByOrNull { instantOf(it.updatedAt) }?.updatedAt,
            )
        }.sortedWith(compareByDescending<AdminLedgerDormDto> { instantOf(it.lastActivityAt ?: "") })

        return AdminLedgerDto(
            dorms = groups,
            totals = totalsOf(all),
            billCount = all.size,
            commitCount = all.sumOf { it.commits.size },
            adminPatchCount = all.sumOf { it.adminPatchCount },
            generatedAt = OffsetDateTime.now().toString(),
        )
    }

    /** `GET /api/v1/admin/ledger/{dormId}`：某宿舍的账单（含 commit，`at`/发生时间倒序）。 */
    fun ledgerOfDorm(
        dormId: String,
        limit: Int,
        cursor: String?,
        query: String?,
        status: String?,
        includeCommits: Boolean,
    ): AdminBillListDto {
        val dorm = dorms.byId(dormId) ?: throw notFound("宿舍不存在")
        val needle = query?.trim()?.lowercase().orEmpty()
        val filtered = expenses.all()
            .filter { it.dormId == dorm.id }
            .filter { status.isNullOrBlank() || it.status == status }
            .filter { bill ->
                needle.isEmpty() || listOf(bill.note, profiles.displayName(bill.payerEmail), bill.id)
                    .any { it.lowercase().contains(needle) }
            }
        val offset = cursorOffset(cursor)
        val page = filtered.drop(offset).take(limit.coerceIn(1, MAX_PAGE_SIZE))
        val consumed = offset + page.size
        return AdminBillListDto(
            items = page.map { it.toAdminBill(dorm, includeCommits) },
            nextCursor = if (consumed < filtered.size) "idx:$consumed" else null,
            total = filtered.size,
        )
    }

    /** `GET /api/v1/admin/expenses/{id}/full`：单笔账单 + 全部 commit + 链校验。 */
    fun billDetail(billId: String): AdminBillDto {
        val bill = expenses.findById(billId) ?: throw notFound("账单不存在")
        val dorm = dorms.byId(bill.dormId)
        return bill.toAdminBill(dorm, includeCommits = true)
    }

    // ==========================================================================================
    // 写操作（改动一律追加 commit + 审计）
    // ==========================================================================================

    /** 后台查找单笔账单（不校验宿舍归属）。 */
    @Synchronized
    fun billForWrite(billId: String): StoredExpense =
        expenses.findById(billId) ?: throw notFound("账单不存在")

    /**
     * `PATCH /api/v1/admin/expenses/{id}`：后台改账。
     *
     * 追加一版 `op = admin_edit` 的 commit（作者 = 系统管理员、`origin = admin`），
     * 因此 `verify` 依旧通过；账单打上 `admin-patched` 标签与计数。
     */
    @Synchronized
    fun patchBill(
        billId: String,
        body: AdminPatchBillBody,
        ip: String,
        requestId: String,
    ): AdminBillDto {
        val record = billForWrite(billId)
        requireExpectedVersion(body.expectedVersion)
        if (body.expectedVersion != record.version) throw versionConflict(record)
        val reason = body.reason.trim().ifBlank { "后台调整" }

        val newAmount = body.amountMinor ?: record.amountMinor
        ExpenseValidation.amountError(newAmount)?.let { throw ApiException(ApiCodes.BAD_AMOUNT, it) }
        val newCurrency = body.currency?.trim()?.takeIf { it.isNotBlank() } ?: record.currency
        ExpenseValidation.currencyError(newCurrency)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        val newNote = body.note?.trim() ?: record.note
        ExpenseValidation.noteError(newNote)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        val newCategory = body.category?.trim() ?: record.category
        ExpenseValidation.categoryError(newCategory)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }

        val dorm = dorms.byId(record.dormId)
        val newPayerEmail = when {
            body.payerId == null || body.payerId.isBlank() -> record.payerEmail
            body.payerId == UserIds.of(record.payerEmail) -> record.payerEmail
            dorm == null -> throw ApiException(ApiCodes.NO_DORM, "账单所属宿舍不存在")
            else -> dorm.memberEmails.firstOrNull { UserIds.of(it) == body.payerId }
                ?: throw ApiException(ApiCodes.NOT_MEMBER, "付款人不是该宿舍成员")
        }
        val newSplitEmails = body.splitMemberIds?.let { ids ->
            if (ids.isEmpty()) emptyList() else ids.distinct().map { id ->
                dorm?.memberEmails?.firstOrNull { UserIds.of(it) == id }
                    ?: throw ApiException(ApiCodes.NOT_MEMBER, "分摊成员不是该宿舍成员")
            }
        } ?: record.splitEmails

        val newOccurredAt = body.occurredAt?.takeIf { it.isNotBlank() }?.let { normalizeOccurredAt(it) }
            ?: record.occurredAt
        val newStatus = body.status?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: record.status
        if (newStatus !in setOf(STATUS_ACTIVE, STATUS_REVOKED)) {
            throw ApiException(ApiCodes.BAD_PARAM, "status 只能是 active / revoked")
        }
        val newTags = (body.tags ?: record.tags).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        val changed = buildList {
            if (newAmount != record.amountMinor) add("amountMinor")
            if (newCurrency != record.currency) add("currency")
            if (newNote != record.note) add("note")
            if (newOccurredAt != record.occurredAt) add("occurredAt")
            if (!newPayerEmail.equals(record.payerEmail, ignoreCase = true)) add("payerId")
            if (newCategory != record.category) add("category")
            if (newSplitEmails != record.splitEmails) add("splitMemberIds")
            if (newStatus != record.status) add("status")
        }.sorted()

        if (changed.isEmpty() && newTags == record.tags) return billDetail(record.id)

        val now = OffsetDateTime.now().toString()
        val version = record.version + 1
        // 动作名跟着「状态怎么变」走：PATCH 里把 status 改成 revoked 就是一次后台作废，
        // 不能在链上留成 admin_edit —— 否则客户端会把这次作废渲染成「后台改」。
        val op = when {
            newStatus == STATUS_REVOKED && record.status != STATUS_REVOKED -> "admin_revoke"
            newStatus != STATUS_REVOKED && record.status == STATUS_REVOKED -> "admin_restore"
            else -> "admin_edit"
        }
        val commit = adminCommit(
            expenseId = record.id,
            version = version,
            op = op,
            fields = changed,
            prevHash = record.headHash,
            createdAt = now,
            amountMinor = newAmount,
            currency = newCurrency,
            note = newNote,
            occurredAt = newOccurredAt,
            payerEmail = newPayerEmail,
            reason = reason,
        )
        val tags = (newTags + TAG_ADMIN_PATCHED).distinct()
        val updated = record.copy(
            amountMinor = newAmount,
            currency = newCurrency,
            note = newNote,
            payerEmail = newPayerEmail,
            occurredAt = newOccurredAt,
            category = newCategory,
            splitEmails = newSplitEmails,
            status = newStatus,
            lastOp = op,
            tags = tags,
            adminPatchCount = record.adminPatchCount + 1,
            adminEditedAt = now,
            adminEditedBy = AdminActor.EMAIL,
            updatedAt = now,
            version = version,
            headHash = commit.hash,
            commits = record.commits + commit,
        )
        if (!expenses.replace(updated)) throw notFound("账单不存在")

        audit.append(
            action = AdminAuditActions.BILL_PATCH,
            targetType = "bill", targetId = record.id, targetName = billLabel(record),
            summary = "后台改账（v${record.version} → v$version）：$reason",
            before = describeBill(record),
            after = describeBill(updated),
            ip = ip,
            requestId = requestId,
        )
        return billDetail(record.id)
    }

    /** `POST /api/v1/admin/expenses/{id}/revoke`：后台作废（追加 `admin_revoke`）。 */
    @Synchronized
    fun revokeBill(billId: String, reason: String, ip: String, requestId: String): AdminBillDto {
        val record = billForWrite(billId)
        if (record.status == STATUS_REVOKED) throw ApiException(ApiCodes.EXPENSE_REVOKED, "这笔账已经作废了")
        val now = OffsetDateTime.now().toString()
        val version = record.version + 1
        val commit = adminCommit(
            expenseId = record.id, version = version, op = "admin_revoke", fields = emptyList(),
            prevHash = record.headHash, createdAt = now,
            amountMinor = record.amountMinor, currency = record.currency, note = record.note,
            occurredAt = record.occurredAt, payerEmail = record.payerEmail,
            reason = reason.ifBlank { "后台作废" },
        )
        val updated = record.copy(
            status = STATUS_REVOKED, lastOp = "admin_revoke", updatedAt = now, version = version,
            headHash = commit.hash, commits = record.commits + commit,
            adminPatchCount = record.adminPatchCount + 1, adminEditedAt = now, adminEditedBy = AdminActor.EMAIL,
            tags = (record.tags + TAG_ADMIN_PATCHED).distinct(),
        )
        if (!expenses.replace(updated)) throw notFound("账单不存在")
        audit.append(
            action = AdminAuditActions.BILL_REVOKE,
            targetType = "bill", targetId = record.id, targetName = billLabel(record),
            summary = "后台作废账单（v$version）", before = describeBill(record), after = describeBill(updated),
            ip = ip, requestId = requestId,
        )
        return billDetail(record.id)
    }

    /** `POST /api/v1/admin/expenses/{id}/restore`：后台撤销作废。 */
    @Synchronized
    fun restoreBill(billId: String, reason: String, ip: String, requestId: String): AdminBillDto {
        val record = billForWrite(billId)
        if (record.status != STATUS_REVOKED) throw ApiException(ApiCodes.BAD_PARAM, "这笔账没有作废，不需要恢复")
        val now = OffsetDateTime.now().toString()
        val version = record.version + 1
        val commit = adminCommit(
            expenseId = record.id, version = version, op = "admin_restore", fields = emptyList(),
            prevHash = record.headHash, createdAt = now,
            amountMinor = record.amountMinor, currency = record.currency, note = record.note,
            occurredAt = record.occurredAt, payerEmail = record.payerEmail,
            reason = reason.ifBlank { "后台撤销作废" },
        )
        val updated = record.copy(
            status = STATUS_ACTIVE, lastOp = "admin_restore", updatedAt = now, version = version,
            headHash = commit.hash, commits = record.commits + commit,
            adminPatchCount = record.adminPatchCount + 1, adminEditedAt = now, adminEditedBy = AdminActor.EMAIL,
            tags = (record.tags + TAG_ADMIN_PATCHED).distinct(),
        )
        if (!expenses.replace(updated)) throw notFound("账单不存在")
        audit.append(
            action = AdminAuditActions.BILL_RESTORE,
            targetType = "bill", targetId = record.id, targetName = billLabel(record),
            summary = "后台撤销作废（v$version）", before = describeBill(record), after = describeBill(updated),
            ip = ip, requestId = requestId,
        )
        return billDetail(record.id)
    }

    /** `POST /api/v1/admin/expenses/{id}/tags`：只改标签（不动版本链）。 */
    @Synchronized
    fun setTags(billId: String, body: AdminBillTagsBody, ip: String, requestId: String): AdminBillDto {
        val record = billForWrite(billId)
        val tags = body.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val updated = record.copy(tags = tags, updatedAt = OffsetDateTime.now().toString())
        if (!expenses.replace(updated)) throw notFound("账单不存在")
        audit.append(
            action = AdminAuditActions.BILL_TAGS,
            targetType = "bill", targetId = record.id, targetName = billLabel(record),
            summary = "后台更新标签${if (body.reason.isNotBlank()) "：${body.reason.trim()}" else ""}",
            before = record.tags.joinToString(","), after = tags.joinToString(","),
            ip = ip, requestId = requestId,
        )
        return billDetail(record.id)
    }

    /**
     * `POST /api/v1/admin/expenses/{id}/rewrite`：重写某一版 commit 的快照并重算整链。
     *
     * 这是**唯一**会改历史快照的接口：
     * 1. 改目标版本的五项快照（金额 / 币种 / 说明 / 时间 / 付款人）；
     * 2. 从该版开始按顺序重算 `hash`，并把后续版本的 `prevHash` 全部改成新链；
     * 3. 目标 commit 标 `rewritten = true`，账单加 `chain-rewritten` 标签；
     * 4. `verify` 仍然返回 valid（链自洽），但审计日志能查到最后一次重写的时间与理由。
     */
    @Synchronized
    fun rewriteCommit(
        billId: String,
        body: AdminRewriteCommitBody,
        ip: String,
        requestId: String,
    ): AdminBillDto {
        val record = billForWrite(billId)
        val target = record.commits.firstOrNull { it.version == body.version }
            ?: throw ApiException(ApiCodes.BAD_PARAM, "该账单没有 v${body.version}")
        if (body.reason.trim().isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "重写历史必须填写理由（审计要求）")

        val dorm = dorms.byId(record.dormId)
        val newPayerId = body.payerId?.takeIf { it.isNotBlank() }?.let { id ->
            val email = dorm?.memberEmails?.firstOrNull { UserIds.of(it) == id }
                ?: throw ApiException(ApiCodes.NOT_MEMBER, "付款人不是该宿舍成员")
            UserIds.of(email)
        } ?: target.payerId

        val modified = target.copy(
            amountMinor = body.amountMinor ?: target.amountMinor,
            currency = body.currency?.trim()?.takeIf { it.isNotBlank() } ?: target.currency,
            note = body.note?.trim() ?: target.note,
            occurredAt = body.occurredAt?.takeIf { it.isNotBlank() }?.let { normalizeOccurredAt(it) } ?: target.occurredAt,
            payerId = newPayerId,
            rewritten = true,
            reason = body.reason.trim(),
        )

        val rebuilt = reseal(record.id, record.commits.map { if (it.version == target.version) modified else it })
        val head = rebuilt.last()
        val latest = rebuilt.maxByOrNull { it.version }!!

        val updated = record.copy(
            commits = rebuilt,
            version = head.version,
            headHash = head.hash,
            amountMinor = latest.amountMinor,
            currency = latest.currency,
            note = latest.note,
            occurredAt = latest.occurredAt,
            payerEmail = payerEmailOf(latest.payerId, record.payerEmail),
            updatedAt = OffsetDateTime.now().toString(),
            tags = (record.tags + TAG_CHAIN_REWRITTEN).distinct(),
            adminPatchCount = record.adminPatchCount + 1,
            adminEditedAt = OffsetDateTime.now().toString(),
            adminEditedBy = AdminActor.EMAIL,
        )
        if (!expenses.replace(updated)) throw notFound("账单不存在")
        audit.append(
            action = AdminAuditActions.BILL_REWRITE,
            targetType = "bill", targetId = record.id, targetName = billLabel(record),
            summary = "重写 v${body.version} 快照并重算整链：${body.reason.trim()}",
            before = describeCommit(target),
            after = describeCommit(modified),
            ip = ip,
            requestId = requestId,
        )
        return billDetail(record.id)
    }

    // ==========================================================================================
    // 运营后台操作日志
    // ==========================================================================================

    fun auditOps(limit: Int, cursor: String?, action: String?, targetType: String?, query: String?): AdminOpsAuditListDto {
        val (page, next) = audit.page(limit, cursor, action, targetType, query)
        return AdminOpsAuditListDto(items = page, nextCursor = next, total = audit.count())
    }

    fun auditStats(): Map<String, Int> = AdminAuditActions.ALL.associateWith { audit.countOf(it) }

    // ==========================================================================================
    // P16：审计可编辑 / 可删除 / 可清空（用户明确要求「不是完全不可更改，而是可清空的日志」）
    // 客户端仍然只读；这里只给后台管理员用，每次操作本身都写一条运营审计。
    // ==========================================================================================

    /** 跨宿舍的宿舍审计分页（后台「宿舍审计」页）。 */
    fun dormEventPage(type: String?, query: String?, limit: Int, cursor: String?): AdminDormEventListDto {
        val (items, next, total) = events.pageAll(type = type, query = query, limit = limit, cursor = cursor)
        return AdminDormEventListDto(items = items, nextCursor = next, total = total)
    }

    /** 改一条宿舍审计的 `detail` / `type`。 */
    @Synchronized
    fun editDormEvent(
        id: String,
        body: AdminAuditPatchBody,
        actor: String,
        ip: String,
        requestId: String,
    ): StoredDormEvent {
        val before = events.findById(id) ?: throw notFound("审计事件不存在")
        val updated = events.update(id, detail = body.detail, type = body.type)
            ?: throw notFound("审计事件不存在")
        audit.append(
            action = "audit.edit",
            targetType = "dorm_event", targetId = id, targetName = updated.dormName,
            summary = "编辑宿舍审计：${before?.detail.orEmpty()} → ${updated.detail}",
            before = before?.detail.orEmpty(), after = updated.detail,
            ip = ip, requestId = requestId,
        )
        return updated
    }

    /** 删一条宿舍审计。 */
    @Synchronized
    fun deleteDormEvent(id: String, ip: String, requestId: String) {
        val before = events.findById(id) ?: throw notFound("审计事件不存在")
        events.delete(id)
        audit.append(
            action = "audit.delete",
            targetType = "dorm_event", targetId = id, targetName = before.dormName,
            summary = "删除宿舍审计（${before.type}）：${before.detail}",
            before = before.detail, after = "",
            ip = ip, requestId = requestId,
        )
    }

    /** 清空宿舍审计（可按 type 只清一类）。 */
    @Synchronized
    fun clearDormEvents(type: String?, ip: String, requestId: String): Int {
        val removed = events.clear(type)
        audit.append(
            action = "audit.clear",
            targetType = "dorm_event", targetId = type.orEmpty(), targetName = type ?: "全部",
            summary = "清空宿舍审计${if (type.isNullOrBlank()) "（全部）" else "（type=$type）"}：$removed 条",
            ip = ip, requestId = requestId,
        )
        return removed
    }

    /** 改一条运营审计的 `summary`。 */
    @Synchronized
    fun editAdminAudit(id: String, body: AdminAuditPatchBody): StoredAdminAudit =
        audit.update(id, summary = body.detail)
            ?: throw notFound("运营审计不存在")

    /** 删一条运营审计（超管）。 */
    @Synchronized
    fun deleteAdminAudit(id: String): Boolean =
        audit.delete(id).also { if (!it) throw notFound("运营审计不存在") }

    /** 清空运营审计（可按 action / targetType）。 */
    @Synchronized
    fun clearAdminAudits(action: String?, targetType: String?, actor: String): Int {
        val removed = audit.clear(action, targetType)
        // 清空动作本身也留痕（否则「谁清空的」就查不到了）
        audit.append(
            action = "audit.clear",
            targetType = "admin_audit",
            targetId = listOfNotNull(action, targetType).joinToString(","),
            summary = "清空运营审计（action=${action ?: "*"}, targetType=${targetType ?: "*"}）：$removed 条" +
                " · 操作人 $actor",
        )
        return removed
    }

    // ------------------------------------------------ P16：版本链 commit 的删除 / 清空

    /**
     * 删掉某一版 commit，并**重算整条链**（`reseal`），保证 `verify` 仍然通过。
     *
     * 只允许留至少 1 版（全删会让「账是什么」失去依据）；删完把当前快照对齐到最后一版。
     */
    @Synchronized
    fun deleteCommit(billId: String, version: Int, ip: String, requestId: String): AdminBillDto {
        val record = billForWrite(billId)
        val target = record.commits.firstOrNull { it.version == version }
            ?: throw ApiException(ApiCodes.BAD_PARAM, "该账单没有 v$version")
        if (record.commits.size <= 1) {
            throw ApiException(ApiCodes.BAD_PARAM, "至少要保留一个版本（否则这笔账就没有依据了）")
        }
        val remaining = record.commits.filterNot { it.version == version }
        val resealed = reseal(record.id, remaining)
        val head = resealed.last()
        val updated = record.copy(
            commits = resealed,
            headHash = head.hash,
            version = head.version,
            amountMinor = head.amountMinor,
            currency = head.currency,
            note = head.note,
            occurredAt = head.occurredAt,
            payerEmail = profiles.all().firstOrNull { UserIds.of(it.email) == head.payerId }?.email
                ?: record.payerEmail,
            updatedAt = OffsetDateTime.now().toString(),
        )
        if (!expenses.replace(updated)) throw notFound("账单不存在")
        audit.append(
            action = "bill.commit_delete",
            targetType = "bill", targetId = record.id, targetName = billLabel(record),
            summary = "删除 v$version 版本并重算整条链（剩余 ${resealed.size} 版）",
            before = describeBill(record), after = describeBill(updated),
            ip = ip, requestId = requestId,
        )
        return billDetail(record.id)
    }

    /**
     * 清空 commit 历史：**只保留最后一版**，并把它重编号成 v1（创世），重算链。
     *
     * 效果相当于「这笔记账从此只有一版」，历史列表里不再堆几十条改动。
     */
    @Synchronized
    fun clearCommits(billId: String, ip: String, requestId: String): AdminBillDto {
        val record = billForWrite(billId)
        val last = record.commits.lastOrNull() ?: throw ApiException(ApiCodes.BAD_PARAM, "这笔账单没有版本")
        val only = last.copy(version = 1, prevHash = ExpenseChain.GENESIS_PREV_HASH)
        val resealed = reseal(record.id, listOf(only))
        val head = resealed.single()
        val updated = record.copy(
            commits = resealed,
            headHash = head.hash,
            version = 1,
            amountMinor = head.amountMinor,
            currency = head.currency,
            note = head.note,
            occurredAt = head.occurredAt,
            updatedAt = OffsetDateTime.now().toString(),
        )
        if (!expenses.replace(updated)) throw notFound("账单不存在")
        audit.append(
            action = "bill.commit_clear",
            targetType = "bill", targetId = record.id, targetName = billLabel(record),
            summary = "清空版本历史（保留最后一版作 v1，链已重算）",
            before = describeBill(record), after = describeBill(updated),
            ip = ip, requestId = requestId,
        )
        return billDetail(record.id)
    }

    // ==========================================================================================
    // 内部：映射 / 校验 / 链
    // ==========================================================================================

    private fun requireUser(userId: String): StoredUser =
        profiles.byId(userId) ?: throw notFound("用户不存在")

    private fun notFound(message: String): ApiException =
        ApiException(ApiCodes.NOT_FOUND, message, status = 404)

    private fun requireExpectedVersion(expectedVersion: Int) {
        if (expectedVersion <= 0) {
            throw ApiException(ApiCodes.BAD_PARAM, "缺少 expectedVersion（页面当前看到的版本号）")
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

    private fun normalizeOccurredAt(raw: String): String = runCatching {
        OffsetDateTime.parse(raw).toString()
    }.getOrElse { throw ApiException(ApiCodes.BAD_PARAM, "记账时间格式不正确") }

    private fun cursorOffset(cursor: String?): Int {
        if (cursor.isNullOrBlank()) return 0
        return cursor.removePrefix("idx:").trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
    }

    private fun instantOf(iso: String): Instant =
        runCatching { OffsetDateTime.parse(iso).toInstant() }.getOrDefault(Instant.EPOCH)

    private fun inviteExpiry(dorm: StoredDorm): String? {
        val ttl = dorm.inviteCodeTtlSeconds ?: return null
        if (dorm.inviteCodeIssuedAt.isBlank()) return null
        return runCatching { OffsetDateTime.parse(dorm.inviteCodeIssuedAt).plusSeconds(ttl).toString() }.getOrNull()
    }

    /** 汇总：按币种合计，作废的只计笔数不计金额（与 `docs/api.md` §6.7 一致）。 */
    private fun totalsOf(bills: List<StoredExpense>): List<CurrencyTotalDto> =
        bills.filter { it.status != STATUS_REVOKED }
            .groupBy { it.currency }
            .map { (currency, list) ->
                CurrencyTotalDto(currency = currency, totalMinor = list.sumOf { it.amountMinor }, count = list.size)
            }
            .sortedBy { ExpenseValidation.currencies.indexOf(it.currency).let { i -> if (i < 0) Int.MAX_VALUE else i } }

    /** 整组链校验：返回（全部通过?, 第一个坏掉的版本号）。 */
    private fun verifyBills(bills: List<StoredExpense>): Pair<Boolean, Int?> {
        var broken: Int? = null
        for (bill in bills) {
            val result = verifyChain(bill)
            if (!result.first && broken == null) broken = result.second
        }
        return (broken == null) to broken
    }

    private fun verifyChain(bill: StoredExpense): Pair<Boolean, Int?> {
        val entries = bill.commits.map { commit ->
            ExpenseCommitEntry(
                payload = payloadOf(bill.id, commit),
                hash = commit.hash,
            )
        }
        val result = ExpenseChain.verify(bill.id, entries)
        return result.valid to result.brokenAtVersion
    }

    private fun payloadOf(expenseId: String, commit: StoredCommit): ExpenseCommitPayload = ExpenseCommitPayload(
        expenseId = expenseId,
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
    )

    /** 从 v1 起按顺序重算 hash 与 prevHash；返回新链（顺序按 version）。 */
    private fun reseal(expenseId: String, commits: List<StoredCommit>): List<StoredCommit> {
        var prev = ExpenseChain.GENESIS_PREV_HASH
        return commits.sortedBy { it.version }.map { commit ->
            val withPrev = commit.copy(prevHash = prev)
            val hash = ExpenseChain.hash(payloadOf(expenseId, withPrev))
            prev = hash
            withPrev.copy(hash = hash)
        }
    }

    private fun adminCommit(
        expenseId: String,
        version: Int,
        op: String,
        fields: List<String>,
        prevHash: String,
        createdAt: String,
        amountMinor: Long,
        currency: String,
        note: String,
        occurredAt: String,
        payerEmail: String,
        reason: String,
    ): StoredCommit {
        val payload = ExpenseCommitPayload(
            expenseId = expenseId,
            version = version,
            authorId = UserIds.of(AdminActor.EMAIL),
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
            authorEmail = AdminActor.EMAIL,
            createdAt = createdAt,
            op = op,
            fields = fields,
            amountMinor = amountMinor,
            currency = currency,
            note = note,
            occurredAt = occurredAt,
            payerId = payload.payerId,
            origin = "admin",
            reason = reason,
        )
    }

    private fun payerEmailOf(payerId: String, fallback: String): String {
        if (payerId.isBlank()) return fallback
        val match = profiles.all().firstOrNull { UserIds.of(it.email) == payerId }
        return match?.email ?: fallback
    }

    private fun StoredExpense.isModified(): Boolean =
        version > 1 || adminPatchCount > 0 || commits.size > 1

    private fun StoredExpense.toAdminBill(dorm: StoredDorm?, includeCommits: Boolean): AdminBillDto {
        val chain = verifyChain(this)
        val tagList = buildList {
            addAll(this@toAdminBill.tags)
            if (adminPatchCount > 0 && TAG_ADMIN_PATCHED !in this@toAdminBill.tags) add(TAG_ADMIN_PATCHED)
        }
        return AdminBillDto(
            id = id,
            dormId = dormId,
            dormUid = dorm?.uid.orEmpty(),
            dormName = dorm?.name.orEmpty(),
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
            status = status,
            lastOp = lastOp,
            category = category,
            splits = splitDtos(),
            tags = tagList,
            historyCount = commits.size,
            adminPatchCount = adminPatchCount,
            adminEditedAt = adminEditedAt,
            adminEditedBy = adminEditedBy,
            modified = isModified(),
            commits = if (includeCommits) commits.map { it.toAdminCommit() } else emptyList(),
            verifyValid = chain.first,
            verifyBrokenAt = chain.second,
        )
    }

    private fun StoredCommit.toAdminCommit(): AdminBillCommitDto = AdminBillCommitDto(
        version = version,
        hash = hash,
        prevHash = prevHash,
        authorId = UserIds.of(authorEmail),
        authorName = if (authorEmail.equals(AdminActor.EMAIL, ignoreCase = true)) {
            AdminActor.NAME
        } else {
            profiles.displayName(authorEmail)
        },
        origin = origin,
        reason = reason,
        rewritten = rewritten,
        createdAt = createdAt,
        op = op,
        fields = fields,
        snapshot = ExpenseSnapshotDto(
            amountMinor = amountMinor,
            currency = currency,
            note = note,
            occurredAt = occurredAt,
            payerId = payerId,
        ),
    )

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

    private fun StoredTerm.toDto(): TermDto = TermDto(
        id = id,
        name = name,
        startDate = startDate,
        endDate = endDate,
        updatedAt = updatedAt,
        updatedBy = updatedByEmail?.let { UserIds.of(it) },
    )

    private fun describeDorm(dorm: StoredDorm): String = "name=${dorm.name}, uid=${dorm.uid}, archived=${dorm.archived}, members=${dorm.memberEmails.size}, leader=${dorm.leaderEmail.ifBlank { "-" }}"

    private fun describeUser(user: StoredUser): String =
        "nickname=${user.nickname}, school=${user.school ?: "-"}, disabled=${user.disabled}"

    private fun billLabel(bill: StoredExpense): String =
        "${bill.id}（${bill.currency} ${bill.amountMinor / 100.0}）"

    private fun describeBill(bill: StoredExpense): String = jsonOf(
        mapOf(
            "amountMinor" to bill.amountMinor,
            "currency" to bill.currency,
            "note" to bill.note,
            "occurredAt" to bill.occurredAt,
            "payerId" to UserIds.of(bill.payerEmail),
            "category" to bill.category,
            "status" to bill.status,
            "splitMemberIds" to bill.splitEmails.map { UserIds.of(it) },
            "version" to bill.version,
            "headHash" to bill.headHash,
            "tags" to bill.tags,
        ),
    )

    private fun describeCommit(commit: StoredCommit): String = jsonOf(
        mapOf(
            "version" to commit.version,
            "amountMinor" to commit.amountMinor,
            "currency" to commit.currency,
            "note" to commit.note,
            "occurredAt" to commit.occurredAt,
            "payerId" to commit.payerId,
            "hash" to commit.hash,
            "rewritten" to commit.rewritten,
        ),
    )

    private fun jsonOf(values: Map<String, Any?>): String {
        val element: JsonElement = buildJsonObject {
            values.forEach { (key, value) ->
                when (value) {
                    null -> put(key, kotlinx.serialization.json.JsonNull)
                    is Boolean -> put(key, value)
                    is Int -> put(key, value)
                    is Long -> put(key, value)
                    is String -> put(key, value)
                    is List<*> -> put(
                        key,
                        kotlinx.serialization.json.JsonArray(value.map { kotlinx.serialization.json.JsonPrimitive(it.toString()) }),
                    )
                    else -> put(key, value.toString())
                }
            }
        }
        return element.toString()
    }

    private companion object {
        const val MAX_PAGE_SIZE = 200
        const val MAX_INVITE_TTL_SECONDS = 315_360_000L
        const val STATUS_ACTIVE = "active"
        const val STATUS_REVOKED = "revoked"
        const val TAG_ADMIN_PATCHED = "admin-patched"
        const val TAG_CHAIN_REWRITTEN = "chain-rewritten"
    }
}
