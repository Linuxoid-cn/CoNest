package com.kernixdev.conest.data.mock

import com.kernixdev.conest.core.config.AppConfig
import com.kernixdev.conest.core.net.ApiEnvelope
import com.kernixdev.conest.core.net.AppJson
import com.kernixdev.conest.core.net.AuthApi
import com.kernixdev.conest.core.net.ConestApi
import com.kernixdev.conest.core.net.dto.AttachFileRequest
import com.kernixdev.conest.core.net.dto.AppUpdateDto
import com.kernixdev.conest.core.net.dto.AuthSessionDto
import com.kernixdev.conest.core.net.dto.AvatarPresetDto
import com.kernixdev.conest.core.net.dto.AvatarPresetsDto
import com.kernixdev.conest.core.net.dto.CreateDormRequest
import com.kernixdev.conest.core.net.dto.CreateExpenseRequest
import com.kernixdev.conest.core.net.dto.DebtListDto
import com.kernixdev.conest.core.net.dto.CreateTermRequest
import com.kernixdev.conest.core.net.dto.CurrencyTotalDto
import com.kernixdev.conest.core.net.dto.DormAuditEventDto
import com.kernixdev.conest.core.net.dto.DormAuditListDto
import com.kernixdev.conest.core.net.dto.DormDto
import com.kernixdev.conest.core.net.dto.DormMemberDto
import com.kernixdev.conest.core.net.dto.EmailCodeDto
import com.kernixdev.conest.core.net.dto.EmailCodeRequest
import com.kernixdev.conest.core.net.dto.ExpenseChangeDto
import com.kernixdev.conest.core.net.dto.ExpenseCommitDto
import com.kernixdev.conest.core.net.dto.ExpenseDto
import com.kernixdev.conest.core.net.dto.ExpenseHistoryDto
import com.kernixdev.conest.core.net.dto.ExpenseListDto
import com.kernixdev.conest.core.net.dto.ExpenseSnapshotDto
import com.kernixdev.conest.core.net.dto.ExpenseSplitDto
import com.kernixdev.conest.core.net.dto.ExpenseSummaryDto
import com.kernixdev.conest.core.net.dto.ExpenseVerifyDto
import com.kernixdev.conest.core.net.dto.JoinDormRequest
import com.kernixdev.conest.core.net.dto.LoginRequest
import com.kernixdev.conest.core.net.dto.MeDto
import com.kernixdev.conest.core.net.dto.MemberListDto
import com.kernixdev.conest.core.net.dto.PayQrRequest
import com.kernixdev.conest.core.net.dto.SettleRejectRequest
import com.kernixdev.conest.core.net.dto.SettleRequestRequest
import com.kernixdev.conest.core.net.dto.RepaymentOverviewDto
import com.kernixdev.conest.core.net.dto.RefreshRequest
import com.kernixdev.conest.core.net.dto.RegisterRequest
import com.kernixdev.conest.core.net.dto.RemovedDormDto
import com.kernixdev.conest.core.net.dto.RemovedDormListDto
import com.kernixdev.conest.core.net.dto.RestoreExpenseRequest
import com.kernixdev.conest.core.net.dto.RevokeExpenseRequest
import com.kernixdev.conest.core.net.dto.SchoolCatalogDto
import com.kernixdev.conest.core.net.dto.TermDto
import com.kernixdev.conest.core.net.dto.TermListDto
import com.kernixdev.conest.core.net.dto.TransferLeaderRequest
import com.kernixdev.conest.core.net.dto.UpdateDormRequest
import com.kernixdev.conest.core.net.dto.UpdateExpenseRequest
import com.kernixdev.conest.core.net.dto.UpdateInviteTtlRequest
import com.kernixdev.conest.core.net.dto.UpdateMeRequest
import com.kernixdev.conest.core.net.dto.UpdateTermFieldsRequest
import com.kernixdev.conest.core.net.dto.UpdateTermRequest
import com.kernixdev.conest.core.net.dto.UploadTicketDto
import com.kernixdev.conest.core.net.dto.UploadTicketRequest
import com.kernixdev.conest.core.validation.AuthValidation
import com.kernixdev.conest.core.validation.ExpenseChain
import com.kernixdev.conest.core.validation.ExpenseCommitEntry
import com.kernixdev.conest.core.validation.ExpenseCommitPayload
import com.kernixdev.conest.core.validation.ExpenseValidation
import com.kernixdev.conest.core.validation.TermValidation
import com.kernixdev.conest.data.local.SchoolAssetSource
import com.kernixdev.conest.data.model.School
import com.kernixdev.conest.data.model.SchoolType
import com.kernixdev.conest.data.model.SummaryPeriod
import kotlinx.coroutines.delay
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.TemporalAdjusters
import java.util.Base64

/**
 * 本地 Mock 数据源：同时实现 [ConestApi] 与 [AuthApi]，与真实后端**同一套接口签名**。
 *
 * 联调约定（`docs/api.md` §8）：
 * - 邮箱验证码固定 `123456`（[AppConfig.MOCK_EMAIL_CODE]）；
 * - 每个方法模拟网络延迟，UI 加载态能真实跑起来；
 * - 令牌格式为 `mock.<base64(用户 JSON)>.<过期戳>`，`GET /me` 直接从令牌还原用户，
 *   所以杀进程重开后仍能保持登录（用户表本身只在内存里，登出后可重新注册）；
 * - 用 `error@conest.local` 登录可复现「邮箱或密码错误（1004）」。
 */
class MockConestApi(
    private val profileStore: MockProfileStore,
    private val dormStore: MockDormStore,
    private val expenseStore: MockExpenseStore,
    private val schoolSource: SchoolAssetSource,
    private val eventStore: MockDormEventStore,
    private val tokenProvider: () -> String? = { null },
) : ConestApi, AuthApi {

    /** email → 昵称/密码（内存态，杀进程即清空）。 */
    private val nicknames = mutableMapOf<String, String>()
    private val passwords = mutableMapOf<String, String>()

    /** Idempotency-Key → 账单 id（内存态；真实后端保留 24h，Mock 只保证本次进程内不重复）。 */
    private val expenseIdempotency = mutableMapOf<String, String>()

    // ---------------------------------------------------------------- ConestApi

    override suspend fun getMe(): ApiEnvelope<MeDto> {
        delay(NETWORK_DELAY_MS)
        val tokenUser = tokenProvider()?.let(::decodeUser)
            ?: return fail(1005, "登录状态已失效，请重新登录")
        // 改过昵称/头像的用户以「服务端表」为准
        return ok(withMockAvatar(profileStore.get(tokenUser.email) ?: tokenUser))
    }

    override suspend fun updateMe(body: UpdateMeRequest): ApiEnvelope<MeDto> {
        delay(NETWORK_DELAY_MS)
        val tokenUser = tokenProvider()?.let(::decodeUser)
            ?: return fail(1005, "登录状态已失效，请重新登录")
        val current = profileStore.get(tokenUser.email) ?: tokenUser
        val nickname = body.nickname?.trim()?.takeIf { it.isNotEmpty() } ?: current.nickname
        if (nickname.length > NICKNAME_MAX) return fail(1001, "昵称最多 20 个字符")
        val updated = current.copy(
            nickname = nickname,
            avatarUrl = body.avatarUrl ?: current.avatarUrl,
            school = body.school ?: current.school,
        )
        profileStore.put(updated)
        return ok(updated)
    }

    override suspend fun avatarPresets(): ApiEnvelope<AvatarPresetsDto> {
        delay(NETWORK_DELAY_MS / 2)
        // 预留接口：真实后端下发内置头像图片地址，P2 只打通链路不做展示
        val base = AppConfig.apiBaseUrl.trimEnd('/')
        val items = (1..4).map { index ->
            AvatarPresetDto(id = "preset_%02d".format(index), url = "$base/avatars/preset/$index.png")
        }
        return ok(AvatarPresetsDto(items = items))
    }

    /**
     * `GET /app/update`：Mock 恒返回「没有新版本」。
     *
     * 本地调试不该被更新弹窗打断；要看弹窗就把 `conest.mockApi` 关掉、指向真实服务端。
     */
    override suspend fun appUpdate(channel: String, versionCode: Int): ApiEnvelope<AppUpdateDto> {
        delay(NETWORK_DELAY_MS / 2)
        return ok(AppUpdateDto(enabled = false, channel = channel, latest = null))
    }

    override suspend fun requestUploadTicket(body: UploadTicketRequest): ApiEnvelope<UploadTicketDto> {        delay(NETWORK_DELAY_MS)
        if (body.sizeBytes <= 0L) return fail(4001, "图片读取失败，请重新选择")
        if (body.sizeBytes > AVATAR_MAX_BYTES) return fail(4001, "图片过大，请选择 5 MB 以内的图片")
        val stamp = System.currentTimeMillis()
        return ok(
            UploadTicketDto(
                uploadUrl = "https://openlist.mock.conest/api/fs/put",
                method = "PUT",
                headers = mapOf("Authorization" to "mock-ticket-$stamp"),
                fileUrl = "https://cdn.mock.conest/avatars/$stamp.jpg",
                expiresAt = null,
            ),
        )
    }

    // ------------------------------------------------------------------- AuthApi

    override suspend fun sendEmailCode(body: EmailCodeRequest): ApiEnvelope<EmailCodeDto> {
        delay(NETWORK_DELAY_MS)
        AuthValidation.emailError(body.email)?.let { return fail(1001, it) }
        return ok(EmailCodeDto(cooldownSeconds = 60))
    }

    override suspend fun register(body: RegisterRequest): ApiEnvelope<AuthSessionDto> {
        delay(NETWORK_DELAY_MS)
        AuthValidation.emailError(body.email)?.let { return fail(1001, it) }
        AuthValidation.nicknameError(body.nickname)?.let { return fail(1001, it) }
        val passwordError = AuthValidation.passwordError(body.password)
        if (passwordError != null) return fail(1001, passwordError)
        if (body.code.trim() != AppConfig.MOCK_EMAIL_CODE) return fail(1003, "邮箱验证码错误或已过期")

        val email = body.email.trim().lowercase()
        if (passwords.containsKey(email)) return fail(1002, "该邮箱已注册，请直接登录")

        passwords[email] = body.password
        nicknames[email] = body.nickname.trim()
        return ok(issueSession(email, nicknames.getValue(email)))
    }

    override suspend fun login(body: LoginRequest): ApiEnvelope<AuthSessionDto> {
        delay(NETWORK_DELAY_MS)
        AuthValidation.emailError(body.email)?.let { return fail(1001, it) }
        if (body.password.isEmpty()) return fail(1001, "请输入密码")

        val email = body.email.trim().lowercase()
        if (body.code.isNotBlank() && body.code.trim() != AppConfig.MOCK_EMAIL_CODE) {
            return fail(1003, "邮箱验证码错误或已过期")
        }
        // 指定邮箱用来复现错误提示
        if (email == ERROR_EMAIL) return fail(1004, "邮箱或密码错误")

        val storedPassword = passwords[email]
        if (storedPassword != null && storedPassword != body.password) {
            return fail(1004, "邮箱或密码错误")
        }
        // 未注册过的邮箱在 Mock 下允许直接登录（便于联调），昵称取邮箱前缀
        val nickname = nicknames[email] ?: email.substringBefore('@')
        return ok(issueSession(email, nickname))
    }

    override suspend fun refresh(body: RefreshRequest): ApiEnvelope<AuthSessionDto> {
        delay(NETWORK_DELAY_MS / 2)
        val user = decodeUser(body.refreshToken) ?: return fail(1005, "登录状态已失效，请重新登录")
        return ok(issueSession(user.email, user.nickname))
    }

    override suspend fun logout(): ApiEnvelope<Unit> {
        delay(NETWORK_DELAY_MS / 2)
        return ApiEnvelope(code = 0, message = "ok", data = null, requestId = nextRequestId())
    }

    // ------------------------------------------------------------------ 宿舍

    override suspend fun createDorm(body: CreateDormRequest): ApiEnvelope<DormDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val name = body.name.trim()
        if (name.isEmpty()) return fail(1001, "请输入宿舍名")
        if (name.length > DORM_NAME_MAX) return fail(1001, "宿舍名最多 20 个字符")
        if (dormStore.isInDorm(user.email)) return fail(2001, "你已经在宿舍里了")

        val dorm = dormStore.create(user.email, name)
        eventStore.append(
            dormId = dorm.id,
            dormName = dorm.name,
            type = MockDormEventType.DORM_CREATED,
            actorEmail = user.email,
            detail = "创建宿舍「${dorm.name}」",
        )
        return ok(dorm.toDto(user.email))
    }

    override suspend fun joinDorm(body: JoinDormRequest): ApiEnvelope<DormDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val code = body.inviteCode.trim().uppercase()
        if (code.length != INVITE_LENGTH) return fail(1001, "邀请码为 6 位大写字母或数字")
        if (dormStore.isInDorm(user.email)) return fail(2001, "你已经在宿舍里了")

        val dorm = dormStore.findByCode(code) ?: return fail(2002, "邀请码无效")
        // P10：邀请码可能设了有效期（2004 = 已过期）
        if (dorm.inviteExpired()) {
            return fail(2004, "邀请码已过期，请向宿舍长要新码")
        }
        val joined = dormStore.join(user.email, dorm.id) ?: return fail(2002, "邀请码无效")
        return ok(joined.toDto(user.email))
    }

    override suspend fun currentDorm(): ApiEnvelope<DormDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        return ok(dorm.toDto(user.email))
    }

    override suspend fun transferLeader(body: TransferLeaderRequest): ApiEnvelope<DormDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        // 只有现任宿舍长能转让（服务端另有管理权限，Mock 不模拟）
        if (!dorm.leaderEmail.equals(user.email, ignoreCase = true)) {
            return fail(3005, "只有宿舍长可以转让宿舍长")
        }
        if (body.memberId.isBlank()) return fail(1001, "请选择新的宿舍长")
        val newLeaderEmail = dorm.memberEmails.firstOrNull { userIdOf(it) == body.memberId }
            ?: return fail(3004, "该成员不在本宿舍")
        if (newLeaderEmail.equals(user.email, ignoreCase = true)) {
            return fail(1001, "你已经是宿舍长了")
        }
        val updated = dormStore.transferLeader(dorm.id, newLeaderEmail)
            ?: return fail(3004, "该成员不在本宿舍")
        eventStore.append(
            dormId = updated.id,
            dormName = updated.name,
            type = MockDormEventType.DORM_LEADER_TRANSFERRED,
            actorEmail = user.email,
            targetEmail = newLeaderEmail,
            detail = "宿舍长转让给 ${displayName(newLeaderEmail)}",
        )
        return ok(updated.toDto(user.email))
    }

    override suspend fun renameDorm(body: UpdateDormRequest): ApiEnvelope<DormDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        if (!dorm.leaderEmail.equals(user.email, ignoreCase = true)) {
            return fail(3005, "只有宿舍长可以改宿舍名")
        }
        val name = body.name.trim()
        if (name.isEmpty()) return fail(1001, "请输入宿舍名")
        if (name.length > DORM_NAME_MAX) return fail(1001, "宿舍名最多 20 个字符")
        val updated = dormStore.rename(dorm.id, name) ?: return fail(2003, "还没有加入宿舍")
        eventStore.append(
            dormId = updated.id,
            dormName = updated.name,
            type = MockDormEventType.DORM_RENAMED,
            actorEmail = user.email,
            targetName = updated.name,
            detail = "\"${dorm.name}\" -> \"${updated.name}\"",
        )
        return ok(updated.toDto(user.email))
    }

    override suspend fun removeMember(memberId: String): ApiEnvelope<DormDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        if (!dorm.leaderEmail.equals(user.email, ignoreCase = true)) {
            return fail(3005, "只有宿舍长可以移除成员")
        }
        val targetEmail = dorm.memberEmails.firstOrNull { userIdOf(it) == memberId }
            ?: return fail(3004, "该成员不在本宿舍")
        if (targetEmail.equals(dorm.leaderEmail, ignoreCase = true)) {
            return fail(1001, "宿舍长不能移除自己，请先把宿舍长转让给其他室友")
        }
        val updated = dormStore.removeMember(dorm.id, targetEmail)
            ?: return fail(3004, "该成员不在本宿舍")
        // 被移除者靠这条审计事件在 `GET /me/removed` 里看到「你已被移出 X」
        eventStore.append(
            dormId = updated.id,
            dormName = updated.name,
            type = MockDormEventType.DORM_MEMBER_REMOVED,
            actorEmail = user.email,
            targetEmail = targetEmail,
            detail = "移除了 ${displayName(targetEmail)}",
        )
        return ok(updated.toDto(user.email))
    }

    override suspend fun dormMembers(): ApiEnvelope<MemberListDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")

        val items = dorm.memberEmails.map { email ->
            val profile = profileStore.get(email)
            DormMemberDto(
                id = userIdOf(email),
                nickname = displayName(email),
                avatarUrl = profile?.avatarUrl?.takeIf { it.isNotBlank() } ?: MockAvatarSource.urlFor(email),
                joinedAt = dorm.joinedAt[email] ?: dorm.createdAt,
            )
        }.sortedWith(compareBy({ it.joinedAt }, { it.id }))

        return ok(MemberListDto(items = items))
    }

    // ------------------------------------------------------------------ 账单

    override suspend fun expenses(
        limit: Int,
        cursor: String?,
        tz: String,
        settle: String?,
    ): ApiEnvelope<ExpenseListDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")

        val pageSize = limit.coerceIn(1, MAX_PAGE_SIZE)
        val offset = cursor?.removePrefix(CURSOR_PREFIX)?.toIntOrNull() ?: 0
        // Mock 的还款状态固定在 dto 里由 settlement 决定；过滤口径与真实后端一致
        val all = expenseStore.listOf(dorm.id)
        val page = all.drop(offset).take(pageSize)
        val consumed = offset + page.size
        // tz 只影响服务端按日期切分（统计用）；列表出参是带偏移量的 ISO-8601，客户端按设备时区显示
        return ok(
            ExpenseListDto(
                items = page.map { it.toDto(it.commits.size) },
                nextCursor = if (consumed < all.size) "$CURSOR_PREFIX$consumed" else null,
            ),
        )
    }

    // ------------------------------------------------------------------ P15：Mock 的兜底
    // 凭据上传 / 还款状态在 Mock 里没有落盘实现：返回一个明确的中文错误，
    // 而不是静默成功（避免离线调试时误以为功能可用）。真实后端已完整实现。

    override suspend fun setPayQr(body: PayQrRequest): ApiEnvelope<MeDto> =
        fail(5000, "离线 Mock 不支持收款码，请连接真实后端")

    override suspend fun uploadFile(id: String, body: okhttp3.RequestBody): ApiEnvelope<UploadTicketDto> =
        fail(5000, "离线 Mock 不支持文件上传，请连接真实后端")

    override suspend fun attachFile(id: String, body: AttachFileRequest): ApiEnvelope<ExpenseDto> =
        fail(5000, "离线 Mock 不支持凭据附件，请连接真实后端")

    override suspend fun detachFile(id: String, attachmentId: String): ApiEnvelope<ExpenseDto> =
        fail(5000, "离线 Mock 不支持凭据附件，请连接真实后端")

    override suspend fun requestSettle(id: String, body: SettleRequestRequest): ApiEnvelope<ExpenseDto> =
        fail(5000, "离线 Mock 不支持还款状态，请连接真实后端")

    override suspend fun confirmSettle(id: String): ApiEnvelope<ExpenseDto> =
        fail(5000, "离线 Mock 不支持还款状态，请连接真实后端")

    override suspend fun rejectSettle(id: String, body: SettleRejectRequest): ApiEnvelope<ExpenseDto> =
        fail(5000, "离线 Mock 不支持还款状态，请连接真实后端")

    override suspend fun debts(): ApiEnvelope<DebtListDto> = fail(5000, "离线 Mock 不支持债务汇总，请连接真实后端")

    override suspend fun repayments(): ApiEnvelope<RepaymentOverviewDto> =
        fail(5000, "离线 Mock 不支持还款中心，请连接真实后端")

    override suspend fun remind(id: String): ApiEnvelope<ExpenseDto> = fail(5000, "离线 Mock 不支持催收，请连接真实后端")

    override suspend fun createExpense(
        idempotencyKey: String,
        body: CreateExpenseRequest,
    ): ApiEnvelope<ExpenseDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")

        // 幂等：同一个 key 重放（弱网重试/连点）返回首次结果，不写第二条
        expenseIdempotency[idempotencyKey]?.let { expenseId ->
            expenseStore.findById(expenseId)?.let { return ok(it.toDto(it.commits.size)) }
        }

        ExpenseValidation.amountError(body.amountMinor)?.let { return fail(3003, it) }
        ExpenseValidation.currencyError(body.currency)?.let { return fail(1001, it) }
        ExpenseValidation.categoryError(body.category)?.let { return fail(1001, it) }
        val note = body.note.trim()
        ExpenseValidation.noteError(note)?.let { return fail(1001, it) }

        val payerEmail = dorm.memberEmails.firstOrNull { userIdOf(it) == body.payerId }
            ?: return fail(3004, "付款人不是本宿舍成员")

        val splitEmails = resolveSplitMembers(dorm, body.splitMemberIds)
            ?: return fail(3004, "分摊成员里有不属于本宿舍的人")

        val occurredAt = if (body.occurredAt.isBlank()) {
            OffsetDateTime.now().toString()
        } else {
            try {
                OffsetDateTime.parse(body.occurredAt).toString()
            } catch (_: DateTimeParseException) {
                return fail(1001, "记账时间格式不正确")
            }
        }

        val now = OffsetDateTime.now().toString()
        val expenseId = expenseStore.nextId()
        val payload = ExpenseCommitPayload(
            expenseId = expenseId,
            version = 1,
            authorId = userIdOf(user.email),
            createdAt = now,
            op = "create",
            fields = ExpenseChain.CREATE_FIELDS,
            prevHash = ExpenseChain.GENESIS_PREV_HASH,
            amountMinor = body.amountMinor,
            currency = body.currency,
            note = note,
            occurredAt = occurredAt,
            payerId = userIdOf(payerEmail),
        )
        val headHash = ExpenseChain.hash(payload)
        val genesis = MockCommitRecord(
            version = 1,
            hash = headHash,
            prevHash = payload.prevHash,
            authorEmail = user.email,
            createdAt = now,
            op = "create",
            fields = ExpenseChain.CREATE_FIELDS,
            amountMinor = body.amountMinor,
            currency = body.currency,
            note = note,
            occurredAt = occurredAt,
            payerId = payload.payerId,
        )
        val record = MockExpenseRecord(
            id = expenseId,
            dormId = dorm.id,
            amountMinor = body.amountMinor,
            currency = body.currency,
            note = note,
            payerEmail = payerEmail,
            occurredAt = occurredAt,
            createdAt = now,
            updatedAt = now,
            version = 1,
            headHash = headHash,
            authorEmail = user.email,
            commits = listOf(genesis),
            category = body.category,
            splitEmails = splitEmails,
            lastOp = "create",
        )
        expenseStore.add(record)
        expenseIdempotency[idempotencyKey] = expenseId
        return ok(record.toDto(record.commits.size))
    }

    override suspend fun expenseDetail(id: String): ApiEnvelope<ExpenseDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        val record = currentDormExpense(id, dorm.id) ?: return fail(3001, "账单不存在")
        return ok(record.toDto(record.commits.size))
    }

    override suspend fun updateExpense(
        id: String,
        body: UpdateExpenseRequest,
    ): ApiEnvelope<ExpenseDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        val record = currentDormExpense(id, dorm.id) ?: return fail(3001, "账单不存在")

        // 编辑权限：只有宿舍长（服务端另有管理权限，Mock 不模拟）
        if (!dorm.leaderEmail.equals(user.email, ignoreCase = true)) {
            return fail(3005, "只有宿舍长可以修改账单")
        }
        if (record.status == STATUS_REVOKED) {
            return fail(3006, "这笔账已作废，不能再修改")
        }

        // 乐观锁：客户端看到的版本不是当前版本 → 3002，让它拉最新再改
        if (body.expectedVersion != record.version) {
            return fail(3002, "账单已被修改，请刷新后重试")
        }

        val newAmount = body.amountMinor ?: record.amountMinor
        ExpenseValidation.amountError(newAmount)?.let { return fail(3003, it) }
        val newCurrency = body.currency ?: record.currency
        ExpenseValidation.currencyError(newCurrency)?.let { return fail(1001, it) }
        val newNote = (body.note ?: record.note).trim()
        ExpenseValidation.noteError(newNote)?.let { return fail(1001, it) }
        val newCategory = body.category ?: record.category
        ExpenseValidation.categoryError(newCategory)?.let { return fail(1001, it) }

        val newPayerEmail = if (body.payerId != null && body.payerId != userIdOf(record.payerEmail)) {
            dorm.memberEmails.firstOrNull { userIdOf(it) == body.payerId }
                ?: return fail(3004, "付款人不是本宿舍成员")
        } else {
            record.payerEmail
        }

        val newSplitEmails = body.splitMemberIds?.let { ids ->
            resolveSplitMembers(dorm, ids) ?: return fail(3004, "分摊成员里有不属于本宿舍的人")
        } ?: record.splitEmails

        val newOccurredAt = body.occurredAt?.takeIf { it.isNotBlank() }?.let { raw ->
            try {
                OffsetDateTime.parse(raw).toString()
            } catch (_: DateTimeParseException) {
                return fail(1001, "记账时间格式不正确")
            }
        } ?: record.occurredAt

        // change.fields：本次实际变化的字段名，按字段名升序
        // （前五项是版本链覆盖的快照字段，后两项是展示元数据）
        val fields = buildList {
            if (newAmount != record.amountMinor) add("amountMinor")
            if (newCurrency != record.currency) add("currency")
            if (newNote != record.note) add("note")
            if (newOccurredAt != record.occurredAt) add("occurredAt")
            if (newPayerEmail != record.payerEmail) add("payerId")
            if (newCategory != record.category) add("category")
            if (newSplitEmails != record.splitEmails) add("splitMemberIds")
        }.sorted()

        // 没有任何变化：不写 commit，直接返回当前状态
        if (fields.isEmpty()) return ok(record.toDto(record.commits.size))

        val now = OffsetDateTime.now().toString()
        val version = record.version + 1
        val payload = ExpenseCommitPayload(
            expenseId = record.id,
            version = version,
            authorId = userIdOf(user.email),
            createdAt = now,
            op = "edit",
            fields = fields,
            prevHash = record.headHash,
            amountMinor = newAmount,
            currency = newCurrency,
            note = newNote,
            occurredAt = newOccurredAt,
            payerId = userIdOf(newPayerEmail),
        )
        val chainHash = ExpenseChain.hash(payload)
        val commit = MockCommitRecord(
            version = version,
            hash = chainHash,
            prevHash = payload.prevHash,
            authorEmail = user.email,
            createdAt = now,
            op = "edit",
            fields = fields,
            amountMinor = newAmount,
            currency = newCurrency,
            note = newNote,
            occurredAt = newOccurredAt,
            payerId = payload.payerId,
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
            headHash = chainHash,
            lastOp = "edit",
            commits = record.commits + commit,
        )
        if (!expenseStore.replace(updated)) return fail(3001, "账单不存在")
        return ok(updated.toDto(updated.commits.size))
    }

    /**
     * 作废账单（`POST /expenses/{id}/revoke`）：写一版 `op = revoke` 的 commit，不删除任何历史。
     *
     * 已作废再作废返回 `3006`；版本不符返回 `3002`；非宿舍长返回 `3005`。
     */
    override suspend fun revokeExpense(
        id: String,
        body: RevokeExpenseRequest,
    ): ApiEnvelope<ExpenseDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        val record = currentDormExpense(id, dorm.id) ?: return fail(3001, "账单不存在")

        if (!dorm.leaderEmail.equals(user.email, ignoreCase = true)) {
            return fail(3005, "只有宿舍长可以作废账单")
        }
        if (record.status == STATUS_REVOKED) return fail(3006, "这笔账已经作废了")
        if (body.expectedVersion != record.version) {
            return fail(3002, "账单已被修改，请刷新后重试")
        }

        val now = OffsetDateTime.now().toString()
        val version = record.version + 1
        val payload = ExpenseCommitPayload(
            expenseId = record.id,
            version = version,
            authorId = userIdOf(user.email),
            createdAt = now,
            op = "revoke",
            fields = emptyList(),
            prevHash = record.headHash,
            amountMinor = record.amountMinor,
            currency = record.currency,
            note = record.note,
            occurredAt = record.occurredAt,
            payerId = userIdOf(record.payerEmail),
        )
        val chainHash = ExpenseChain.hash(payload)
        val commit = MockCommitRecord(
            version = version,
            hash = chainHash,
            prevHash = payload.prevHash,
            authorEmail = user.email,
            createdAt = now,
            op = "revoke",
            fields = emptyList(),
            amountMinor = record.amountMinor,
            currency = record.currency,
            note = record.note,
            occurredAt = record.occurredAt,
            payerId = payload.payerId,
        )
        val updated = record.copy(
            updatedAt = now,
            version = version,
            headHash = chainHash,
            status = STATUS_REVOKED,
            lastOp = "revoke",
            commits = record.commits + commit,
        )
        if (!expenseStore.replace(updated)) return fail(3001, "账单不存在")
        return ok(updated.toDto(updated.commits.size))
    }

    /**
     * 撤销作废（`POST /expenses/{id}/restore`）：追加一版 `op = restore` 的 commit，
     * 把 `status` 拉回 `active`。历史里同时留着「作废」和「恢复」两条记录。
     */
    override suspend fun restoreExpense(
        id: String,
        body: RestoreExpenseRequest,
    ): ApiEnvelope<ExpenseDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        val record = currentDormExpense(id, dorm.id) ?: return fail(3001, "账单不存在")

        if (!dorm.leaderEmail.equals(user.email, ignoreCase = true)) {
            return fail(3005, "只有宿舍长可以恢复账单")
        }
        if (record.status != STATUS_REVOKED) return fail(1001, "这笔账没有作废，不需要恢复")
        if (body.expectedVersion != record.version) {
            return fail(3002, "账单已被修改，请刷新后重试")
        }

        val now = OffsetDateTime.now().toString()
        val version = record.version + 1
        val payload = ExpenseCommitPayload(
            expenseId = record.id,
            version = version,
            authorId = userIdOf(user.email),
            createdAt = now,
            op = "restore",
            fields = emptyList(),
            prevHash = record.headHash,
            amountMinor = record.amountMinor,
            currency = record.currency,
            note = record.note,
            occurredAt = record.occurredAt,
            payerId = userIdOf(record.payerEmail),
        )
        val chainHash = ExpenseChain.hash(payload)
        val commit = MockCommitRecord(
            version = version,
            hash = chainHash,
            prevHash = payload.prevHash,
            authorEmail = user.email,
            createdAt = now,
            op = "restore",
            fields = emptyList(),
            amountMinor = record.amountMinor,
            currency = record.currency,
            note = record.note,
            occurredAt = record.occurredAt,
            payerId = payload.payerId,
        )
        val updated = record.copy(
            updatedAt = now,
            version = version,
            headHash = chainHash,
            status = STATUS_ACTIVE,
            lastOp = "restore",
            commits = record.commits + commit,
        )
        if (!expenseStore.replace(updated)) return fail(3001, "账单不存在")
        return ok(updated.toDto(updated.commits.size))
    }

    override suspend fun expenseHistory(
        id: String,
        limit: Int,
        cursor: String?,
        order: String?,
    ): ApiEnvelope<ExpenseHistoryDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        val record = currentDormExpense(id, dorm.id) ?: return fail(3001, "账单不存在")

        val ascending = record.commits.sortedBy { it.version }
        val ordered = if (order == "asc") ascending else ascending.reversed()
        val pageSize = limit.coerceIn(1, MAX_PAGE_SIZE)
        val offset = cursor?.removePrefix(CURSOR_PREFIX)?.toIntOrNull() ?: 0
        val page = ordered.drop(offset).take(pageSize)
        val consumed = offset + page.size
        return ok(
            ExpenseHistoryDto(
                items = page.map { it.toDto(record.id) },
                nextCursor = if (consumed < ordered.size) "$CURSOR_PREFIX$consumed" else null,
            ),
        )
    }

    override suspend fun verifyExpense(id: String): ApiEnvelope<ExpenseVerifyDto> {
        delay(NETWORK_DELAY_MS / 2)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        val record = currentDormExpense(id, dorm.id) ?: return fail(3001, "账单不存在")
        val result = ExpenseChain.verify(
            expenseId = record.id,
            entries = record.commits.map { ExpenseCommitEntry(it.toPayload(record.id), it.hash) },
        )
        return ok(
            ExpenseVerifyDto(
                valid = result.valid,
                checkedVersions = result.checkedVersions,
                brokenAtVersion = result.brokenAtVersion,
            ),
        )
    }

    override suspend fun expenseSummary(
        period: String,
        tz: String,
        termId: String?,
    ): ApiEnvelope<ExpenseSummaryDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        val periodValue = SummaryPeriod.fromApiValue(period)
            ?: return fail(1001, "不支持的统计周期")
        val zone = runCatching { ZoneId.of(tz) }.getOrElse { ZoneId.systemDefault() }
        val today = LocalDate.now(zone)

        var fallback = false
        val (start, end) = when (periodValue) {
            SummaryPeriod.Day -> today to today
            SummaryPeriod.Week -> {
                val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                monday to monday.plusDays(6)
            }
            SummaryPeriod.Month -> today.withDayOfMonth(1) to today.with(TemporalAdjusters.lastDayOfMonth())
            SummaryPeriod.Year -> LocalDate.of(today.year, 1, 1) to LocalDate.of(today.year, 12, 31)
            SummaryPeriod.Term -> {
                // P10：指定 termId 就用它，不传就用「当前学期」（endDate 最晚的那份）
                val terms = dormStore.termsOf(dorm.id)
                val term = if (termId.isNullOrBlank()) {
                    dormStore.currentTerm(dorm.id)
                } else {
                    terms.firstOrNull { it.id == termId }
                        ?: return fail(1001, "学期不存在")
                }
                val termStart = term?.startDate?.let(TermValidation::parseDate)
                val termEnd = term?.endDate?.let(TermValidation::parseDate)
                if (termStart != null && termEnd != null && termStart.isBefore(termEnd)) {
                    termStart to termEnd
                } else {
                    // 没配置学期：回落「本月」并标 fallback（docs/api.md §6.7）
                    fallback = true
                    today.withDayOfMonth(1) to today.with(TemporalAdjusters.lastDayOfMonth())
                }
            }
        }

        val currencyOrder = ExpenseValidation.currencies
        val totals = expenseStore.listOf(dorm.id)
            .filter { record ->
                // 已作废的账不计入统计（记录本身保留）
                if (record.status == STATUS_REVOKED) return@filter false
                val date = localDateOf(record.occurredAt, zone) ?: return@filter false
                date in start..end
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

        return ok(
            ExpenseSummaryDto(
                period = periodValue.apiValue,
                start = start.toString(),
                end = end.toString(),
                totals = totals,
                fallback = fallback,
            ),
        )
    }

    // ------------------------------------------------------------------ 学期

    /**
     * `GET /dorms/current/term` — **旧接口（兼容）**：返回当前学期（`endDate` 最晚的那份）。
     *
     * 从未配置时返回 `code = 0` + 全空串字段（不是 `data: null`，见 `docs/api.md` §5）。
     */
    override suspend fun currentTerm(): ApiEnvelope<TermDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        val term = dormStore.termOf(dorm.id) ?: return ok(TermDto())
        return ok(term.toDto())
    }

    /**
     * `PUT /dorms/current/term` — **旧接口（兼容）**：更新当前学期，没有则新建。
     *
     * P9 的行为原样保留（只有宿舍长能写、`name` 空则回落「本学期」），
     * 内部落到新的多学期表里，因此新版页面能立刻看到这份学期。
     */
    override suspend fun updateTerm(body: UpdateTermRequest): ApiEnvelope<TermDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        val name = body.name.trim().ifBlank { "本学期" }
        if (name.length > TERM_NAME_MAX) return fail(1001, "学期名称最多 20 个字符")
        TermValidation.rangeError(body.startDate, body.endDate)?.let { return fail(1001, it) }

        val existed = dormStore.currentTerm(dorm.id) != null
        val term = dormStore.upsertCurrentTerm(
            dormId = dorm.id,
            name = name,
            startDate = body.startDate.trim(),
            endDate = body.endDate.trim(),
            updatedByEmail = user.email,
        ) ?: return fail(2003, "还没有加入宿舍")
        eventStore.append(
            dormId = dorm.id,
            dormName = dorm.name,
            type = if (existed) MockDormEventType.TERM_UPDATED else MockDormEventType.TERM_CREATED,
            actorEmail = user.email,
            targetName = term.name,
            detail = "${term.name}：${term.startDate} ~ ${term.endDate}",
        )
        return ok(term.toDto())
    }

    /** `GET /dorms/current/terms` — 学期列表（`startDate` 升序）。 */
    override suspend fun terms(): ApiEnvelope<TermListDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        return ok(TermListDto(items = dormStore.termsOf(dorm.id).map { it.toDto() }))
    }

    /** `POST /dorms/current/terms` — 新增学期（只有宿舍长可写）。 */
    override suspend fun createTerm(body: CreateTermRequest): ApiEnvelope<TermDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        if (!dorm.leaderEmail.equals(user.email, ignoreCase = true)) {
            return fail(3005, "只有宿舍长可以管理学期")
        }
        val name = body.name.trim()
        validateTerm(name, body.startDate, body.endDate)?.let { return fail(1001, it) }

        val term = dormStore.createTerm(
            dormId = dorm.id,
            name = name,
            startDate = body.startDate.trim(),
            endDate = body.endDate.trim(),
            updatedByEmail = user.email,
        ) ?: return fail(2003, "还没有加入宿舍")
        eventStore.append(
            dormId = dorm.id,
            dormName = dorm.name,
            type = MockDormEventType.TERM_CREATED,
            actorEmail = user.email,
            targetName = term.name,
            detail = "${term.name}：${term.startDate} ~ ${term.endDate}",
        )
        return ok(term.toDto())
    }

    /** `PATCH /dorms/current/terms/{id}` — 修改学期（只带要改的字段）。 */
    override suspend fun updateTermFields(
        id: String,
        body: UpdateTermFieldsRequest,
    ): ApiEnvelope<TermDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        if (!dorm.leaderEmail.equals(user.email, ignoreCase = true)) {
            return fail(3005, "只有宿舍长可以管理学期")
        }
        val existing = dormStore.termsOf(dorm.id).firstOrNull { it.id == id }
            ?: return fail(1001, "学期不存在")
        val name = (body.name ?: existing.name).trim()
        val startDate = (body.startDate ?: existing.startDate).trim()
        val endDate = (body.endDate ?: existing.endDate).trim()
        validateTerm(name, startDate, endDate)?.let { return fail(1001, it) }

        val term = dormStore.updateTermFields(
            dormId = dorm.id,
            termId = id,
            name = name,
            startDate = startDate,
            endDate = endDate,
            updatedByEmail = user.email,
        ) ?: return fail(1001, "学期不存在")
        eventStore.append(
            dormId = dorm.id,
            dormName = dorm.name,
            type = MockDormEventType.TERM_UPDATED,
            actorEmail = user.email,
            targetName = term.name,
            detail = "${term.name}：${term.startDate} ~ ${term.endDate}",
        )
        return ok(term.toDto())
    }

    /**
     * `DELETE /dorms/current/terms/{id}` — 删除学期。
     *
     * 出参给删除后的学期列表（契约未规定响应体，客户端只校验 `code == 0` 后重拉列表）。
     */
    override suspend fun deleteTerm(id: String): ApiEnvelope<JsonElement> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        if (!dorm.leaderEmail.equals(user.email, ignoreCase = true)) {
            return fail(3005, "只有宿舍长可以管理学期")
        }
        val existing = dormStore.termsOf(dorm.id).firstOrNull { it.id == id }
            ?: return fail(1001, "学期不存在")
        if (!dormStore.deleteTerm(dorm.id, id)) return fail(1001, "学期不存在")
        eventStore.append(
            dormId = dorm.id,
            dormName = dorm.name,
            type = MockDormEventType.TERM_DELETED,
            actorEmail = user.email,
            targetName = existing.name,
            detail = "删除了 ${existing.name}（${existing.startDate} ~ ${existing.endDate}）",
        )
        val items = dormStore.termsOf(dorm.id).map { it.toDto() }
        val payload = buildJsonArray { items.forEach { add(AppJson.encodeToJsonElement(TermDto.serializer(), it)) } }
        return ok(buildJsonObject { put("items", payload) })
    }

    // -------------------------------------------------------- 邀请码有效期（P10）

    /** `PATCH /dorms/current/invite` — 设置邀请码有效期（`ttlSeconds = null` = 永久）。 */
    override suspend fun updateInviteTtl(body: UpdateInviteTtlRequest): ApiEnvelope<DormDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        if (!dorm.leaderEmail.equals(user.email, ignoreCase = true)) {
            return fail(3005, "只有宿舍长可以设置邀请码有效期")
        }
        val ttl = body.ttlSeconds
        if (ttl != null && (ttl <= 0L || ttl > INVITE_TTL_MAX_SECONDS)) {
            return fail(1001, "有效期最长 10 年")
        }
        val updated = dormStore.setInviteTtl(dorm.id, ttl) ?: return fail(2003, "还没有加入宿舍")
        eventStore.append(
            dormId = updated.id,
            dormName = updated.name,
            type = MockDormEventType.DORM_INVITE_TTL_CHANGED,
            actorEmail = user.email,
            detail = "邀请码有效期改为${if (ttl == null) "永久" else " " + ttlText(ttl)}",
        )
        return ok(updated.toDto(user.email))
    }

    /** TTL 秒数 → 中文（审计日志的 `detail` 用，别让用户看到裸秒数）。 */
    private fun ttlText(ttlSeconds: Long): String = when {
        ttlSeconds % DAY_SECONDS == 0L -> "${ttlSeconds / DAY_SECONDS} 天"
        ttlSeconds % HOUR_SECONDS == 0L -> "${ttlSeconds / HOUR_SECONDS} 小时"
        ttlSeconds % MINUTE_SECONDS == 0L -> "${ttlSeconds / MINUTE_SECONDS} 分钟"
        else -> "$ttlSeconds 秒"
    }

    // ------------------------------------------------------------ 被移出（P10）

    /** `GET /me/removed` — 我最近被移出的宿舍（倒序，最多 5 条；不需要当前有宿舍）。 */
    override suspend fun removedDorms(): ApiEnvelope<RemovedDormListDto> {
        delay(NETWORK_DELAY_MS / 2)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val items = eventStore.removalsOf(user.email).map { event ->
            RemovedDormDto(
                dormId = event.dormId,
                dormName = event.dormName,
                removedAt = event.createdAt,
                removedBy = displayName(event.actorEmail),
            )
        }
        return ok(RemovedDormListDto(items = items))
    }

    // ------------------------------------------------------------ 审计日志（P10）

    /** `GET /dorms/current/audit` — 宿舍管理审计日志（只读，`createdAt` 倒序）。 */
    override suspend fun dormAudit(
        limit: Int,
        cursor: String?,
        type: String?,
    ): ApiEnvelope<DormAuditListDto> {
        delay(NETWORK_DELAY_MS / 2)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")

        val all = eventStore.listOf(dorm.id, type?.takeIf { it.isNotBlank() })
        val pageSize = limit.coerceIn(1, MAX_PAGE_SIZE)
        val offset = cursor?.removePrefix(CURSOR_PREFIX)?.toIntOrNull() ?: 0
        val page = all.drop(offset).take(pageSize)
        val consumed = offset + page.size
        return ok(
            DormAuditListDto(
                items = page.map { it.toDto() },
                nextCursor = if (consumed < all.size) "$CURSOR_PREFIX$consumed" else null,
            ),
        )
    }


    // -------------------------------------------------------------- 学校名单
    override suspend fun schoolCatalog(): ApiEnvelope<SchoolCatalogDto> {
        delay(NETWORK_DELAY_MS / 2)
        val middle = schoolSource.read(SchoolType.Middle).getOrElse {
            return fail(5000, "名单读取失败")
        }
        val university = schoolSource.read(SchoolType.University).getOrElse {
            return fail(5000, "名单读取失败")
        }
        return ok(
            SchoolCatalogDto(
                version = MOCK_CATALOG_VERSION,
                middleCount = middle.size,
                universityCount = university.size,
                updatedAt = null,
            ),
        )
    }

    override suspend fun middleSchools(): ApiEnvelope<List<School>> {
        delay(NETWORK_DELAY_MS)
        val list = schoolSource.read(SchoolType.Middle).getOrElse {
            return fail(5000, "名单读取失败")
        }
        return ok(list)
    }

    override suspend fun universitySchools(): ApiEnvelope<List<School>> {
        delay(NETWORK_DELAY_MS)
        val list = schoolSource.read(SchoolType.University).getOrElse {
            return fail(5000, "名单读取失败")
        }
        return ok(list)
    }

    // ------------------------------------------------------------------ 内部实现

    /** 从令牌还原当前用户；令牌过期/缺失返回 null。 */
    private fun currentUserOrNull(): MeDto? = tokenProvider()?.let(::decodeUser)

    /** 供 Mock 实时通道判断「当前登录的是谁」。 */
    fun currentEmail(): String? = currentUserOrNull()?.email

    /**
     * 邮箱 → 用户 id（单一映射，见 [MockUserIds]）。
     *
     * 登录态（会话）、成员列表、账单付款人/作者三处必须一致，
     * 否则「付款人不是本宿舍成员（3004）」会误伤自己，版本链里的 authorId 也会对不上。
     */
    private fun userIdOf(email: String): String = MockUserIds.of(email)

    /** 当前宿舍里的账单；id 属于别的宿舍或不存在都算「账单不存在（3001）」。 */
    private fun currentDormExpense(id: String, dormId: String): MockExpenseRecord? =
        expenseStore.findById(id)?.takeIf { it.dormId == dormId }

    /**
     * 成员 id 列表 → 成员邮箱列表；有任何一个不属于本宿舍就返回 `null`（调用方翻译成 3004）。
     *
     * 空列表是合法的（= 不分摊），所以这里不能用「空 = 失败」的约定。
     */
    private fun resolveSplitMembers(dorm: MockDormRecord, memberIds: List<String>): List<String>? {
        if (memberIds.isEmpty()) return emptyList()
        return memberIds.distinct().map { memberId ->
            dorm.memberEmails.firstOrNull { userIdOf(it) == memberId } ?: return null
        }
    }

    /** ISO-8601 → 指定时区的本地日历日（统计按 `tz` 切日）。 */
    private fun localDateOf(iso: String, zone: ZoneId): LocalDate? = runCatching {
        OffsetDateTime.parse(iso).atZoneSameInstant(zone).toLocalDate()
    }.getOrNull()

    private fun MockDormRecord.toDto(viewerEmail: String): DormDto {
        val leader = leaderEmail.takeIf { it.isNotBlank() } ?: memberEmails.firstOrNull().orEmpty()
        return DormDto(
            id = id,
            name = name,
            inviteCode = inviteCode,
            memberCount = memberEmails.size,
            createdAt = createdAt,
            role = if (leader.equals(viewerEmail, ignoreCase = true)) {
                DormDto.ROLE_LEADER
            } else {
                DormDto.ROLE_MEMBER
            },
            leaderId = leader.takeIf { it.isNotBlank() }?.let(::userIdOf).orEmpty(),
            leaderName = leader.takeIf { it.isNotBlank() }?.let(::displayName).orEmpty(),
            inviteCodeIssuedAt = inviteCodeIssuedAt,
            inviteCodeTtlSeconds = inviteCodeTtlSeconds,
            inviteCodeExpiresAt = inviteCodeExpiresAt,
        )
    }

    private fun MockTermRecord.toDto(): TermDto = TermDto(
        id = id,
        name = name,
        startDate = startDate,
        endDate = endDate,
        updatedAt = updatedAt,
        updatedBy = updatedByEmail?.let(::userIdOf),
    )

    /** Mock 审计事件 → 出参（`docs/api.md` §9）。 */
    private fun MockDormEventRecord.toDto(): DormAuditEventDto {
        val targetIsPerson = targetEmail.isNotBlank()
        return DormAuditEventDto(
            id = id,
            type = type,
            actorId = userIdOf(actorEmail),
            actorName = displayName(actorEmail),
            targetId = if (targetIsPerson) userIdOf(targetEmail) else dormId,
            targetName = if (targetIsPerson) {
                displayName(targetEmail)
            } else {
                targetName.ifBlank { dormName }
            },
            detail = detail,
            createdAt = createdAt,
        )
    }

    /** 邮箱 → 昵称（Mock 里没有资料时的兜底是邮箱前缀）。 */
    private fun displayName(email: String): String =
        profileStore.get(email)?.nickname ?: email.substringBefore('@')

    /** Mock 阶段给没有头像的账号补一张稳定生成的网络头像（仅用于验证 Coil 渲染链路）。 */
    private fun withMockAvatar(user: MeDto): MeDto =
        if (!user.avatarUrl.isNullOrBlank()) user else user.copy(avatarUrl = MockAvatarSource.urlFor(user.email))

    /** 学期写入的共用校验：`name` 1–20 字 + 区间合法（与 `TermValidation` 同一套规则）。 */
    private fun validateTerm(name: String, startDate: String, endDate: String): String? = when {
        name.isEmpty() -> "请输入学期名称"
        name.length > TERM_NAME_MAX -> "学期名称最多 20 个字符"
        else -> TermValidation.rangeError(startDate, endDate)
    }

    private fun MockExpenseRecord.toDto(historyCount: Int = 0): ExpenseDto = ExpenseDto(
        id = id,
        amountMinor = amountMinor,
        currency = currency,
        note = note,
        payerId = userIdOf(payerEmail),
        payerName = profileStore.get(payerEmail)?.nickname ?: payerEmail.substringBefore('@'),
        occurredAt = occurredAt,
        createdAt = createdAt,
        updatedAt = updatedAt,
        version = version,
        headHash = headHash,
        historyCount = historyCount,
        status = status,
        lastOp = lastOp,
        category = category,
        splits = splitDtos(),
    )

    /** 分摊出参：按 `splitEmails` 的顺序均分，余数从前往后各 +1 分（与 [ExpenseValidation.splitShares] 一致）。 */
    private fun MockExpenseRecord.splitDtos(): List<ExpenseSplitDto> {
        if (splitEmails.isEmpty()) return emptyList()
        val shares = ExpenseValidation.splitShares(amountMinor, splitEmails.size)
        return splitEmails.mapIndexed { index, email ->
            ExpenseSplitDto(
                memberId = userIdOf(email),
                memberName = profileStore.get(email)?.nickname ?: email.substringBefore('@'),
                amountMinor = shares.getOrElse(index) { 0L },
            )
        }
    }

    /** Mock 里的一版 → 规范化载荷（校验/算 hash 用）。 */
    private fun MockCommitRecord.toPayload(expenseId: String): ExpenseCommitPayload = ExpenseCommitPayload(
        expenseId = expenseId,
        version = version,
        authorId = userIdOf(authorEmail),
        createdAt = createdAt,
        op = op,
        fields = fields,
        prevHash = prevHash,
        amountMinor = amountMinor,
        currency = currency,
        note = note,
        occurredAt = occurredAt,
        payerId = payerId,
    )

    /** Mock 里的一版 → 历史接口出参。 */
    private fun MockCommitRecord.toDto(expenseId: String): ExpenseCommitDto = ExpenseCommitDto(
        version = version,
        hash = hash,
        prevHash = prevHash,
        authorId = userIdOf(authorEmail),
        authorName = profileStore.get(authorEmail)?.nickname ?: authorEmail.substringBefore('@'),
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

    private fun issueSession(email: String, nickname: String): AuthSessionDto {
        val user = MeDto(
            id = userIdOf(email),
            email = email,
            nickname = nickname,
            avatarUrl = null,
        )
        val encoded = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(AppJson.encodeToString(user).toByteArray(Charsets.UTF_8))
        val expiresAt = System.currentTimeMillis() + TOKEN_TTL_MS
        return AuthSessionDto(
            accessToken = "$TOKEN_PREFIX.$encoded.$expiresAt",
            refreshToken = "$TOKEN_PREFIX.$encoded.$expiresAt",
            expiresIn = TOKEN_TTL_MS / 1000,
            user = user,
        )
    }

    private fun decodeUser(token: String): MeDto? {
        val parts = token.split('.')
        if (parts.size != 3 || parts[0] != TOKEN_PREFIX) return null
        val expiresAt = parts[2].toLongOrNull() ?: return null
        if (expiresAt < System.currentTimeMillis()) return null
        return runCatching {
            val json = String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
            AppJson.decodeFromString(MeDto.serializer(), json)
        }.getOrNull()
    }

    private fun <T> ok(data: T): ApiEnvelope<T> =
        ApiEnvelope(code = 0, message = "ok", data = data, requestId = nextRequestId())

    private fun <T> fail(code: Int, message: String): ApiEnvelope<T> =
        ApiEnvelope(code = code, message = message, data = null, requestId = nextRequestId())

    private fun nextRequestId(): String = "mock-${System.nanoTime()}"

    private companion object {
        const val NETWORK_DELAY_MS = 350L
        const val TOKEN_TTL_MS = 60L * 60L * 1000L
        const val TOKEN_PREFIX = "mock"
        const val ERROR_EMAIL = "error@conest.local"
        const val NICKNAME_MAX = 20
        const val AVATAR_MAX_BYTES = 5L * 1024L * 1024L
        const val DORM_NAME_MAX = 20
        const val INVITE_LENGTH = 6
        const val MAX_PAGE_SIZE = 100
        const val TERM_NAME_MAX = 20

        /** 邀请码有效期上限：10 年（`docs/api.md` §4）。 */
        const val INVITE_TTL_MAX_SECONDS = 315_360_000L

        /** TTL 的中文展示用单位（与 [com.kernixdev.conest.core.validation.InviteTtl] 一致）。 */
        const val MINUTE_SECONDS = 60L
        const val HOUR_SECONDS = 3_600L
        const val DAY_SECONDS = 86_400L

        /** 账单分页游标前缀：Mock 用 `idx:<offset>`，真实后端是不透明串。 */
        const val CURSOR_PREFIX = "idx:"

        /** 账单已作废的状态值（`docs/api.md` §6.1）。 */
        const val STATUS_REVOKED = "revoked"

        /** 账单正常状态（撤销作废后回到这里）。 */
        const val STATUS_ACTIVE = "active"

        /** Mock 的服务端名单版本：比内置（1）新，用来验证「下载 → 落盘 → 读缓存」整条链路。 */
        const val MOCK_CATALOG_VERSION = 2
    }
}
