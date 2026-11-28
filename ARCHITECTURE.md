# ARCHITECTURE — 架构与实现要点

> 层级：实现 · 更新：2026-11-28 · 何时改：分层、数据流、关键实现（接口/令牌/实时/名单）变化时

> 只写「改代码前必须知道的结构」。文件位置见 [STRUCTURE.md](STRUCTURE.md)，决策理由见 [DECISIONS.md](DECISIONS.md)。

## 0. 仓库模块

```
:app      Android 客户端（Compose UI / ViewModel / Repository / Mock / Retrofit）
   │ 依赖
   ▼
:shared   纯 Kotlin 契约（ExpenseChain 哈希链、ExpenseValidation 金额/类别/分摊）
   ▲
   │ 依赖
:server   服务端（JDK HttpServer + JSON 落盘），按 docs/api.md 实现同一份契约
```

- 共享模块**保留原包名** `com.kernixdev.conest.core.validation`，客户端 import 不用改。
- `:shared` 里不能出现 `android.*` 或 `androidx.*`；中文文案留在客户端（`R.string`）。
- 客户端默认 `conest.mockApi=true` 走 Mock；设成 `false` 并指到 `:server` 即切真实后端，UI/Repository 零改动。

## 1. 分层

```
ui/         Compose 页面 + ViewModel（只读 StateFlow，不碰网络）
  ↓
data/       Repository（业务聚合）+ Mock 实现 + 实时通道 + 本地存储
  ↓
core/net/   接口层（Retrofit 声明、统一响应、错误收敛、token）
core/       AppGraph（手工装配）、AppConfig（BuildConfig 注入）
shared/     版本链与金额规则（跨端共用，见 §0）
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
- 收到事件的动作：`member.joined` → 刷宿舍（成员数）+ 成员列表；`member.updated` → 只刷成员列表；`dorm.updated` → 刷宿舍；
  `expense.created` / `expense.edited` → 账单列表静默重拉（不闪加载态，失败保持现状）。
- 帧格式与事件表见 [docs/api.md](docs/api.md) §7。

## 6. 账单（P5 / P6）

- **金额只走整数「分」**：输入框里是「元」字符串，提交前用 `ExpenseValidation.parseAmountToMinor()` 转成分，展示走 `formatAmount()`（符号 + 千分位 + 两位小数），编辑预填用 `formatAmountInput()`，全程不碰浮点。
- **校验集中在 `core/validation/ExpenseValidation.kt`**，UI 与 Mock 共用一套规则，避免「前端放过、后端拒绝」；错误码仍按接口契约（3003 金额 / 3004 付款人 / 1001 参数）。
- **列表**：`GET /expenses?limit&cursor&tz`，首屏 20 条；超过一页显示「加载更多」（P7 再考虑触底自动加载）。翻页结果按 `id` 去重 —— 实时推来的新账会插在首屏，直接拼接会出现重复行。
- **新增**：付款人候选来自 `GET /dorms/current/members`（默认自己，否则第一位成员），不做自由输入；`Idempotency-Key` 由 ViewModel 持有，一次「填写 → 提交」内不变、成功后换新，弱网重试不会写两条账。
- **编辑**：只把**变化的字段** + `expectedVersion` 交给 `PATCH`；服务端版本不一致返回 `3002`，表单展示服务端文案，详情页刷新后重试。无变化时本地直接返回，不写 commit。
- **时区**：请求带设备 `tz`；展示统一把 `occurredAt` 换算到设备时区（`BillFormat.formatOccurredAt`），今年内的账省掉年份。
- **版本链**：新增写 `version = 1` 的创世 commit，编辑追加一版；`core/validation/ExpenseChain` 负责 canonical JSON（键序、无空格、非 ASCII 原样）+ SHA-256 + 整链校验，**Mock 写入、`/verify`、客户端本地校验共用同一套规则**。P5 旧数据在 Mock 加载时按当前快照补 v1 并重算链头。
- **本地校验**：详情页用 `order=asc` 拉历史（单页 100），按 `ExpenseChain.verify` 重算；不一致只提示「第 X 版校验失败」，不阻断查看（`docs/expense-versions.md` §5.2）。
- **统计**：`GET /expenses/summary?period&tz` 分币种合计（不换算汇率）；`term` 取宿舍学期区间，没配置时服务端回落本月并标 `fallback`，界面给「去设置学期」。**已作废的账不计入统计**。
- **只能改/作废/恢复（P9 / P9.1）**：没有删除接口。作废走 `POST /expenses/{id}/revoke` → 追加一版 `op = revoke` 的 commit（`fields = []`），记录上置 `status = revoked` / `lastOp = revoke`；撤销作废走 `.../restore`（`op = restore`，`status` 回到 `active`）。`version` 每次都 +1，链始终连续；已作废不能改（`3006`），没有作废时不能恢复（`1001`）。
- **权限（P9）**：`PATCH` / `revoke` / `restore` 只允许宿舍长（`DormDto.role == "leader"`），否则 `3005`；UI 用 `dormState.isLeader` 决定是否显示编辑/作废/恢复入口（服务端仍会拦，前端只是不给错觉）。宿舍管理（改名 / 转让 / 移除成员）同样只有宿舍长可做。
- **类别与分摊（P9）**：`category`（`ExpenseCategory` 五类）与 `splitMemberIds` 存在账单记录上，**不进 snapshot**、不参与链哈希，但改它们会写 `edit` commit 并在 `change.fields` 里留痕。`ExpenseDto.splits[]` 的每人应付由 `ExpenseValidation.splitShares` 均分（余数从前往后各 +1 分），UI 与 Mock 共用同一个函数。

## 7. UI 与导航

- 单 Activity（`MainActivity` → `AppRoot`）：`AppRoot` 只做「会话 → 页面」路由（Splash / 认证 / 主界面）。
- 主界面 `MainScreen`：内容区 + 液态玻璃胶囊导航（主页 / 账单 / 我的）＋ **页内页面栈**
  `MainPage = Tabs | DormSetup | DormDetail | SchoolType | SchoolList | ExpenseDetail | ExpenseEditor`，`BackHandler` 逐级退回。
- 账单详情与编辑共用同一个页面栈：列表 → 详情（`selectedExpenseId`）→ 编辑（`editingExpenseId`）；
  两个 id 都用 `rememberSaveable`，进程恢复后能回到同一页（编辑页若详情还没拉到，先显示占位并补拉，**绝不当成新增**）。
- **换账号必重载**：`homeViewModel.refresh()` / `dormViewModel.refresh()` / `billsViewModel.bindUser(user.id)` 由
  `LaunchedEffect(user.id)` 无条件驱动。ViewModel 是 Activity 作用域的，退出登录会让 `MainScreen` 离开组合、
  `remember` 状态清空，所以「只在 id 变化时刷新」的写法在重新登录的那一帧会失效（P5 踩过）。
- 玻璃着色器可用性由 `ui/theme/GlassSupport` 运行时探测，不可用则降级纯色（**不要删**）。
- 共用组件：`ui/common/AvatarBadge`（本地图 / 昵称首字母）、`ui/common/AlphabetIndexBar`（按下即跳转的字母索引）、
  `ui/common/StatusCards`（加载 / 空 / 错误三态，页面只说「说什么、要不要按钮」）、
  `ui/common/Pieces`（`SectionLabel` / `Pill` / `KeyValueRow` / `SettingsRow`，P8 视觉统一的最小设计件）、
  `ui/bills/ExpenseVisuals`（类别色点/胶囊、`StateBadge`「改/作废」徽标，列表与详情共用）。
- 统计周期胶囊顺序 = `SummaryPeriod.entries` 的顺序（日/周/月/学期/学年），**改顺序只改枚举**，不要在界面里另排。
- 选校页在搜索框下方是省份胶囊（`LazyRow`，按学校数倒序），省份与搜索词是**并且**关系；换省/改词后自动回到列表顶部。
- 账单列表右侧：`historyCount > 1` 显示「改」，`status == revoked` 显示「作废」并把金额置灰 + 删除线；作废单不入统计但仍在列表里。
- 视觉语言（P8）：页面统一 16dp 边距 / 12dp 卡间距 / 18–20dp 卡内边距；一级信息用 26–38sp 半粗（宿舍名、金额），
  二级用 `body2`、次要信息用 `footnote1/2` + `onSurfaceVariantSummary`；可点区域给 `ChevronForward`；
  子页面统一「顶栏返回箭头」，不再用底部文字「返回」。
- 账单列表的翻页靠滚动位置触发（距底部 600px），监听写在 `snapshotFlow` 里而不是把 `scrollState.value`
  读进组合：后者会让整页按像素重组，列表越长越卡。

## 8. Mock 与真实后端切换

```properties
# gradle.properties
conest.mockApi=true                                  # true = Mock（离线可跑）
conest.apiBaseUrl=https://api.example.com/api/v1/    # 必须 / 结尾
```

- 注入到 `BuildConfig.MOCK_API` / `API_BASE_URL`，`AppGraph` 据此选择 `MockConestApi` 或 `NetworkModule`。
- Mock 数据落在 `filesDir`：`mock_profiles.json`（用户表）、`mock_dorms.json`（宿舍表 + 加入时间 + 学期 + **宿舍长**）、`mock_expenses.json`（账单表 + commit 链 + **类别/分摊/作废状态**）、`schools/`（名单缓存）、`avatars/`（头像）。**重启后仍在**。
- 老数据迁移：账单缺 `lastOp` → 取最后一版 commit 的 `op`；宿舍缺 `leaderEmail` → 取第一位成员（见 `DECISIONS.md` D44）。
- Mock 约定：验证码固定 `123456`；`error@conest.local` 复现「邮箱或密码错误」；令牌为 `mock.<base64(用户 JSON)>.<过期戳>`。
- 账单 Mock 的 `Idempotency-Key` 去重是**内存态**（真实后端 24h），杀进程后同 key 会再写一条 —— 只用于联调。

## 9. 构建环境与已知陷阱

- JDK 用 Android Studio 自带 JBR；SDK 路径在 `local.properties`（不入库）；Gradle 走腾讯云镜像、Maven 走阿里云镜像。
- **Miuix 玻璃着色器**：`const float2 kVogel[25]` 写法在部分驱动（含 Pixel 10 Pro AVD）SkSL 编译失败会崩进程 → `GlassSupport` 运行时探测 + 降级。
- **`libs.versions.toml` 不能有 BOM**（PowerShell `Set-Content -Encoding utf8` 会写 BOM，Gradle 报 `Unexpected '\ufeff'`）。
- **Kotlin 块注释会嵌套**：KDoc 里写 `filesDir/schools/*.json` 会让 `/*` 开新注释，报 "Unclosed comment"。
- Miuix `TextField` 目前只有旧重载支持 `VisualTransformation`（密码遮罩），相关文件已 `@Suppress("DEPRECATION")` 并注明等库升级。
- `miuix-blur` 声明 minSdk 33，清单里保留 `tools:overrideLibrary`，API 33 以下自动退化为不透明表面。
