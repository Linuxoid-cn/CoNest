# CoNest 交接文档（HANDOFF）

> 用途：把当前会话的决策压缩传递到新对话。新对话请把工作目录设为 `D:\Project\APP`，先读本文件，再按「分期计划」继续。
> 更新时间：2026-11-28（P0、P1、P2、P3、P3.5、P3.6、P4 已完成）

---

## 0. 一句话现状

`D:\Project\APP` 是 **CoNest**（宿舍账本 App）的原生 Android 工程：
包名 `com.kernixdev.conest`、应用名 `CoNest`、单 Activity + 三 Tab 导航壳、Miuix 主题、Retrofit 3 + OkHttp 5 接口层（Mock / 真实后端一键切换）。

- **P0 完成**：工程改造、接口层、Mock 可切换、`docs/api.md` 契约冻结。
- **P1 完成**：邮箱+密码+验证码注册/登录、60s 倒计时、token 持久化（DataStore）、401 自动刷新、登出、中文错误提示。
- **P2 完成**：昵称修改、字母头像、相册选图（本地预览 + 直传票据链路）、头像预设接口预留、资料改动实时同步到全局会话。
- **P3 完成**：创建宿舍（6 位邀请码）、邀请码加入、宿舍信息页（邀请码可复制）、一人一宿舍限制、宿舍数据落盘。
- **P3.5 完成**：恢复选校（中学 25 862 / 高校 3 308 离线名单 + 首字母分组 + 右侧索引条 + 搜索）。
- **P3.6 完成**（用户追加）：学校从宿舍**移到个人资料**（`MeDto.school` + `PATCH /me`）；
  名单保留内置，新增 `GET /schools/catalog` + 两份全量名单接口，客户端按版本自动下载并落盘（内置兜底）。
- **P4 完成**：宿舍详情成员列表（字母头像 + 昵称 + 加入日期）、`RealtimeClient` 抽象
  （Mock 定时器模拟推送 / 真实后端 OkHttp WebSocket），推送到达自动静默刷新成员与宿舍成员数。

已推送私有仓库：`https://github.com/Linuxoid-cn/CoNest`（仓库名沿用应用名 CoNest）。

## 1. 技术栈（已确定，沿用现有工程）

| 项 | 值 |
| --- | --- |
| 语言 / UI | Kotlin + Jetpack Compose + **Miuix**（不用 Material3） |
| 构建 | AGP 9.5.3 / Gradle 9.9.2 / Kotlin 2.4.21 / Version Catalog |
| 编译 | compileSdk 37 (minor 2) / **minSdk 26** / targetSdk 37 |
| 包名 | **com.kernixdev.conest**（已改） |
| 应用名 | **CoNest**（已改） |
| 深色模式 | **不做开关**，仅跟随系统 |
| 改造方式 | 在现有工程上改造（已完成 P0 的一次性重构） |
| 字体/玻璃 | MiSans 字体族保留；玻璃保留 `GlassSupport` 运行时探测 + 降级 |
| 网络 | **Retrofit 3.0.0 + OkHttp 5.5.1 + kotlinx.serialization 1.13.0**（用户已选 Retrofit） |
| 本地存储 | **androidx.datastore:datastore-preferences 1.3.0**（只存 accessToken/refreshToken/expiresAt） |
| 实时 | **WebSocket**（OkHttp WebSocket，P4 接入） |

## 2. 后端规划（P0 只做接口层，后端未实现）

- **自建 API**（用户自有服务器），**PostgreSQL** 存业务数据。
- **文件存储走 OpenList**（Alist 分支）：图片上传先向业务后端要「直传票据」，再直传 OpenList。
- 统一接口协议：JSON over HTTPS，`/api/v1` 前缀，契约见 **`docs/api.md`**。
- 实时同步：成员/账单变更 **秒级**（WebSocket）。
- **本期只做前端 + 接口层**，后端接口用 Mock 实现，可一键切真实后端。

### 2.1 统一响应包

```json
{ "code": 0, "message": "ok", "data": {}, "requestId": "..." }
```

- `code == 0` 成功；非 0 为业务错误码，`message` 可直接展示（中文）。错误码表见 `docs/api.md` §1.1。
- 认证：`Authorization: Bearer <accessToken>`，另有 refreshToken（轮换）。
- 分页：`cursor` + `limit`；创建类接口带 `Idempotency-Key` 防重复。
- **金额一律用整数「分」传**（`amountMinor: long`）+ `currency`（CNY/USD/HKD），前端显示两位小数。
- 时间一律 ISO-8601 带时区；查询可传 `tz=Asia/Shanghai`（默认取设备时区）。

### 2.2 接口清单（完整字段见 `docs/api.md`）

| 域 | 接口 |
| --- | --- |
| 认证 | `POST /auth/email/code`、`POST /auth/register`、`POST /auth/login`、`POST /auth/refresh`、`POST /auth/logout` |
| 个人资料 | `GET /me`（**P0 已实现**）、`PATCH /me`、`GET /avatars/presets`、`POST /files/upload-ticket` |
| 宿舍 | `POST /dorms`、`POST /dorms/join`、`GET /dorms/current`、`GET /dorms/current/members` |
| 学期 | `GET /dorms/current/term`、`PUT /dorms/current/term` |
| 账单 | `GET /expenses`、`POST /expenses`、`GET /expenses/{id}`、**`PATCH /expenses/{id}`（编辑＝新 commit）**、`GET /expenses/{id}/history`、`GET /expenses/{id}/verify`、`GET /expenses/summary` |
| 实时 | `WS /realtime`：`member.joined`、`member.updated`、`dorm.updated`、`expense.created`、`expense.edited` |

### 2.3 业务规则（已确认）

1. 注册/登录：**邮箱 + 密码 + 邮箱验证码**（短信、第三方登录以后再说）。Mock 验证码固定 **123456**。
2. 一个用户**只能属于一个宿舍**。
3. 邀请码：**6 位大写字母 + 数字，永久有效**；将来后端有域名后再做「域名分享链接」。
4. 宿舍人数：**不设上限**；**暂不做角色/权限**。
5. 记账：金额两位小数；**支持人民币 / 美元 / 港元切换**；有说明；**付款人必须从本宿舍成员中选择**。
6. 账单：**前端可编辑**（用户 2026-11-28 确认，不再只读）；每次编辑提交一次 **commit**，由**服务端**生成版本号与哈希并写入哈希链，**客户端不能提交 hash/版本号**；服务器管理员仍可直接改库（哈希链用于取证与发现局部篡改，不做强制拦截）。
7. 统计：本日 / 本周 / 本月 / 本年 / **本学期**（学期区间由用户在宿舍级配置里自行选择，见 `docs/api.md` §5）。
8. 列表：按时间**倒序**（同时间按创建时间、id 兜底，保证稳定）。
9. 成员之间**秒级同步**（WebSocket）。
10. 头像：默认**昵称首字母字母头像**；可从**相册选图上传**；预留「后端下发内置头像」接口。
11. **不擅自增加任何功能**，新想法必须先问用户。
12. 统计**不做跨币种汇率换算**（未确认），按币种分开返回。

## 3. 约束（必须遵守）

- 只做已确认的功能，**不提前实现**后续阶段内容。
- 不要一次性生成全部代码；**按分期交付**，每期可运行、可验证。
- 架构保持简单：分层（ui / data / 接口层），**不引入过度设计**（不提前上 Hilt、多模块、复杂抽象）。
- 每个新依赖必须先说明理由并在 `libs.versions.toml` 统一管理。

## 4. 分期计划

| 阶段 | 交付内容 | 状态 |
| --- | --- | --- |
| **P0 改造与接口层** | 包名/应用名、移除演示业务、主题、单 Activity 导航壳、Retrofit+OkHttp 网络层（统一响应/错误/加载态）、Mock 可切换、`docs/api.md` | ✅ **已完成**（2026-11-28） |
| **P1 认证** | 注册（邮箱+密码+验证码，含 60s 倒计时）、登录、登出、token 持久化与自动刷新 | ✅ **已完成**（2026-11-28） |
| **P2 个人资料** | 昵称修改、字母头像生成、相册选图（本地预览 + Mock 上传）、头像预设接口预留 | ✅ **已完成**（2026-11-28） |
| **P3 宿舍** | 创建宿舍（展示并复制邀请码）、邀请码加入、宿舍信息页 | ✅ **已完成**（2026-11-28） |
| **P3.5 选校**（用户追加） | 恢复离线学校名单（中学 / 大学）、首字母分组 + 右侧索引条、搜索 | ✅ **已完成**（2026-11-28） |
| **P3.6 名单下发 + 学校归个人**（用户追加） | `GET /schools/catalog` 版本比对、`/schools/middle` `/schools/university` 全量下载并落盘；学校从宿舍迁到 `MeDto.school`，入口移到「我的」 | ✅ **已完成**（2026-11-28） |
| **P4 成员** | 成员列表（头像+昵称）、WebSocket 接入（Mock 用定时器模拟推送） | ✅ **已完成**（2026-11-28） |
| **P5 记账** | 新增账单页（金额两位小数 + 币种切换 + 说明 + 付款人选择）、账单列表（倒序、时区） | 未开始 |
| **P6 统计与详情** | 日/周/月/年/学期总额、账单详情 + **编辑（提交 commit）** + 历史只读列表（可本地校验哈希链） | 未开始 |
| **P7 打磨** | 空态/错误态/弱网提示、API 37 兼容回归、性能检查 | 未开始 |

P0 验收记录：

- `gradlew.bat :app:assembleDebug` → BUILD SUCCESSFUL，产物 `app/build/outputs/apk/debug/app-debug.apk`（19.6 MB）。
- `emulator-5554`（Pixel 10 Pro AVD / API 37）安装启动，无 `FATAL EXCEPTION`；首页显示
  「环境：Mock 数据源 / 接口地址：https://api.example.com/api/v1/ / 已连通：Kernix（kernix@conest.local）」，
  玻璃导航栏在着色器不可用的模拟器上正确降级为纯色。

P1 验收记录（同一台 AVD，adb 实际操作 + uiautomator dump 校验）：

- 登录：`kernix@conest.local` + 密码 → 进入主界面，自检卡片显示邮箱前缀昵称。
- 错误：`error@conest.local` → 红字「邮箱或密码错误」（Mock 返回业务码 1004）。
- 注册：`发送验证码` → 倒计时 60→56→39→31s 递减 + 提示「验证码已发送（Mock 固定 123456）」；
  填 `123456` + 密码 + 昵称 `Kernix` → 注册成功并自动登录，主页昵称显示 `Kernix`。
- 会话持久化：`am force-stop` 后重启 → 直接进主界面（DataStore 令牌 + `/me` 校验）。
- 登出：「我的」→ 退出登录 → 回到登录页，表单已清空（含密码）。
- 自动刷新：`TokenAuthenticator` 在 401 时用 refreshToken 换新会话并重放请求（Mock 不产生 401，真实后端生效）。

P2 验收记录（同一台 AVD，adb 实际操作 + `run-as` 查落盘文件）：

- 改昵称：`我的 → 修改 → Ame → 保存` → 页面提示「昵称已更新」，头像字母同步变 `A`；回到首页，自检卡显示「已连通：Ame」。
- 换头像：`更换头像 → 系统 Photo Picker → 选图` → 提示「头像已更新」，圆形头像显示所选图片。
- 重启校验：`am force-stop` + 重启 → 昵称 `Ame`、图片头像仍在（`/me` 读 `MockProfileStore`）。
- 落盘检查：`files/mock_profiles.json` = `{"kernix@conest.local":{...,"nickname":"Ame","avatarUrl":"file://.../files/avatars/avatar_*.jpg"}}`；`files/avatars/` 只留最新一张。

P3 验收记录（同一台 AVD，两个 Mock 账号）：

- 账号 A（`3891955863@qq.com`）：主页空态 → 创建宿舍 `3hao-512` → 跳宿舍信息页，邀请码 **LP69BL**，`1 位成员`；点「复制邀请码」提示「已复制到剪贴板」。
- 重启（`force-stop` + 启动）→ 主页宿舍卡显示宿舍名 / `邀请码 LP69BL` / `1 位成员`（`MockDormStore` 落盘生效）。
- 账号 B（`ame@conest.local`）：退出 A → 登录 B → 主页空态 → 输入 `LP69BL` 加入 → 宿舍信息页显示 `2 位成员`。
- 落盘检查：`files/mock_dorms.json` 里两个邮箱都指向同一 `dorm_*`，`memberEmails` 为两条。
- 顺带修掉一个换账号 bug：`HomeViewModel` / `DormViewModel` 是 Activity 作用域，换账号后不会自动刷新，现在按 `user.id` 变化重新拉取。

P3.5 验收记录（同一台 AVD，名单来自 assets）：

- 宿舍详情页新增「学校 / 未选择 / 选择」行 → 点「选择」进入类型页（中学 / 大学）。
- 中学名单加载 25 862 条，首字母分组正常（A 组：阿巴嘎旗蒙古族中学、阿坝县藏文中学…）。
- 右侧索引条点击 **H** → 精确跳到 H 组（Harrow International School Shanghai、哈巴河县初级中学…），不再错位；
  拖动按手指竖直位置连续换字母。
- 搜索：输入 `Harrow` → 命中 H 组唯一结果（上海市）；输入不存在的英文 → 「没有匹配的学校」。
- 选中「哈巴河县初级中学」→ 回详情页，`学校` 行变为该中学（`PATCH /dorms/current`）。
- 重启（`force-stop` + 启动）→ 学校仍是所选中学（`mock_dorms.json` 里多了 `school` 字段）。
- 索引条踩坑：`detectVerticalDragGestures` 要等手指移动才回调，单击索引条无效；改用 `awaitEachGesture`
  按下即选中，并让 24 个字母用 `weight(1f)` 均分整个触摸区，点击位置与字母严格对应。

P3.6 验收记录（同一台 AVD）：

- 「我的」页新增「学校 / 未选择 / 选择」→ 点进类型页 → 中学 → 名单顶部显示 **在线名单 v2 · 25862 所**
  （Mock 的 `catalog.version = 2` 比内置 1 新，触发下载）。
- 索引到 H 选「哈巴河县初级中学」→ 回「我的」：`学校` 显示该中学（`PATCH /me`）。
- 落盘检查：`files/schools/middle.json`（2.44 MB）、`university.json`（288 KB）、`meta.json`（`2`）；
  `files/mock_profiles.json` 中 `ame@conest.local` 多了 `"school":"哈巴河县初级中学"`（`kernix@…` 仍是 `null`，旧数据兼容）。
- 重启 → 「我的」学校仍是该中学（`/me` 读 MockProfileStore）。
- 编译期踩坑：KDoc 里写了 `filesDir/schools/*.json`，Kotlin 的块注释会**嵌套**，`/*` 导致 "Unclosed comment"；
  改成不带 `/*` 的写法即可。

P4 验收记录（同一台 AVD）：

- 宿舍详情页出现「成员」卡片：`ame / 3891955863` 两行，字母头像 + 加入日期，顺序稳定（`joinedAt` 升序，同时间按 id）。
- 停在该页 20 秒：Mock 实时通道自行推了两条 `member.joined`，列表**自动多出** `roommate1`、`roommate2`（无需手动刷新）。
- 再等 18 秒：人数到上限 4 后停止推送，列表不再变化（避免演示数据无限增长）。
- 顶部「N 位成员」原本不跟着变，已修：`member.joined` 时同时 `refresh()` 宿舍 + `refreshMembers()`
  （重启后详情页显示「4 位成员」，与列表一致）。
- 真实后端路径：`OkHttpRealtimeClient` 连 `wss://<host>/api/v1/realtime`（握手带 Bearer、`pingInterval 30s`、
  断线 1→2→4→…→30s 退避、重连带 `?since=<lastSeq>`），Mock 模式下不会创建。

## 5. 原「待确认」六问 —— 已全部确认（2026-11-28）

| # | 问题 | 结论 |
| --- | --- | --- |
| 1 | 「本学期」定义 | **第一/第二学期由用户自行选择起止时间**，按宿舍保存（`GET/PUT /dorms/current/term`）；统计 `period=term` 用该区间 |
| 2 | 前端账单只读？ | **改为可编辑**。每次编辑 → 服务端生成一个 commit 写入 JSON 哈希链；**只有服务器能写**版本数据；管理员仍可改库（哈希链=取证，不拦人）。见 `docs/expense-versions.md` |
| 3 | 实时通道 | **WebSocket** 可以 |
| 4 | Mock 验证码 | **固定 123456** |
| 5 | 接口基地址 | 先用占位 **`https://api.example.com/api/v1/`**，等域名再换 |
| 6 | 网络库 | **Retrofit + OkHttp**（Retrofit 3.0.0 / OkHttp 5.5.1 / kotlinx.serialization） |

## 6. 已知环境坑（务必保留处理）

- `miuix-glass` 的 RuntimeShader 在 **Pixel 10 Pro AVD（API 37）** 上 SkSL 编译失败会直接崩进程。
  `ui/theme/GlassSupport.kt` 做运行时探测 + 降级，**不要删掉**。
- 本机工具链：JDK 用 Android Studio 自带 JBR（`C:\Users\Kernix\AppData\Local\android-toolchain\android-studio\jbr`），
  SDK 在 `...\android-toolchain\sdk`；构建命令 `gradlew :app:assembleDebug`。
- Gradle Wrapper 走腾讯云镜像，Maven 走阿里云镜像（`settings.gradle.kts`）。
- 设备：`adb devices` 当前有 `48cd964f`（真机）与 `emulator-5554`（AVD）。
- **往 `libs.versions.toml` 写文件时注意 BOM**：Windows PowerShell 的 `Set-Content -Encoding utf8` 会写 BOM，
  Gradle 解析 TOML 直接报 `Unexpected '\ufeff'`；用无 BOM 的 UTF-8 写入。

## 7. 新对话怎么继续

1. 工作目录设为 `D:\Project\APP`；
2. 先读本文件 + `docs/api.md`（账单相关再读 `docs/expense-versions.md`）；
3. 从 **P5（记账：新增账单页 + 账单列表）** 开始，一次只做一期；4. 每期结束更新本文件的「分期计划」状态与验收记录，并推送到 `origin/main`。

## 8. 交付物清单

```
app/src/main/java/com/kernixdev/conest/
├── CoNestApp.kt                         Application：只做 AppGraph.init
├── MainActivity.kt                      单 Activity 入口
├── core/
│   ├── AppGraph.kt                      手工依赖装配 + Mock/真实后端开关
│   ├── config/AppConfig.kt              BuildConfig 注入：mockApi / apiBaseUrl / Mock 验证码
│   ├── validation/AuthValidation.kt     邮箱/密码/验证码/昵称校验（UI 与 Mock 共用）
│   └── net/
│       ├── ApiEnvelope.kt               统一响应包
│       ├── ApiError.kt                  Business / Http / Network / Unexpected
│       ├── ApiResult.kt                 Success / Failure + map/dataOrNull
│       ├── ApiCall.kt                   apiCall {} / apiCallUnit {}：异常收敛成 ApiResult
│       ├── AppJson.kt                   全局 Json 配置
│       ├── ConestApi.kt                 业务接口（me / presets / upload-ticket / dorms / schools）
│       ├── AuthApi.kt                   认证接口（P1：code / register / login / refresh / logout）
│       ├── TokenStore.kt                DataStore 持久化 + 内存 StateFlow（拦截器同步读）
│       ├── AuthInterceptor.kt           附加 Authorization: Bearer
│       ├── TokenAuthenticator.kt        401 → refreshToken 换新会话 → 重放（限一次）
│       ├── JsonConverterFactory.kt      自定义 kotlinx.serialization 转换器
│       ├── NetworkModule.kt             authClient / apiClient 两套 OkHttp + Retrofit
│       └── dto/{MeDto,AuthDtos,MeDtos,DormDtos,SchoolDtos,MemberDtos}.kt
├── data/
│   ├── mock/MockConestApi.kt            同时实现 ConestApi + AuthApi 的假数据源
│   ├── mock/MockProfileStore.kt         Mock 的「服务端用户表」，落盘 mock_profiles.json
│   ├── mock/MockDormStore.kt            Mock 的「宿舍表 + 邮箱→宿舍 + 加入时间」，落盘 mock_dorms.json
│   ├── realtime/RealtimeClient.kt       实时通道抽象 + 事件类型常量
│   ├── realtime/MockRealtimeClient.kt   定时器模拟 member.joined（真的往宿舍加人）
│   ├── realtime/OkHttpRealtimeClient.kt 真实 WebSocket（Bearer / 心跳 / 退避重连 / since 续传）
│   ├── local/AvatarStore.kt             相册图复制到私有目录 + 本地 URI ↔ 路径
│   ├── local/SchoolAssetSource.kt       内置名单读取（assets）+ 下载缓存目录（filesDir/schools）
│   ├── model/School.kt                  离线名单条目（name/province/city/initial）+ SchoolType
│   ├── repository/MeRepository.kt       资料读改（含 school）/ 头像预设 / 上传票据
│   ├── repository/DormRepository.kt     当前宿舍 / 创建 / 邀请码加入（2003 → 空态）
│   ├── repository/SchoolRepository.kt   内置 → 缓存 → 内存三级读取 + 版本比对与下载落盘
│   ├── repository/AuthRepository.kt     注册/登录/验证码/登出/启动恢复/会话同步
│   └── session/SessionState.kt          Loading / LoggedOut / LoggedIn(user)
└── ui/
    ├── AppRoot.kt                       会话 → 页面路由（Splash / 认证 / 主界面）
    ├── MainScreen.kt                    内容区 + 玻璃胶囊导航栏 + 宿舍/选校页面栈
    ├── navigation/MainTab.kt            主页 / 账单 / 我的
    ├── session/SessionViewModel.kt      全局会话 + 登出
    ├── auth/{AuthScreen,AuthViewModel,AuthFormState}.kt   登录/注册（60s 倒计时）
    ├── home/{HomeScreen,HomeUiState,HomeViewModel}.kt     自检卡 + 宿舍卡
    ├── dorm/{DormUiState,DormViewModel,DormSetupScreen,DormDetailScreen}.kt   （P4：详情页含成员列表）
    ├── school/{SchoolTypeScreen,SchoolListScreen}.kt      类型选择 + 名单（搜索/分组/索引/来源提示）
    ├── common/AlphabetIndexBar.kt       右侧字母索引条（按下即跳转）
    ├── common/AvatarBadge.kt            圆形头像（本地图片 / 昵称首字母），资料页与成员列表共用
    ├── bills/BillsScreen.kt             占位（P5/P6）
    ├── profile/{ProfileScreen,ProfileViewModel}.kt        头像 / 昵称 / 学校 / 登出
    └── theme/{Theme,Type,GlassSupport,Colors}.kt

app/src/main/assets/
├── universities.json      3 308 所高校（288 KB）
└── schools_middle.json    25 862 所中学（2.4 MB）

docs/api.md              接口契约（含错误码、学期、账单版本链、WS）
docs/expense-versions.md 账单 commit / 哈希链规范 + 服务端写入流程 + 前端校验
tools/expense_chain_ref.py 哈希链参考实现与测试向量
tools/build_school_data.py 学校名单生成脚本（下载 → 清洗 → 生成 assets，需 pypinyin）
```

启动自检方式：改 `gradle.properties` 的 `conest.mockApi=false` + `conest.apiBaseUrl=<真实地址>`，
接口层零代码改动；首页「接口层自检」卡片会显示当前环境与 `GET /me` 的真实返回。
