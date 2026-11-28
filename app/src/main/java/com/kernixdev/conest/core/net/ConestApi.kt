package com.kernixdev.conest.core.net

import com.kernixdev.conest.core.net.dto.AvatarPresetsDto
import com.kernixdev.conest.core.net.dto.CreateDormRequest
import com.kernixdev.conest.core.net.dto.CreateExpenseRequest
import com.kernixdev.conest.core.net.dto.DormDto
import com.kernixdev.conest.core.net.dto.ExpenseDto
import com.kernixdev.conest.core.net.dto.ExpenseHistoryDto
import com.kernixdev.conest.core.net.dto.ExpenseListDto
import com.kernixdev.conest.core.net.dto.ExpenseSummaryDto
import com.kernixdev.conest.core.net.dto.ExpenseVerifyDto
import com.kernixdev.conest.core.net.dto.JoinDormRequest
import com.kernixdev.conest.core.net.dto.MeDto
import com.kernixdev.conest.core.net.dto.MemberListDto
import com.kernixdev.conest.core.net.dto.RestoreExpenseRequest
import com.kernixdev.conest.core.net.dto.RevokeExpenseRequest
import com.kernixdev.conest.core.net.dto.SchoolCatalogDto
import com.kernixdev.conest.core.net.dto.TermDto
import com.kernixdev.conest.core.net.dto.TransferLeaderRequest
import com.kernixdev.conest.core.net.dto.UpdateDormRequest
import com.kernixdev.conest.core.net.dto.UpdateExpenseRequest
import com.kernixdev.conest.core.net.dto.UpdateMeRequest
import com.kernixdev.conest.core.net.dto.UpdateTermRequest
import com.kernixdev.conest.core.net.dto.UploadTicketDto
import com.kernixdev.conest.core.net.dto.UploadTicketRequest
import com.kernixdev.conest.data.model.School
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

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

    /**
     * `POST /dorms/current/leader` — 转让宿舍长（只有现任宿舍长可调用）。
     *
     * 创建宿舍的人默认是宿舍长；账单的修改与作废只允许宿舍长。
     */
    @POST("dorms/current/leader")
    suspend fun transferLeader(@Body body: TransferLeaderRequest): ApiEnvelope<DormDto>

    /** `PATCH /dorms/current` — 改宿舍名（只有宿舍长可改；1–20 字）。 */
    @PATCH("dorms/current")
    suspend fun renameDorm(@Body body: UpdateDormRequest): ApiEnvelope<DormDto>

    /**
     * `DELETE /dorms/current/members/{memberId}` — 移除成员（只有宿舍长可调）。
     *
     * 不能移除自己（宿舍长要先转让）；被移除者的历史账单与 commit 保留。
     */
    @DELETE("dorms/current/members/{memberId}")
    suspend fun removeMember(@Path("memberId") memberId: String): ApiEnvelope<DormDto>

    /** `GET /dorms/current/term` — 当前学期区间；未配置时字段为空串。 */
    @GET("dorms/current/term")
    suspend fun currentTerm(): ApiEnvelope<TermDto>

    /** `PUT /dorms/current/term` — 保存学期区间（`startDate < endDate`，跨度 ≤ 400 天）。 */
    @PUT("dorms/current/term")
    suspend fun updateTerm(@Body body: UpdateTermRequest): ApiEnvelope<TermDto>

    /**
     * `GET /expenses` — 账单列表，固定按 `occurredAt` 倒序。
     *
     * `tz` 用于服务端按该时区切分日期（默认设备时区）；`cursor` 为不透明串，首页传 `null`。
     */
    @GET("expenses")
    suspend fun expenses(
        @Query("limit") limit: Int,
        @Query("cursor") cursor: String?,
        @Query("tz") tz: String,
    ): ApiEnvelope<ExpenseListDto>

    /**
     * `POST /expenses` — 新增账单。
     *
     * `Idempotency-Key` 由客户端生成，同一 key 24h 内重复提交返回首次结果（Mock 只在内存里去重）。
     */
    @POST("expenses")
    suspend fun createExpense(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: CreateExpenseRequest,
    ): ApiEnvelope<ExpenseDto>

    /** `GET /expenses/{id}` — 账单详情（列表单项 + `historyCount`）。 */
    @GET("expenses/{id}")
    suspend fun expenseDetail(@Path("id") id: String): ApiEnvelope<ExpenseDto>

    /**
     * `PATCH /expenses/{id}` — 编辑账单，每次编辑生成一个 commit。
     *
     * 只带要改的字段 + `expectedVersion`；版本不匹配返回 `3002`（客户端应刷新后重试）。
     */
    @PATCH("expenses/{id}")
    suspend fun updateExpense(
        @Path("id") id: String,
        @Body body: UpdateExpenseRequest,
    ): ApiEnvelope<ExpenseDto>

    /**
     * `POST /expenses/{id}/revoke` — 作废账单（不删除：写一版 `op = revoke` 的 commit）。
     *
     * 只有宿舍长可作废；已作废返回 `3006`，版本不符返回 `3002`。
     */
    @POST("expenses/{id}/revoke")
    suspend fun revokeExpense(
        @Path("id") id: String,
        @Body body: RevokeExpenseRequest,
    ): ApiEnvelope<ExpenseDto>

    /**
     * `POST /expenses/{id}/restore` — 撤销作废（不删历史：写一版 `op = restore` 的 commit）。
     *
     * 只有宿舍长可调；当前不是作废状态返回 `1001`。
     */
    @POST("expenses/{id}/restore")
    suspend fun restoreExpense(
        @Path("id") id: String,
        @Body body: RestoreExpenseRequest,
    ): ApiEnvelope<ExpenseDto>

    /** `GET /expenses/{id}/history` — 只读版本历史（默认 version 倒序，`order=asc` 升序）。 */
    @GET("expenses/{id}/history")
    suspend fun expenseHistory(
        @Path("id") id: String,
        @Query("limit") limit: Int,
        @Query("cursor") cursor: String?,
        @Query("order") order: String?,
    ): ApiEnvelope<ExpenseHistoryDto>

    /** `GET /expenses/{id}/verify` — 服务端按规范重算整条链。 */
    @GET("expenses/{id}/verify")
    suspend fun verifyExpense(@Path("id") id: String): ApiEnvelope<ExpenseVerifyDto>

    /** `GET /expenses/summary` — 按币种统计（不做汇率换算）。 */
    @GET("expenses/summary")
    suspend fun expenseSummary(
        @Query("period") period: String,
        @Query("tz") tz: String,
    ): ApiEnvelope<ExpenseSummaryDto>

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
