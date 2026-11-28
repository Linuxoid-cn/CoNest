# ARCHITECTURE — 架构与实现要点

> 层级：实现 · 更新：2026-11-28 · 何时改：分层、数据流、关键实现（接口/令牌/实时/名单）变化时

> 只写「改代码前必须知道的结构」。文件位置见 [STRUCTURE.md](STRUCTURE.md)，决策理由见 [DECISIONS.md](DECISIONS.md)。

## 1. 分层

```
ui/         Compose 页面 + ViewModel（只读 StateFlow，不碰网络）
  ↓
data/       Repository（业务聚合）+ Mock 实现 + 实时通道 + 本地存储
  ↓
core/net/   接口层（Retrofit 声明、统一响应、错误收敛、token）
core/       AppGraph（手工装配）、AppConfig（BuildConfig 注入）
```

规则：

- `ui` 只依赖 ViewModel；ViewModel 依赖 Repository；Repository 依赖 `ConestApi` / `AuthApi` 接口。
- Mock 与真实后端**实现同一接口**，UI/Repository 不知道当前是哪种。
- 不引入 Hilt：依赖集中在 `core/AppGraph.kt`（`by lazy`，需在 `CoNestApp.onCreate` 调 `AppGraph.init(context)`）。

## 2. 接口层

| 组件 | 职责 |
| --- | --- |
| `ApiEnvelope<T>` | `{ code, message, data, requestId }`，`code == 0` 成功 |
| `ApiResult<T>` | `Success` / `Failure`；`ApiError` 分 `Business / Http / Network / Unexpected`，都带中文文案 |
| `apiCall {}` / `apiCallUnit {}` | 把 HTTP 异常、业务码、断网、解析失败收敛成 `ApiResult`，UI 不写 try-catch |
| `JsonConverterFactory` | 自定义 kotlinx.serialization 转换器（支持 `ApiEnvelope<DTO>` 泛型） |
| `NetworkModule` | 两套 OkHttp/Retrofit：`authClient`（无令牌）+ `apiClient`（带 `AuthInterceptor` + `TokenAuthenticator`） |
| `ConestApi` / `AuthApi` | 业务接口 / 认证接口，路径全部相对 `/api/v1/` |

错误码表、分页、幂等约定见 [docs/api.md](docs/api.md) §1。

## 3. 认证与令牌

```
AuthRepository.session (StateFlow)   ← 全局唯一登录态
   Loading → LoggedOut / LoggedIn(MeDto)
```

- `TokenStore`：DataStore 只存 `accessToken/refreshToken/expiresAt`，另存内存 `StateFlow` 给拦截器同步读。
- `AuthInterceptor` 附 `Bearer`；`TokenAuthenticator` 收 401 → 用 refreshToken 换新会话 → 重放原请求（**只重试一次**），失败清令牌。
- `AuthRepository` 订阅 `tokenStore.tokens`：令牌被清空即切 `LoggedOut`（自动回登录页）。
- `bootstrap()` 启动一次（幂等）：读令牌 → `GET /me` → 决定进主界面还是登录页。
- 资料类改动（昵称/头像/学校）成功后调 `AuthRepository.updateUser()` 同步会话，界面立即生效。

## 4. 学校名单（三级读取 + 在线更新）

```
内存缓存 → filesDir/schools/*.json（下发过）→ assets/（内置兜底）
```

- 内置：`assets/schools_middle.json`（25 862 条）、`assets/universities.json`（3 308 条），字段 `name/province/city/initial`。
- 更新：进名单页调 `SchoolRepository.syncIfNeeded()` → `GET /schools/catalog` 比版本 → 变了就下载两份全量 → 落盘 + `meta.json`（版本）→ 清内存缓存。
- 失败/离线：静默回退内置名单，不阻塞选校。
- 生成内置数据：`tools/build_school_data.py`（含清洗/去重/拼音首字母规则）。

## 5. 实时通道

```
RealtimeClient (interface)
├── MockRealtimeClient     定时器每 15s 真的给宿舍加 roommateN（上限 4），发 member.joined
└── OkHttpRealtimeClient   wss + Bearer 握手 + pingInterval 30s + 退避重连 + ?since=<lastSeq>
```

- 连接生命周期挂在 UI：`MainScreen` 的 `DisposableEffect(user.id)`，进主界面 connect、离开 disconnect。
- 收到事件的动作：`member.joined` → 刷宿舍（成员数）+ 成员列表；`member.updated` → 只刷成员列表；`dorm.updated` → 刷宿舍。
- 帧格式与事件表见 [docs/api.md](docs/api.md) §7。

## 6. UI 与导航

- 单 Activity（`MainActivity` → `AppRoot`）：`AppRoot` 只做「会话 → 页面」路由（Splash / 认证 / 主界面）。
- 主界面 `MainScreen`：内容区 + 液态玻璃胶囊导航（主页 / 账单 / 我的）＋ **页内页面栈**
  `MainPage = Tabs | DormSetup | DormDetail | SchoolType | SchoolList`，`BackHandler` 逐级退回。
- 玻璃着色器可用性由 `ui/theme/GlassSupport` 运行时探测，不可用则降级纯色（**不要删**）。
- 共用组件：`ui/common/AvatarBadge`（本地图 / 昵称首字母）、`ui/common/AlphabetIndexBar`（按下即跳转的字母索引）。

## 7. Mock 与真实后端切换

```properties
# gradle.properties
conest.mockApi=true                                  # true = Mock（离线可跑）
conest.apiBaseUrl=https://api.example.com/api/v1/    # 必须 / 结尾
```

- 注入到 `BuildConfig.MOCK_API` / `API_BASE_URL`，`AppGraph` 据此选择 `MockConestApi` 或 `NetworkModule`。
- Mock 数据落在 `filesDir`：`mock_profiles.json`（用户表）、`mock_dorms.json`（宿舍表 + 加入时间）、`schools/`（名单缓存）、`avatars/`（头像）。**重启后仍在**。
- Mock 约定：验证码固定 `123456`；`error@conest.local` 复现「邮箱或密码错误」；令牌为 `mock.<base64(用户 JSON)>.<过期戳>`。

## 8. 构建环境与已知陷阱

- JDK 用 Android Studio 自带 JBR；SDK 路径在 `local.properties`（不入库）；Gradle 走腾讯云镜像、Maven 走阿里云镜像。
- **Miuix 玻璃着色器**：`const float2 kVogel[25]` 写法在部分驱动（含 Pixel 10 Pro AVD）SkSL 编译失败会崩进程 → `GlassSupport` 运行时探测 + 降级。
- **`libs.versions.toml` 不能有 BOM**（PowerShell `Set-Content -Encoding utf8` 会写 BOM，Gradle 报 `Unexpected '\ufeff'`）。
- **Kotlin 块注释会嵌套**：KDoc 里写 `filesDir/schools/*.json` 会让 `/*` 开新注释，报 "Unclosed comment"。
- Miuix `TextField` 目前只有旧重载支持 `VisualTransformation`（密码遮罩），相关文件已 `@Suppress("DEPRECATION")` 并注明等库升级。
- `miuix-blur` 声明 minSdk 33，清单里保留 `tools:overrideLibrary`，API 33 以下自动退化为不透明表面。
