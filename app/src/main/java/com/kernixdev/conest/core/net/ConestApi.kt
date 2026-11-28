package com.kernixdev.conest.core.net

import com.kernixdev.conest.core.net.dto.AvatarPresetsDto
import com.kernixdev.conest.core.net.dto.CreateDormRequest
import com.kernixdev.conest.core.net.dto.DormDto
import com.kernixdev.conest.core.net.dto.JoinDormRequest
import com.kernixdev.conest.core.net.dto.MeDto
import com.kernixdev.conest.core.net.dto.MemberListDto
import com.kernixdev.conest.core.net.dto.SchoolCatalogDto
import com.kernixdev.conest.core.net.dto.UpdateMeRequest
import com.kernixdev.conest.core.net.dto.UploadTicketDto
import com.kernixdev.conest.core.net.dto.UploadTicketRequest
import com.kernixdev.conest.data.model.School
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST

/**
 * CoNest 业务接口（Retrofit 声明式定义），需要 `Authorization: Bearer`。
 *
 * 契约见 `docs/api.md`。按分期往里加，每次加接口都在该文档同步登记。
 *
 * 注意：Mock 数据源实现同一个接口（`data/mock/MockConestApi`），
 * 所以 UI/Repository 完全不知道当前走的是 Mock 还是真实后端。
 */
interface ConestApi {

    /** `GET /me` — 当前登录用户资料。 */
    @GET("me")
    suspend fun getMe(): ApiEnvelope<MeDto>

    /** `PATCH /me` — 修改昵称 / 头像 / 学校，返回更新后的完整资料。 */
    @PATCH("me")
    suspend fun updateMe(@Body body: UpdateMeRequest): ApiEnvelope<MeDto>

    /** `GET /avatars/presets` — 后端内置头像列表（预留，P2 只打通接口）。 */
    @GET("avatars/presets")
    suspend fun avatarPresets(): ApiEnvelope<AvatarPresetsDto>

    /** `POST /files/upload-ticket` — 申请 OpenList 直传票据。 */
    @POST("files/upload-ticket")
    suspend fun requestUploadTicket(@Body body: UploadTicketRequest): ApiEnvelope<UploadTicketDto>

    /** `POST /dorms` — 创建宿舍，返回 6 位邀请码。 */
    @POST("dorms")
    suspend fun createDorm(@Body body: CreateDormRequest): ApiEnvelope<DormDto>

    /** `POST /dorms/join` — 用邀请码加入宿舍。 */
    @POST("dorms/join")
    suspend fun joinDorm(@Body body: JoinDormRequest): ApiEnvelope<DormDto>

    /** `GET /dorms/current` — 当前宿舍；未加入时返回业务码 2003。 */
    @GET("dorms/current")
    suspend fun currentDorm(): ApiEnvelope<DormDto>

    /** `GET /dorms/current/members` — 成员列表（`joinedAt` 升序）。 */
    @GET("dorms/current/members")
    suspend fun dormMembers(): ApiEnvelope<MemberListDto>

    /** `GET /schools/catalog` — 学校名单版本信息（客户端据此决定是否下载新名单）。 */
    @GET("schools/catalog")
    suspend fun schoolCatalog(): ApiEnvelope<SchoolCatalogDto>

    /** `GET /schools/middle` — 全量中学名单（结构同 assets/schools_middle.json）。 */
    @GET("schools/middle")
    suspend fun middleSchools(): ApiEnvelope<List<School>>

    /** `GET /schools/university` — 全量高校名单（结构同 assets/universities.json）。 */
    @GET("schools/university")
    suspend fun universitySchools(): ApiEnvelope<List<School>>
}
