package com.kernixdev.conest.core

import android.content.Context
import com.kernixdev.conest.core.config.AppConfig
import com.kernixdev.conest.core.net.AuthApi
import com.kernixdev.conest.core.net.ConestApi
import com.kernixdev.conest.core.net.NetworkModule
import com.kernixdev.conest.core.net.TokenStore
import com.kernixdev.conest.data.local.AvatarStore
import com.kernixdev.conest.data.local.OfflineCache
import com.kernixdev.conest.data.local.SchoolAssetSource
import com.kernixdev.conest.data.mock.MockConestApi
import com.kernixdev.conest.data.mock.MockDormEventStore
import com.kernixdev.conest.data.mock.MockDormStore
import com.kernixdev.conest.data.mock.MockExpenseStore
import com.kernixdev.conest.data.mock.MockProfileStore
import com.kernixdev.conest.data.realtime.MockRealtimeClient
import com.kernixdev.conest.data.realtime.OkHttpRealtimeClient
import com.kernixdev.conest.data.realtime.RealtimeClient
import com.kernixdev.conest.data.repository.AppUpdateRepository
import com.kernixdev.conest.data.repository.AuthRepository
import com.kernixdev.conest.data.repository.DormRepository
import com.kernixdev.conest.data.repository.ExpenseRepository
import com.kernixdev.conest.data.repository.FileRepository
import com.kernixdev.conest.data.repository.MeRepository
import com.kernixdev.conest.data.repository.SchoolRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 手工依赖装配（P1 仍不引入 Hilt，符合「不提前上过度设计」的约束）。
 *
 * 唯一的开关：[AppConfig.useMockApi]。
 * - true  → 同一个 [MockConestApi] 实例同时充当 [ConestApi] 与 [AuthApi]（共享内存用户表）
 * - false → Retrofit + OkHttp 打真实后端（[AppConfig.apiBaseUrl]）
 *
 * 必须在 [com.kernixdev.conest.CoNestApp.onCreate] 里先调用 [init]。
 */
object AppGraph {

    /** 应用级 Context（P18：设置页 / 更新检查要读偏好，需要在 ViewModel 里拿到它）。 */
    lateinit var appContext: Context
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    val tokenStore: TokenStore by lazy { TokenStore(appContext) }

    val avatarStore: AvatarStore by lazy { AvatarStore(appContext) }

    private val mockProfileStore: MockProfileStore by lazy { MockProfileStore(appContext) }

    private val mockDormStore: MockDormStore by lazy { MockDormStore(appContext) }

    private val mockExpenseStore: MockExpenseStore by lazy { MockExpenseStore(appContext) }

    /** Mock 的宿舍审计事件表（P10）：`GET /dorms/current/audit` 与 `GET /me/removed` 共用。 */
    private val mockDormEventStore: MockDormEventStore by lazy { MockDormEventStore(appContext) }

    private val schoolAssetSource: SchoolAssetSource by lazy { SchoolAssetSource(appContext) }

    private val mockApi: MockConestApi by lazy {
        MockConestApi(
            profileStore = mockProfileStore,
            dormStore = mockDormStore,
            expenseStore = mockExpenseStore,
            schoolSource = schoolAssetSource,
            eventStore = mockDormEventStore,
            tokenProvider = { tokenStore.current?.accessToken },
        )
    }

    val authApi: AuthApi by lazy {
        if (AppConfig.useMockApi) mockApi else NetworkModule.createAuthApi()
    }

    val conestApi: ConestApi by lazy {
        if (AppConfig.useMockApi) mockApi else NetworkModule.createApi(tokenStore, authApi)
    }

    val authRepository: AuthRepository by lazy {
        AuthRepository(authApi = authApi, conestApi = conestApi, tokenStore = tokenStore)
    }

    val meRepository: MeRepository by lazy { MeRepository(conestApi) }

    val dormRepository: DormRepository by lazy { DormRepository(conestApi) }

    val expenseRepository: ExpenseRepository by lazy { ExpenseRepository(conestApi) }

    /** P16：离线缓存 + 待发队列（断网也能看账单、记账排队重放）。 */
    val offlineCache: OfflineCache by lazy { OfflineCache(appContext) }

    /** P15：文件直传（头像 / 收款码 / 账单凭据，单文件 ≤5 MB）。 */
    val fileRepository: FileRepository by lazy { FileRepository(conestApi) }

    /** P18：客户端更新检查（`GET /app/update`，公开接口）。 */
    val appUpdateRepository: AppUpdateRepository by lazy { AppUpdateRepository(conestApi) }

    /** 离线学校名单（assets）+ 服务端下发缓存，进程内缓存。 */
    val schoolRepository: SchoolRepository by lazy { SchoolRepository(appContext, conestApi) }

    private val realtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * 实时通道：Mock 用定时器模拟推送，真实后端走 WebSocket。
     * 连接由界面生命周期控制（`MainScreen` 的 `DisposableEffect`），登出即断开。
     */
    val realtime: RealtimeClient by lazy {
        if (AppConfig.useMockApi) {
            MockRealtimeClient(
                dormStore = mockDormStore,
                expenseStore = mockExpenseStore,
                emailProvider = { mockApi.currentEmail() },
                displayNameOf = { email ->
                    mockProfileStore.get(email)?.nickname ?: email.substringBefore('@')
                },
                scope = realtimeScope,
            )
        } else {
            OkHttpRealtimeClient(
                tokenStore = tokenStore,
                baseUrl = AppConfig.apiBaseUrl,
                scope = realtimeScope,
            )
        }
    }
}
