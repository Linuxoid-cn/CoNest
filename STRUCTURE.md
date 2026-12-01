# STRUCTURE — 文件结构与职责

> 层级：实现 · 更新：2026-11-28 · 何时改：新增/移动/删除文件时（与 git ls-files 对齐）

> 与 `git ls-files` 对齐。**新增/移动/删除文件时同步更新本文件**（每个源文件单独一行，便于检索）。

## 根目录

```
CoNest/
├── PROJECT.md            项目状态与入口（新会话先读）
├── ARCHITECTURE.md       架构与实现要点
├── STRUCTURE.md          本文件
├── DECISIONS.md          技术决策记录
├── TODO.md               待办、缺陷、技术债
├── CHANGELOG.md          分期变更与验收记录
├── README.md             对外介绍（GitHub 首页）
├── build.gradle.kts      根脚本：声明插件版本（apply false）
├── settings.gradle.kts   仓库镜像 + 模块（:app / :shared / :server）
├── gradle.properties     JVM 参数 + conest.mockApi / conest.apiBaseUrl（入库的出厂默认值）
├── local.properties      【不入库】本机 SDK 路径 + conest.apiBaseUrl（换服务器只改这里）
├── gradle/libs.versions.toml   依赖与插件版本唯一入口
├── gradle/wrapper/       Gradle Wrapper 9.9.2（jar + properties）
├── gradlew / gradlew.bat
├── .gitignore / .gitattributes  排除构建产物/IDE/签名/服务端数据；源码统一 LF
├── docs/api.md                   v1 接口契约
├── docs/expense-versions.md      账单 commit 与哈希链规范
├── docs/server-address.md        换服务器只改一行（小白教程：链路 + 排查）
├── docs/publish-clean.md         发布到 GitHub 前的净化清单 + 历史清洗
├── docs/REVIEW-2026-11.md        服务端 + 客户端全量体检（P0/P1/P2 建议）
├── docs/release-notes/           各版本更新说明（中英双语，例如 1.1.1.md）
├── docs/screenshots/             界面截图（客户端 + 管理后台，README 画廊用）
├── docs/images/                  README 顶部的宣传图
├── .github/workflows/android-release.yml   CI：推 tag / 手动 / 后台「立即构建」→ 出 APK + Release
├── .github/scripts/apply-build-overrides.sh  CI 现场改版本号 / 包名 / 应用名 / 图标
├── tools/build_school_data.py    生成内置学校名单
├── tools/expense_chain_ref.py    哈希链参考实现 + 测试向量
├── tools/check-clean.ps1         发布前扫描：个人邮箱/内网 IP/测试口令/绝对路径/私钥
├── app/                          Android 客户端模块
├── shared/                       共享契约模块（纯 Kotlin，无 Android 依赖）
└── server/                       服务端模块（Kotlin/JVM + JDK HttpServer）
```

## 模块边界

| 模块 | 依赖 | 放什么 | 不放什么 |
| --- | --- | --- | --- |
| `:app` | `:shared` | Compose UI、ViewModel、Repository、Mock 数据源、Retrofit 接口层 | 哈希算法与金额规则的实现（在 `:shared`） |
| `:shared` | 无（纯 JVM） | 版本链 canonical/hash/verify、金额与类别规则、分摊均分、字段中文名 | Android 资源、网络、UI |
| `:server` | `:shared` | HTTP 路由、鉴权、宿舍/账单业务、JSON 落盘、学校名单 | Android 代码、Compose |

> 包名保持 `com.kernixdev.conest.*`：`:shared` 里仍是 `com.kernixdev.conest.core.validation`，所以客户端 import 不用改，迁移成本最低。

## shared/src/main/kotlin/com/kernixdev/conest/core/validation

| 文件 | 职责 |
| --- | --- |
| `ExpenseChain.kt` | 版本链：canonical JSON、commit hash、整链校验（客户端 `/verify` 与服务端写入共用） |
| `ExpenseValidation.kt` | 金额「元↔分」、币种、类别契约值、说明长度、分摊均分 `splitShares`、字段中文名 |

## server

| 文件 | 职责 |
| --- | --- |
| `server/build.gradle.kts` | Kotlin/JVM + serialization + application；resources 复用 `app/src/main/assets`（学校名单） |
| `server/Dockerfile` | 多阶段镜像：jdk 构建 `:server:installDist` → jre 运行（`/data` 卷、healthcheck、非 root 用户） |
| `server/docker-compose.yml` | `context: ..`（构建需要仓库根）+ 8080 端口 + `conest-data` 卷 + `restart: unless-stopped` |
| `server/.dockerignore` / `Dockerfile.dockerignore` | 排除 `build/`、`data/`、日志 |
| `server/run.ps1` | 本机一键 `:server:run` 并打印仪表盘地址 |
| `server/config/application.properties` | 端口 / 绑定地址 / 数据目录 / token 有效期（`-D` 可覆盖） |
| `server/src/main/resources/web/index.html` | 管理后台外壳：内联 SVG 图标精灵、三组侧边栏（9 页）、顶栏、toast、主题预置 |
| `server/src/main/resources/web/app.css` | 设计 token（浅/深色）+ 布局 + 控件 + 表格 + 时间线 + 柱状图 + 骨架/空态 + 弹层/表单/日志控制台/终端 + 响应式 + **P17 `.upload-drop` 上传区** |
| `server/src/main/resources/web/app.js` | 原生 JS：路由（含旧链接别名）、fetch 封装、toast、概览/宿舍审计/接口/学校/系统/默认头像/账号管理、分页与搜索；**P17 头像上传改成拖拽 + 预览，超管行的操作列只显示说明** |
| `server/src/main/resources/web/admin-extras.js` | P12–P13 扩展页：邮箱系统 / 宿舍与用户 / 账单审计 / 终端 + 弹层、表单、日志控制台、终端（事件委托，复用 app.js 工具） |
| `server/src/main/resources/web/favicon.svg` | 品牌图标（深浅色自适应） |
| `server/scripts/smoke.ps1` | 115 项端到端冒烟断言（认证 / 宿舍 / 账单链 / 作废恢复 / 多学期 / 邀请码 TTL / 审计 / 仪表盘 / 错误码） |
| `server/README.md` | 怎么跑、41 条路由清单、Docker 部署、数据与备份、已验证记录、已知缺口 |
| `src/main/kotlin/.../server/Main.kt` | 读配置 → 装配 store/service → 建路由 → 启动 HttpServer（含 shutdown hook） |
| `src/main/kotlin/.../server/config/ServerConfig.kt` | 三层配置：properties 文件 / classpath 兜底 / `-D` 覆盖；`dataDir` 相对仓库根解析 |
| `src/main/kotlin/.../server/auth/TokenService.kt` | 无状态 token：`a1.<b64url(MeDto)>.<exp>.<HmacSHA256>`，校验过期与签名并还原用户 |
| `src/main/kotlin/.../server/http/ApiCodes.kt` | 错误码常量（1001…5000 + 2004，与 `docs/api.md` §1.1 对齐） |
| `src/main/kotlin/.../server/http/ApiException.kt` | 业务异常（码 + 中文文案 + HTTP 状态） |
| `src/main/kotlin/.../server/http/ApiJson.kt` | 统一响应包写出 + 请求体解析（失败 → 1001） |
| `src/main/kotlin/.../server/http/Dtos.kt` | 出参/入参 DTO（与客户端字段同名同义） |
| `src/main/kotlin/.../server/http/AdminOpsDtos.kt` | P12 后台写接口与审计 DTO（邮箱系统 / 宿舍用户 / 账单 + commits） |
| `src/main/kotlin/.../server/http/SystemDtos.kt` | P13 运行环境、数据文件、Web 终端 DTO |
| `src/main/kotlin/.../server/http/EndpointCatalog.kt` | 85 条路由的用途说明 + 调用方（接口实验室数据源） |
| `src/main/kotlin/.../server/http/RequestContext.kt` | 当前用户（从 Bearer 解析）+ 请求工具（含 `clientIp`） |
| `src/main/kotlin/.../server/http/Router.kt` | 极简路径匹配（method + 分段 + 路径参数） |
| `src/main/kotlin/.../server/http/Routes.kt` | 99 条路由注册（auth / me / pay-qr / files / avatars / dorms / terms / invite / audit / expenses(+settle/attachments) / schools / mail / 管理写接口 / 终端 / health / realtime 501） |
| `src/main/kotlin/.../server/store/StoreFiles.kt` | JSON 落盘（`.tmp` + ATOMIC_MOVE）、加载与缺失兜底 |
| `src/main/kotlin/.../server/store/UserIds.kt` | 邮箱 → 稳定用户 id（与客户端 Mock 的映射规则一致） |
| `src/main/kotlin/.../server/store/ProfileStore.kt` | 用户资料表（昵称 / 头像 / 学校 / 密码 / 禁用 / 最近登录） |
| `src/main/kotlin/.../server/store/DormStore.kt` | 宿舍表 + 邮箱→宿舍 + 邀请码（含 TTL）+ 多学期 + 宿舍长 + `uid` / 归档 / 后台拉人 |
| `src/main/kotlin/.../server/store/DormEventStore.kt` | 审计事件：改名/转让/移除/TTL/学期/凭据/还款/催收 → `dorm_events.json`（客户端只读；后台可改/删/清空） |
| `src/main/kotlin/.../server/store/ExpenseStore.kt` | 账单表 + commit 链（版本、链头、状态、类别、分摊、标签、后台改动计数、commit origin/reason/rewritten） |
| `src/main/kotlin/.../server/store/MailStore.kt` | 邮件系统存储：SMTP 配置 / 模板 / 验证码 / 全量日志（`mail.json`） |
| `src/main/kotlin/.../server/store/AdminAuditStore.kt` | **运营审计（append-only）**：后台写操作 before/after → `admin_audit.json` |
| `src/main/kotlin/.../server/store/IdempotencyStore.kt` | `Idempotency-Key` 去重（24h） |
| `src/main/kotlin/.../server/service/AuthService.kt` | 验证码（走 MailService）/ 注册 / 登录 / 刷新 / 登出 |
| `src/main/kotlin/.../server/service/AuthRules.kt` | 邮箱 / 密码 / 昵称规则（AuthService 与 MailService 共用） |
| `src/main/kotlin/.../server/service/MailService.kt` | 发码 / 核对 / 冷却与日限流 / 模板渲染 / SMTP 发送 / 日志与统计 |
| `src/main/kotlin/.../server/mail/SmtpMailer.kt` | 零依赖 SMTP 客户端（ssl / starttls / plain、AUTH PLAIN|LOGIN、multipart base64） |
| `src/main/kotlin/.../server/mail/MailTemplateRenderer.kt` | 模板占位符渲染（10 个变量、未知占位符保留、预览与真实发送同一套） |
| `src/main/kotlin/.../server/service/AdminOpsService.kt` | 后台写操作：宿舍 / 用户 / 改账 / 重写历史 / 标签 / 按宿舍分组的账单审计 |
| `src/main/kotlin/.../server/service/SystemInfoService.kt` | 运行环境快照（发行版 / 内核 / shell / 容器 / 运行时长）+ 数据文件用途地图 |
| `src/main/kotlin/.../server/service/TerminalService.kt` | Web 终端：容器内执行命令、cwd 保留、超时/输出上限、命令写运营审计 |
| `src/main/kotlin/.../server/service/MeService.kt` | 资料读改、内置头像列表、收款码（`/me/pay-qr`）、`/me/removed` |
| `src/main/kotlin/.../server/service/FileService.kt` | 文件直传：开票 / 收字节 / 签名读回（≤5 MB） |
| `src/main/kotlin/.../server/store/FileStore.kt` | 文件仓库：`files.json` + `data/files/<id>.bin`（原子写、按用途、HMAC 签名 URL） |
| `src/main/kotlin/.../server/image/PngEncoder.kt` | 手写 PNG 编码（IHDR/IDAT/IEND，零依赖） |
| `src/main/kotlin/.../server/image/AvatarPresets.kt` | 8 张内置头像逐像素生成 + 进程内缓存 |
| `src/main/kotlin/.../server/http/AdminLoginPage.kt` | 后台登录页（账号 + 密码，服务端渲染，无 JS） |
| `src/main/kotlin/.../server/store/AdminAccountStore.kt` | 后台管理员账号（`admin_accounts.json` 只存普通管理员，PBKDF2）；**P17：初始超管每次启动 `rotateBootstrap()` 只放内存、明文只进启动日志、删不掉改不了** |
| `src/main/kotlin/.../server/auth/AdminSessionStore.kt` | 后台内存会话（8 小时，改密/禁用即踢） |
| `src/main/kotlin/.../server/store/AvatarLibraryStore.kt` | 默认头像库（`avatars.json` + `data/avatars/`，上传/启停/排序/下发） |
| `src/main/kotlin/.../server/http/AdminAccountDtos.kt` | 账号出参（永远不带哈希） |
| `src/main/kotlin/.../server/http/AdminAvatarDtos.kt` | 默认头像出参（带可显示相对路径） |
| `server/src/main/kotlin/.../server/service/AdminService.kt` | 管理后台：`web/` 静态资源 + 只读数据接口（概览/宿舍/账单/用户/审计/接口清单） |
| `src/main/kotlin/.../server/service/DormService.kt` | 建/加入/当前/成员/改名/移除/转让/学期 |
| `src/main/kotlin/.../server/service/ExpenseService.kt` | 列表(+settle 过滤)/新增/详情/编辑/作废/恢复/历史/校验/统计/凭据附件/还款状态（链写入全在服务端）+ **P17 还款中心 `repayments()`（pay/review/waiting + 我这一份）** |
| `src/main/kotlin/.../server/service/SchoolService.kt` | 从 classpath 读学校名单 + catalog 版本 |

## app/src/main

```
AndroidManifest.xml            INTERNET/ACCESS_NETWORK_STATE、单 Activity、Application=CoNestApp
assets/universities.json       3 308 所高校（288 KB）
assets/schools_middle.json     25 862 所中学（2.4 MB）
res/font/mi_sans_regular.ttf   MiSans 常规（子集）
res/font/mi_sans_semibold.ttf  MiSans 半粗（子集）
res/values/strings.xml         全部中文文案
res/values/{colors,themes}.xml            日间配色与主题
res/values-night/{colors,themes}.xml      夜间配色与主题
res/mipmap-anydpi-v26/ic_launcher*.xml    启动图标
res/drawable/ic_launcher_foreground.xml   图标前景
```

## app/src/main/java/com/kernixdev/conest

### 入口

| 文件 | 职责 |
| --- | --- |
| `CoNestApp.kt` | Application：只做 `AppGraph.init(context)` |
| `MainActivity.kt` | 单 Activity，`setContent { AppTheme { AppRoot() } }` |

### core

| 文件 | 职责 |
| --- | --- |
| `core/AppGraph.kt` | 手工依赖装配；按 `AppConfig.useMockApi` 选 Mock/真实；提供 realtime |
| `core/config/AppConfig.kt` | BuildConfig 注入：`useMockApi` / `apiBaseUrl` / Mock 验证码 |
| `core/validation/AuthValidation.kt` | 邮箱/密码/验证码/昵称规则（UI 与 Mock 共用） |
| `core/validation/ExpenseValidation.kt` | 账单规则：金额「元↔分」解析/格式化、币种、类别、说明长度、**分摊均分 `splitShares`**、字段中文名（UI 与 Mock 共用） |
| `core/validation/ExpenseChain.kt` | 账单版本链：canonical JSON、commit hash、整链校验（服务端/客户端共用） |
| `core/validation/TermValidation.kt` | 学期区间校验 + 两个学期模板（UI 与 Mock 共用） |
| `core/validation/InviteTtl.kt` | 邀请码有效期：单位换算（分钟/小时/天/月/年/永久）、10 年上限、「剩 6 天 3 小时」状态（纯 JVM，带单测） |
| `core/net/ApiEnvelope.kt` | 统一响应包 `{code,message,data,requestId}` |
| `core/net/ApiError.kt` | `Business / Http / Network / Unexpected`，均带中文文案 |
| `core/net/ApiResult.kt` | `Success / Failure` + `map()` / `dataOrNull()` |
| `core/net/ApiCall.kt` | `apiCall {}` / `apiCallUnit {}`：异常与业务码收敛 |
| `core/net/AppJson.kt` | 全局 Json 配置（忽略未知字段） |
| `core/net/ConestApi.kt` | 业务接口：me / updateMe / presets / upload-ticket / dorms(+members/term/**leader**) / expenses(list/detail/update/**revoke**/history/verify/summary) / schools |
| `core/net/AuthApi.kt` | 认证接口：email-code / register / login / refresh / logout |
| `core/net/TokenStore.kt` | DataStore 持久化 + 内存 StateFlow |
| `core/net/AuthInterceptor.kt` | 附加 `Authorization: Bearer` |
| `core/net/TokenAuthenticator.kt` | 401 → 刷新 → 重放（限一次），失败清令牌 |
| `core/net/JsonConverterFactory.kt` | kotlinx.serialization 的 Retrofit 转换器 |
| `core/net/NetworkModule.kt` | `authClient` / `apiClient` 两套 OkHttp + Retrofit |
| `core/net/dto/MeDto.kt` | 用户资料（id/email/nickname/avatarUrl/school） |
| `core/net/dto/MeDtos.kt` | PATCH /me 请求、头像预设、上传票据 DTO |
| `core/net/dto/AuthDtos.kt` | 验证码/注册/登录/刷新/会话 DTO |
| `core/net/dto/DormDtos.kt` | 创建/加入宿舍请求、宿舍 DTO（含 `leaderId` / `leaderName` / `role`）、转让宿舍长请求 |
| `core/net/dto/ExpenseDtos.kt` | 账单 DTO：列表/详情（含 `status` / `lastOp` / `category` / `splits`）、新增、编辑、作废、历史 commit、校验、统计 + **P17 还款中心 `RepaymentItemDto` / `RepaymentOverviewDto`（含 `owesText` / `amountText`）** |
| `core/net/dto/TermDtos.kt` | 学期 DTO（含 `id`）+ 增改请求与列表 |
| `core/net/dto/MemberDtos.kt` | 成员与成员列表 DTO |
| `core/net/dto/AuditDtos.kt` | `GET /dorms/current/audit` 事件出参 + 列表 || `core/net/dto/SchoolDtos.kt` | 名单版本 DTO |

### data

| 文件 | 职责 |
| --- | --- |
| `data/mock/MockConestApi.kt` | 同时实现 `ConestApi` + `AuthApi` 的假数据源（含限制与错误码模拟） |
| `data/mock/MockProfileStore.kt` | Mock 用户表 → `filesDir/mock_profiles.json` |
| `data/mock/MockDormStore.kt` | Mock 宿舍表 + 邮箱→宿舍 + `joinedAt` + 多学期 + 邀请码 TTL → `mock_dorms.json` |
| `data/mock/MockDormEventStore.kt` | Mock 审计事件（append-only，供宿舍管理日志与 `/me/removed`）→ `mock_dorm_events.json` |
| `data/mock/MockAvatarSource.kt` | Mock 的稳定网络头像地址（DiceBear），用于验证 Coil 链路 |
| `data/mock/MockExpenseStore.kt` | Mock 账单表 + commit 链（排序/迁移/追加）→ `mock_expenses.json` |
| `data/mock/MockUserIds.kt` | 邮箱 → `u_mock_<hash>` 单一映射（会话/成员/账单共用） |
| `data/realtime/RealtimeClient.kt` | 实时通道接口 + `RealtimeEvent` + 事件类型常量 |
| `data/realtime/MockRealtimeClient.kt` | 每 15s 真的加一个室友并发 `member.joined`（上限 4） |
| `data/realtime/OkHttpRealtimeClient.kt` | 真实 WebSocket：Bearer、ping 30s、退避重连、`?since=` 续传 |
| `data/local/AvatarStore.kt` | 相册图复制到 `filesDir/avatars`，本地 URI ↔ 路径 |
| `data/local/SchoolAssetSource.kt` | 内置名单读取（assets）+ 下载缓存 `filesDir/schools` |
| `data/model/School.kt` | `School` 条目 + `SchoolType`（含 assets 文件名） |
| `data/model/ExpenseCategory.kt` | 账单类别枚举（水 `water_electricity` 等五类，apiValue ↔ 文案） |
| `data/model/SummaryPeriod.kt` | 统计周期枚举（界面顺序 `day/week/month/term/year` ↔ API 值） |
| `data/repository/MeRepository.kt` | 资料读改（含 school）/ 头像预设 / 上传票据 |
| `data/repository/DormRepository.kt` | 当前宿舍 / 创建 / 加入 / 成员列表 / 多学期 / 邀请码 TTL / 转让 / 改名 / 移除 / 审计（2003 → 空态） |
| `data/repository/ExpenseRepository.kt` | 账单列表（分页）/ 详情 / 新增（幂等 + 类别 + 分摊）/ 编辑 / **作废 + 恢复** / 历史 / 校验 / 统计（含 `termId`） |
| `data/repository/SchoolRepository.kt` | 三级读取 + `syncIfNeeded()` 版本比对下载 |
| `data/repository/AuthRepository.kt` | 注册/登录/验证码/登出/启动恢复/会话同步 |
| `data/repository/AppUpdateRepository.kt` | P18：`GET /app/update` → `AppUpdateInfo`（按语言挑说明，`isNewerThan` / `forcesUpdate`） |
| `core/i18n/AppLanguage.kt` | P18：`AppLanguage`（zh-CN / zh-TW / en）+ `AppPrefs`（语言 / 更新通道 / 启动检查，SharedPreferences）+ `wrapWithLanguage()` / `Context.findActivity()` |
| `core/net/dto/AppUpdateDtos.kt` | P18：`/app/update` 与版本条目的 DTO |
| `data/session/SessionState.kt` | `Loading / LoggedOut / LoggedIn(user)` |

### ui

| 文件 | 职责 |
| --- | --- |
| `ui/AppRoot.kt` | 会话 → 页面路由（Splash / 认证 / 主界面） |
| `ui/MainScreen.kt` | 三 Tab 外壳 + 玻璃导航 + 页内页面栈（含 **还款页**，`detailOrigin` 决定详情返回落点）+ **全局渐变底** + 实时连接与事件分发 + 通知 + **指纹轮询（12s，`id:version:status` 变化即静默刷新）+ 回前台/切 tab 同步** + 按 `user.id` 重载 |
| `ui/navigation/MainTab.kt` | 主页 / 账单 / 我的（含图标） |
| `ui/session/SessionViewModel.kt` | 全局会话 + 登出 |
| `ui/auth/AuthScreen.kt` | 登录/注册一页双态、倒计时、密码可见 |
| `ui/auth/AuthViewModel.kt` | 表单状态与提交、验证码冷却 |
| `ui/auth/AuthFormState.kt` | 认证表单状态模型 |
| `ui/home/HomeScreen.kt` | 接口自检卡 + 宿舍卡 + **还款卡（待还合计 + 还款 / 查看订单）** |
| `ui/home/HomeUiState.kt` | `Loading / Ready / Failed` |
| `ui/home/HomeViewModel.kt` | 拉 `GET /me` |
| `ui/repayment/RepaymentScreen.kt` | P17 还款页：概览（我还欠 / 全部还清 + 还款 + 查看订单）+ 等我审核（确认收款 / 驳回）+ 我提交的 + 我该还的 + 选账单弹窗 |
| `ui/repayment/RepaymentViewModel.kt` | 拉 `GET /settlements/mine` + 提交申请 / 确认收款 / 驳回（`busyExpenseId` 只锁当前那笔） |
| `ui/repayment/RepaymentHint.kt` | 还款卡/还款页共用的副标题（只列非零计数） |
| `ui/dorm/DormSetupScreen.kt` | 创建 / 邀请码加入（同屏两卡） |
| `ui/dorm/DormDetailScreen.kt` | 宿舍名（改名）、宿舍长徽标与「管理」弹窗（转让/移除）、邀请码 + 有效期、多学期列表、**管理日志** |
| `ui/dorm/DormUiState.kt` | 宿舍 + 成员 + 多学期 + 审计 + 宿舍长状态（`isLeader`） |
| `ui/dorm/DormViewModel.kt` | 拉宿舍 / 成员 / 学期增删改 / 邀请码 TTL / 改名 / 转让 / 移除 / 审计加载 |
| `ui/school/SchoolTypeScreen.kt` | 选中学 / 大学 |
| `ui/school/SchoolListScreen.kt` | 名单：搜索 + **省份快筛胶囊** + 分组 + 索引条 + 来源提示 + 触发同步 + 加载失败重试 |
| `ui/common/AlphabetIndexBar.kt` | 字母索引条（按下即跳转） |
| `ui/common/StatusCards.kt` | 加载 / 空 / 错误三态的统一卡片（`StatusHintCard` / `StatusErrorCard` / `StatusEmptyCard`） |
| `ui/common/Pieces.kt` | 设计小件：`SectionLabel` / `Pill` / `KeyValueRow` / `SettingsRow`（P8 视觉统一） |
| `ui/common/AvatarBadge.kt` | 圆形头像：**Coil 加载 https 头像**，失败/本地图/无图回退首字母 |
| `ui/common/RemovedNoticeCard.kt` | 「你已被移出 X（时间，操作人）」红色提示卡（宿舍空态用） |
| `ui/common/AppCard.kt` | 统一卡片：`Card` + `AppShapes.CARD_RADIUS_DP`（22dp），全站卡片都走它 |
| `ui/common/RemoteImages.kt` | `RemoteImage`：服务端图片（凭据/收款码）缩略图，自动补绝对地址 + 失败占位 |
| `ui/common/Intents.kt` | P18：`openInBrowser()`（更新下载页 / 项目地址），打不开返回 false 让页面给提示 |
| `ui/common/LanguageSwitcher.kt` | P18.1：登录页 / 设置页共用的语言胶囊 + 语言弹窗 + 通用 `OptionPickerDialog` + `switchLanguage()`（落盘并 recreate） |
| `ui/settings/SettingsScreen.kt` | P18 设置页：基本设置（语言 / 更新通道 / 启动检查 / 手动检查）+ 关于（版本 / **项目地址** / **开发者 Kernix** / 接口地址）+ 单选弹窗；`PROJECT_URL` / `DEVELOPER_NAME` 常量 |
| `ui/update/UpdateViewModel.kt` | P18 更新检查状态机（`UpdateUiState`：`checking` / `info` / `noticeRes` / `dismissed`）+ `check(manual)`；`currentVersionCode` 来自 `BuildConfig` |
| `ui/update/UpdateDialog.kt` | P18 更新弹窗：渐变头（版本 / 通道 / 体积）+ 版本对比 + 可滚动说明（中英按语言取）+ 立即更新 / 稍后；强制更新不出「稍后」且不可关闭 |
| `ui/bills/SettlementSection.kt` | P15/P16：`SettlementCard`（已还/未还/待确认 + 收款码 + 确认/驳回 + 催收，**P17 起确认/驳回只给垫付人**）+ `AttachmentsCard`（凭据增删）+ 三个弹窗（`SettleProofDialog` / `RejectDialog` / `ImagePreviewDialog`，`internal` 供还款页复用） |
| `data/local/OfflineCache.kt` | P16：列表缓存（断网可看）+ 待发队列（记账重放） |
| `ui/theme/Shapes.kt` | 圆角口径：卡片 22 / 控件 14 / 徽标 10 / 全胶囊 / 弹层 28（`AppShapes`） |
| `ui/theme/Backdrop.kt` | `AmbientBackdrop()`：页面底色的竖向渐变 + 左上冷光 + 右下暖光（深色自动压低） |
| `ui/notify/NotificationHelper.kt` | 本地通知三渠道（新账单 / 成员变动 / 系统），点击回 MainActivity |
| `ui/profile/ProfileScreen.kt` | 头像（相册 / **预设头像**）、昵称弹窗、学校入口、退出登录 |
| `ui/profile/ProfileViewModel.kt` | 昵称/头像（含预设）/学校保存与会话同步 |
| `ui/bills/BillsScreen.kt` | 统计卡（日/周/月/学期/学年）+ 账单列表（倒序 / 触底自动翻页 / 类别胶囊 / 「改·作废」徽标 / 空态 / 点击进详情） |
| `ui/bills/BillsUiState.kt` | 列表 + 统计 + 新增/编辑页状态 + `ExpenseDraft`（含类别与分摊） |
| `ui/bills/BillsViewModel.kt` | 列表分页、统计（含学期胶囊）、静默刷新、`bindUser()`、新增/编辑、**导出（全量翻页）**、通知轮询基线 |
| `ui/bills/BillFormat.kt` | `occurredAt` → 设备时区的短格式 |
| `ui/bills/BillExporter.kt` | 零依赖生成 `.xlsx`（ZipOutputStream + inlineStr）、写 `cacheDir/exports`、FileProvider 分享 |
| `ui/bills/ExpenseVisuals.kt` | 类别色点/胶囊、`StateBadge`（改·作废徽标）、`ExpenseOpKind`（按 `op` 后缀归类：含 `admin_revoke` 也算作废） |
| `ui/bills/ExpenseEditorScreen.kt` | 新增 / 编辑账单页：金额 / 币种 / 类别 / 说明 / 付款人 / 分摊（勾选 + 每人应付预览） |
| `ui/bills/ExpenseDetailScreen.kt` | 账单详情：金额卡 + 类别/分摊 + **变更记录时间线**（后台动作带「后台」前缀与原因）+ 链校验 + 编辑/作废 |
| `ui/bills/ExpenseDetailViewModel.kt` | 拉详情/历史 + 本地 `ExpenseChain` 校验 + 作废/恢复 + 实时静默重拉 |
| `ui/theme/Theme.kt` | Miuix 主题：`LightColors` / `DarkColors`（跟随系统深浅色） |
| `ui/theme/Type.kt` | MiSans 字体族 |
| `ui/theme/GlassSupport.kt` | 玻璃着色器运行时探测 + 降级（**勿删**） |
| `ui/theme/Colors.kt` | 整套配色（云灰底 / 夜幕底 + 靛蓝主色）+ 语义色 `ErrorRed` |

## P18 / P18.1 新增的服务端文件

| 文件 | 职责 |
| --- | --- |
| `server/.../store/AppReleaseStore.kt` | 客户端更新版本库（`data/app_releases.json` + `data/apks/<id>.apk`，sha256 / 发布 / 强制 / GitHub 构建记录） |
| `server/.../service/AppReleaseAppService.kt` | 版本 CRUD / 下载地址解析（外链 or 本机 APK）/ 触发构建 |
| `server/.../service/GitHubActionsClient.kt` | JDK `java.net.http` 调 GitHub：`workflow_dispatch` + 最近运行（零第三方依赖） |
| `server/.../service/DataResetService.kt` | 「清空所有数据」：规模预览 + 手打 RESET 后逐个 store `reset()`（不重启） |
| `server/.../http/AppUpdateDtos.kt` | 客户端更新相关 DTO（版本 / 设置 / 构建参数 / 构建运行） |
| 各 store 的 `reset()` | `ProfileStore` / `DormStore` / `ExpenseStore` / `IdempotencyStore` / `DormEventStore` / `AdminAuditStore` / `MailStore.resetRuntime()` / `FileStore` / `AvatarLibraryStore` / `AppReleaseStore` |

## 不存在的目录（避免误判）

- `:app` 里没有 `domain/` 层；但仓库是**三模块**（`:app` / `:shared` / `:server`），见「模块边界」。
- 没有 `androidTest`（设备端 UI 测试）；纯 JVM 用例在 `app/src/test`（见下）。
  CI 在 `.github/workflows/android-release.yml`（P18 起）。

## app/src/test（纯 JVM 单元测试）

| 文件 | 职责 |
| --- | --- |
| `core/validation/ExpenseChainTest.kt` | 版本链：文档 §3.2 三条向量、整链校验、篡改与断链定位、canonical 转义、`revoke` 追加后仍合法 |
| `core/validation/ExpenseValidationTest.kt` | 金额「元↔分」解析/格式化、金额/说明/币种/类别规则、分摊均分守恒、字段中文名、类别枚举对齐 |
| `core/validation/TermValidationTest.kt` | 学期日期解析、区间校验（顺序 / 400 天）、两个学期模板 |
| `core/validation/InviteTtlTest.kt` | 有效期单位换算、10 年上限、永久/已过期/剩余时间文案 |
| `ui/bills/BillExporterTest.kt` | 生成 xlsx 的 zip 部件与表头/行数、金额数字单元格、落盘文件名 |

跑法：`gradlew.bat :app:testDebugUnitTest`（不需要模拟器）。
