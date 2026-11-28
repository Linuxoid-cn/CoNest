package com.kernixdev.conest.data.mock

import com.kernixdev.conest.core.config.AppConfig
import com.kernixdev.conest.core.net.ApiEnvelope
import com.kernixdev.conest.core.net.AppJson
import com.kernixdev.conest.core.net.AuthApi
import com.kernixdev.conest.core.net.ConestApi
import com.kernixdev.conest.core.net.dto.AuthSessionDto
import com.kernixdev.conest.core.net.dto.AvatarPresetDto
import com.kernixdev.conest.core.net.dto.AvatarPresetsDto
import com.kernixdev.conest.core.net.dto.CreateDormRequest
import com.kernixdev.conest.core.net.dto.DormDto
import com.kernixdev.conest.core.net.dto.DormMemberDto
import com.kernixdev.conest.core.net.dto.EmailCodeDto
import com.kernixdev.conest.core.net.dto.EmailCodeRequest
import com.kernixdev.conest.core.net.dto.JoinDormRequest
import com.kernixdev.conest.core.net.dto.LoginRequest
import com.kernixdev.conest.core.net.dto.MeDto
import com.kernixdev.conest.core.net.dto.MemberListDto
import com.kernixdev.conest.core.net.dto.RefreshRequest
import com.kernixdev.conest.core.net.dto.RegisterRequest
import com.kernixdev.conest.core.net.dto.SchoolCatalogDto
import com.kernixdev.conest.core.net.dto.UpdateMeRequest
import com.kernixdev.conest.core.net.dto.UploadTicketDto
import com.kernixdev.conest.core.net.dto.UploadTicketRequest
import com.kernixdev.conest.core.validation.AuthValidation
import com.kernixdev.conest.data.local.SchoolAssetSource
import com.kernixdev.conest.data.model.School
import com.kernixdev.conest.data.model.SchoolType
import kotlinx.coroutines.delay
import kotlinx.serialization.encodeToString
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
    private val schoolSource: SchoolAssetSource,
    private val tokenProvider: () -> String? = { null },
) : ConestApi, AuthApi {

    /** email → 昵称/密码（内存态，杀进程即清空）。 */
    private val nicknames = mutableMapOf<String, String>()
    private val passwords = mutableMapOf<String, String>()

    // ---------------------------------------------------------------- ConestApi

    override suspend fun getMe(): ApiEnvelope<MeDto> {
        delay(NETWORK_DELAY_MS)
        val tokenUser = tokenProvider()?.let(::decodeUser)
            ?: return fail(1005, "登录状态已失效，请重新登录")
        // 改过昵称/头像的用户以「服务端表」为准
        return ok(profileStore.get(tokenUser.email) ?: tokenUser)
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

    override suspend fun requestUploadTicket(body: UploadTicketRequest): ApiEnvelope<UploadTicketDto> {
        delay(NETWORK_DELAY_MS)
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
        return ok(dorm.toDto())
    }

    override suspend fun joinDorm(body: JoinDormRequest): ApiEnvelope<DormDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val code = body.inviteCode.trim().uppercase()
        if (code.length != INVITE_LENGTH) return fail(1001, "邀请码为 6 位大写字母或数字")
        if (dormStore.isInDorm(user.email)) return fail(2001, "你已经在宿舍里了")

        val dorm = dormStore.findByCode(code) ?: return fail(2002, "邀请码无效")
        val joined = dormStore.join(user.email, dorm.id) ?: return fail(2002, "邀请码无效")
        return ok(joined.toDto())
    }

    override suspend fun currentDorm(): ApiEnvelope<DormDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")
        return ok(dorm.toDto())
    }

    override suspend fun dormMembers(): ApiEnvelope<MemberListDto> {
        delay(NETWORK_DELAY_MS)
        val user = currentUserOrNull() ?: return fail(1005, "登录状态已失效，请重新登录")
        val dorm = dormStore.currentDormOf(user.email) ?: return fail(2003, "还没有加入宿舍")

        val items = dorm.memberEmails.map { email ->
            val profile = profileStore.get(email)
            DormMemberDto(
                id = "u_mock_${email.hashCode().toUInt().toString(16)}",
                nickname = profile?.nickname ?: email.substringBefore('@'),
                avatarUrl = profile?.avatarUrl,
                joinedAt = dorm.joinedAt[email] ?: dorm.createdAt,
            )
        }.sortedWith(compareBy({ it.joinedAt }, { it.id }))

        return ok(MemberListDto(items = items))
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

    private fun MockDormRecord.toDto(): DormDto = DormDto(
        id = id,
        name = name,
        inviteCode = inviteCode,
        memberCount = memberEmails.size,
        createdAt = createdAt,
        role = null,
    )

    private fun issueSession(email: String, nickname: String): AuthSessionDto {
        val user = MeDto(
            id = "u_mock_${email.hashCode().toUInt().toString(16)}",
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

        /** Mock 的服务端名单版本：比内置（1）新，用来验证「下载 → 落盘 → 读缓存」整条链路。 */
        const val MOCK_CATALOG_VERSION = 2
    }
}
