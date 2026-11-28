# DECISIONS — 技术决策记录

> 层级：决策 · 更新：2026-11-28 · 何时改：出现新的已定技术/业务决策时

> 只记「已定且会影响后续实现」的决定。想推翻某条前先看理由与影响面。

## 平台与构建

| # | 决策 | 理由 / 影响 |
| --- | --- | --- |
| D1 | Kotlin + Jetpack Compose + **Miuix**，不用 Material3 | 用户指定 HyperOS 设计语言；Miuix AAR 要求 `minCompileSdk=37`，因此 compileSdk 37.2 + AGP 9.5.3 + Kotlin 2.4.21 是当前唯一干净组合 |
| D2 | 在既有工程上改造（不新建） | 保留 MiSans 字体、玻璃卡片、工具链配置；P0 一次性删掉演示业务 |
| D3 | 包名 `com.kernixdev.conest`、应用名 **CoNest** | 用户在 P0 确认；仓库名沿用 CoNest（曾提出 DormHub，用户选择统一 CoNest） |
| D4 | minSdk 26 / targetSdk 37，深色模式只跟随系统 | 用户明确不做主题开关；`miuix-blur` 声明 minSdk 33，用 `tools:overrideLibrary` 兼容并自动降级 |
| D5 | 不引入 Hilt / 多模块 / Navigation 库 | 约束：架构保持简单。依赖集中在 `AppGraph`，路由用 `rememberSaveable` + `BackHandler` |

## 接口层

| # | 决策 | 理由 / 影响 |
| --- | --- | --- |
| D6 | Retrofit 3.0.0 + OkHttp 5.5.1 + kotlinx.serialization 1.13.0 | 用户指定 Retrofit；自写 `JsonConverterFactory` 以免依赖官方转换器版本差异 |
| D7 | 统一响应包 + `apiCall {}` 收敛错误，`message` 直接展示 | UI 不写 try-catch；错误码表见 `docs/api.md` §1.1 |
| D8 | Mock 与真实后端实现**同一接口**，`gradle.properties` 开关切换 | 业务代码零改动；Mock 数据落 `filesDir`，重启仍在 |
| D9 | 金额一律整数「分」+ `currency`；时间 ISO-8601 带时区 | 避免浮点误差；统计不做跨币种换算（未确认汇率） |

## 业务语义

| # | 决策 | 理由 / 影响 |
| --- | --- | --- |
| D10 | 注册/登录 = 邮箱 + 密码 + 邮箱验证码；Mock 验证码固定 `123456` | 用户确认。登录若服务端要求验证码返回 `1010`，页面自动展开验证码框 |
| D11 | 一个用户只能属于一个宿舍；邀请码 6 位大写字母+数字、永久有效；人数不限；不做角色 | 用户确认。服务端拒绝重复加入（`2001`） |
| D12 | 账单**前端可编辑**，每次编辑生成一个 commit，服务端写哈希链，客户端不得提交 hash | 用户 2026-11-28 决定（推翻了原「前端只读」）。哈希链用于取证与断点定位，**不阻止服务器管理员改库**；规范见 `docs/expense-versions.md`，实现排在 P6 |
| D13 | 学期区间由用户自选（第一/第二学期模板 + 自定义起止），按宿舍保存 | 用户确认；统计 `period=term` 使用该区间 |
| D14 | 实时通道用 **WebSocket** | 用户确认（备选 SSE 放弃） |
| D15 | 学校是**个人资料**字段（`MeDto.school`），不是宿舍字段 | 用户 P3.6 决定，从宿舍迁到「我的」；宿舍侧的 `PATCH /dorms/current` 已删除，不留死接口 |
| D16 | 学校名单**内置 + 服务端可下发**：`catalog` 版本比对 → 下载全量 → 落盘，内置兜底 | 用户要求「保留离线名单，写好接口，联网可更新」；离线不影响选校 |

## UI 细节（踩过坑才定的）

| # | 决策 | 理由 / 影响 |
| --- | --- | --- |
| D17 | 索引条用 `awaitEachGesture` 按下即选中，字母用 `weight(1f)` 均分触摸区 | `detectVerticalDragGestures` 单击不回调、位置映射会错位 |
| D18 | 相册图先复制到 `filesDir/avatars` 再回填 `avatarUrl` | Photo Picker 的 `content://` 只有临时权限，重启会失效 |
| D19 | Mock 阶段头像存本地 `file://`，网络头像暂不加载 | 需要图片库（Coil 等）才能显示 https 头像，留到 P7 或后端上线前再引入 |
| D20 | 换账号后的数据重载由 `LaunchedEffect(user.id)` **无条件**触发（P5 修正） | ViewModel 是 Activity 作用域；退出登录会让 `MainScreen` 离开组合、`remember` 清空，原先「id 变了才刷」的守卫在重新登录那一帧失效（P5 实测首页/宿舍/账单仍显示旧账号）。账单另用 `bindUser(userId)` 换账号先清空再拉 |
| D21 | `member.joined` 同时刷新宿舍与成员列表 | 只刷列表会导致「N 位成员」不更新（P4 踩过） |
| D22 | 玻璃着色器做运行时探测并降级 | `const float2 kVogel[25]` 在部分驱动 SkSL 编译失败会直接崩进程 |
| D26 | 账单金额在界面是「元」字符串，提交前才转整数「分」；规则放 `ExpenseValidation` 由 UI 与 Mock 共用 | 避免浮点误差，也避免前后端校验漂移；输入框限制「9 位整数 + 2 位小数」，多位小数直接截断不四舍五入 |
| D27 | 账单列表分页用手动「加载更多」，不做触底自动加载 | P5 先把行为做可预期（用户点了才加载、可解释）；自动化留到 P7 |
| D28 | Mock 新增账单写入与规范一致的创世 commit `headHash`（canonical JSON + SHA-256） | P6 的编辑链与本地校验要复用同一套 canonical 规则；Mock 先对齐 `tools/expense_chain_ref.py` 的测试向量，避免「Mock 能跑、P6 校验全断」 |
| D29 | 版本链的 canonical/hash/校验统一放 `core/validation/ExpenseChain`，Mock 写入、`/verify`、客户端本地校验共用 | 三处各写一遍必然漂移；P6 用文档 §3.2 三条向量 + 篡改用例验证过同一函数 |
| D30 | 本地链校验只作提示、不阻断查看；历史按单页 100 版拉取 | 校验失败可能是服务端被改，也可能是客户端实现 bug，按 `docs/expense-versions.md` §5.2 只提示；超过 100 版的部分暂不校验（记在 TODO） |
| D31 | 清空账单说明用空字符串表达（不是 `null`） | `kotlinx.serialization` 无法在同一 DTO 区分「缺省」与「显式 null」；空串 trim 后等价于空说明，已在 `docs/api.md` §6.4 注明 |
| D32 | 学期未配置时 `GET /dorms/current/term` 返回空串字段而不是 `data: null` | 客户端 `apiCall` 把 `data: null` 当异常；空串让「没配过」是一个正常状态，界面直接引导设置 |
| D33 | 加载 / 空 / 错误三态收敛成 `ui/common/StatusCards` 三个组件 | 四处各写一套导致文案与留白不一致；现在页面只说「说什么、要不要按钮」 |
| D34 | 账单列表翻页由滚动位置（距底 600px）触发，监听写在 `snapshotFlow` 里 | 手动「加载更多」多点一次；把 `scrollState.value` 读进组合会让整页按像素重组，列表越长越卡 |
| D35 | 性能以 `dumpsys gfxinfo` 采样，且承认 AVD 是软件渲染 | 本机 AVD `ro.hardware.egl=emulation`，宿舍详情（无列表）已 ~101ms/帧，无法代表真机；只用来判断「有没有数量级恶化」，真机结论另测（TODO） |
| D36 | 单元测试只用 JUnit 4 + 纯 JVM（不引 Robolectric、不建 androidTest） | 目前值得锁的只有纯逻辑（版本链 canonical/hash、金额换算、学期区间），它们不碰 Android API；引 Robolectric 会显著拖慢构建，设备端 UI 测试留到有 CI 时再说 |
| D37 | 视觉规范收敛为「4 个设计小件 + 一套字号/间距」而不是每页自由发挥 | 用户要求整体美化；章节标签、状态胶囊、键值行、设置行在四处重复且粗细不一。只用 Miuix 现有组件与主题色，不引图片/动效依赖，深色只跟随系统 |

## P9（账单只改/作废、分摊、宿舍长）

| # | 决策 | 理由 / 影响 |
| --- | --- | --- |
| D38 | 账单**只作废不删除**，没有物理删除接口；作废 = 追加 `op = revoke` 的 commit | 用户明确要求「账单不能做删除，只能修改或者作废」。删历史会破坏版本链取证；作废走新 commit，链仍然连续可校验（单测 `revoke commit keeps the chain valid`） |
| D39 | 作废后**不提供恢复**，要更正就新记一笔 | 恢复会引入 `revoke → restore → revoke` 的往复，链语义变复杂且容易出现「统计里出现过又消失」的怪状态；当前选择最简单可解释的方案（若要恢复，需单独设计 `restore` commit） |
| D40 | 已作废的账**不计入统计**，但列表与详情照常显示（置灰 + 「作废」徽标） | 用户要的是「作废」而不是「消失」；统计排除才能让合计对得上当期真实支出 |
| D41 | 类别（`category`）与分摊（`splitMemberIds`）**不并入 snapshot**，只记在 `change.fields` | 并入 snapshot 会让已有 commit 的 canonical 变化、整链校验全断，需要一次链版本迁移。这两项属于「展示/分摊说明」，先保住金额四要素 + 付款人的强完整性（`docs/expense-versions.md` §2.2 明确写下了这个取舍） |
| D42 | 分摊**只做均分**（余数从前往后各 +1 分），不做自定义金额 | 用户场景是水电费这类日常平摊；自定义金额会引出「合计校验、部分人免摊、修改后重算」一串规则，先按用户原话「勾选多少人」实现 |
| D43 | 修改/作废**只允许宿舍长**；创建者默认宿舍长，可转让（`POST /dorms/current/leader`） | 用户明确要求「编辑权限只有宿舍长和服务器能够编辑」「宿舍长可以转让，默认创建宿舍的是宿舍长」。普通成员仍可新增账单（记自己付的钱），只是不能改别人的 |
| D44 | 宿舍长迁移规则：老数据 `leaderEmail` 为空时取「第一位成员」 | P9 之前没有记录创建者，只能取最早加入的人；这条推断可能不准，已在 TODO 记为技术债，用户可用转让修正 |
| D45 | 统计周期胶囊顺序改为 日 / 周 / 月 / **学期 / 学年**，「年」改称「学年」 | 用户要求「学期应该在学年前面，而不是在学年后面，把年改成学年」。`apiValue` 仍是 `term` / `year`，只改展示顺序与文案 |
| D46 | 选校页省份筛选用**一排小圆角胶囊（可横滑）**，不加弹出式省选择器 | 用户要求「搜索栏下方直接添加小圆角框里面有省份，像 12306 那样」；横滑胶囊不占垂直空间，也不打断现有的搜索 + 字母索引交互 |
| D47 | 类别/作废/分摊的徽标与色点收敛到 `ui/bills/ExpenseVisuals.kt` | 列表与详情都要显示同一套语义（改 / 作废 / 类别色），避免两处各写一套圆角与配色 |

## P9.1（撤销作废、宿舍管理、模块拆分）

| # | 决策 | 理由 / 影响 |
| --- | --- | --- |
| D48 | 作废**可以撤销**，撤销走 `op = restore` 的新 commit（不是删掉作废那一版） | 用户要求「作废可以恢复」；删 commit 会破坏链，追加一版既满足恢复又保留完整审计痕迹（变更记录里作废/恢复各一行） |
| D49 | 恢复后列表徽标显示「改」而不是「已恢复」 | 用户明确要求「撤销作废过后在界面显示改」；`historyCount > 1 && status == active` 正好就是「改过」的语义，不需要额外状态 |
| D50 | 宿舍管理按「群主」模型：宿舍长可改名、转让、移除成员；不能移除自己 | 用户要求「宿舍名可以修改，作为宿舍长可以移除成员和转让」。移除自己会让宿舍失去管理员，必须先转让（服务端返回 `1001`） |
| D51 | 被移除成员的历史账单/commit 不动 | 账单是宿舍的共同账本，移除成员不代表抹掉他付过的钱；统计口径也因此保持稳定 |
| D52 | 仓库拆成 `:app` / `:shared` / `:server`，共享模块保留原包名 | 用户要求「客户端和服务端工作目录分割」。包名不变让客户端 import 零改动；`:shared` 只放纯 Kotlin 契约，避免 Android 依赖渗进服务端 |
| D53 | 服务端本期用 JDK `HttpServer`，不引 Ktor/Spring | 先把契约与数据流跑通；零依赖让离线构建、`gradlew :server:run` 都能直接工作。要换框架时只改 `server/http` + `Main`，业务层不动 |
| D54 | 服务端数据先用 JSON 文件（`server/data/`），不入库 | 与 Mock 阶段一致，便于对照排查；正式接用户前再上数据库（记在 TODO） |
| D55 | `shared` 只放「契约值」，中文文案留在客户端 | `ExpenseCategory` 需要 `R.string`，放进 `:shared` 会把 Android 依赖带进服务端；用单测保证枚举与 `ExpenseValidation.categories` 一致 |

## P10（导出、多学期、审计、通知、Docker）

| # | 决策 | 理由 / 影响 |
| --- | --- | --- |
| D56 | Excel 导出**零依赖手写 XLSX**（`ZipOutputStream` + `inlineStr`） | Apache POI 太重（数十 MB、方法数爆炸），导出只是「九列表格」，手写 5 个 zip 部件足够；金额写成数字单元格，中文用 `inlineStr` 避开 sharedStrings |
| D57 | 「改」徽标改**紫色底色**（`EditPurple` + 12% 容器），与「作废」的红、创建的蓝形成三色语义 | 用户要求「改的提示弄得像作废一样有背景框」；紫 ≠ 红（错误/危险）也不抢主色，视觉层级合适 |
| D58 | 学期改成**多份列表**（`/dorms/current/terms`），旧 `/term` 保留兼容 | 用户要「多学期历史」；旧接口继续可用避免老客户端 403/404，同时避免一次性改坏 P6 的统计路径 |
| D59 | 邀请码有效期由宿舍长设，加入时过期返回 **`2004`（HTTP 410）** | 「验证码可以自行设置刷新有效期…和永久」按**邀请码**实现（邮箱验证码是服务端策略，不该交给用户）；410 Gone 语义最贴「曾经有效、现在过期」 |
| D60 | 审计日志**只在服务端写**，客户端只有读接口 | 用户要求「上传至服务端 客户端不可更改」；`DormEventStore` 只暴露 `append()`，没有 update/delete 路由，客户端界面无编辑入口 |
| D61 | 通知用**本地通知 + 45s 轮询兜底**，不接 FCM | 服务端 WS 还没实现；轮询能让「连真实服务端」时也能收到「新账单」，零外部依赖、无需 Google 服务；FCM 等 WS 通了再说 |
| D62 | 网络头像用 **Coil 3**（`coil-compose` + `coil-network-okhttp`） | 之前 `AvatarBadge` 只解码 `file://`；官方 Coil 与 Compose 集成最好，失败自动回退首字母，不会阻塞列表 |
| D63 | 服务端 Docker 用**多阶段 + context 仓库根**（`docker build -f server/Dockerfile .`） | 镜像构建需要 `settings.gradle.kts` / `gradle/` / `shared/` / `app/src/main/assets`，上下文不能是 `server/`；compose 里写 `context: ..` |
| D64 | 管理仪表盘**无鉴权**、只标「仅本机/内网」 | 它是排查工具（计数、审计、路由表）；真要暴露公网必须加网关鉴权，已写进 README 与 TODO |
| D65 | 客户端联调默认改为连本机 Docker 服务端（`mockApi=false`），模拟器用 `adb reverse tcp:8080 tcp:8080` + `127.0.0.1` | `10.0.2.2` 在 Docker Desktop 转发端口上会 connect timeout（实测），`adb reverse` 更稳；真机同局域网时改宿主机 LAN IP 即可 |
| D66 | `ApiCall` 改为**优先解析错误响应体里的业务码**，再退回 HTTP 状态 | 服务端按契约用 4xx/410 + `{code}`；不解析业务码的话 `2003`（没有宿舍）会被当成错误态、`3005` 权限提示也会丢，联调实测踩到 |
| D67 | Mock 实时通道造示例账单**最多 3 笔** | 之前每 30s 造一笔会无限增长、把演示数据刷爆；限制后仍够验证「别人记账 → 通知」 |

## P11（管理后台重设计）

| # | 决策 | 理由 / 影响 |
| --- | --- | --- |
| D68 | 后台用**原生 HTML/CSS/JS + 设计 token**，不引 Tailwind/Bootstrap/组件库 | 服务端零三方依赖是既定约束；一套 CSS 变量就能覆盖浅/深色、间距、圆角、字号，且页面只有 4 个静态文件（约 100 KB），比引入 UI 框架更可控 |
| D69 | 视觉遵循 **Apple HIG（排版/留白/质感）+ Linear（布局/信息密度）**：白/灰为主、蓝色仅主操作、红色仅危险、绿色仅健康；卡片 12px、控件 8–10px、1px 细边框、阴影只给浮层 | 用户明确要求「不要 Bootstrap 模板感」；克制的色彩与阴影是「高级感」的主要来源，渐变/大圆角/重阴影一律不用 |
| D70 | 管理接口全部**只读**（`/api/v1/admin/*`），不增加任何业务写操作 | 用户要求「不要擅自改变业务逻辑或自行增加业务功能」；后台只做观察（列表、审计、路由、存储），写操作仍然只在客户端 + 现有业务接口 |
| D71 | 后台的「接口实验室」把**客户端预留/未用接口**显式标出来（`avatars/presets`、`files/upload-ticket` = `stub`，`realtime` = `not_implemented`） | 用户要求「读取客户端原来预留的接口，添加对应的功能」；先把「哪些预留了、现在什么状态」变成可见清单，避免以后又忘掉 |
| D72 | 客户端把 `GET /avatars/presets` 真正用起来（我的 → 预设头像） | 该接口 P2 就打通但一直没界面；现在作为「不从相册选图」的第二入口，网络图由 Coil 加载，失败回退首字母 |
| D73 | 后台静态资源打进 jar（`server/src/main/resources/web/`），用相对路径引用 | Docker 镜像单文件部署，不需要额外挂载静态目录；`AdminService.asset()` 只允许平铺文件名，避免目录穿越 |
| D74 | `overview.series` 由服务端算（近 14 天、按设备时区切日、作废只计笔数不计金额） | 前端不重复实现时区/作废规则，保证与 `expenses/summary` 口径一致；前端只负责画柱 |
| D75 | 不把仪表盘做成 SPA 框架（无虚拟 DOM、无构建） | 8 个页面 + 表格 + 时间线用原生 JS 足够，刷新即最新；真正需要复杂交互时再考虑拆分（`app.js` 已到 1150 行，记在 TODO） |

## 工具链

| # | 决策 | 理由 / 影响 |
| --- | --- | --- |
| D23 | `libs.versions.toml` 用无 BOM 的 UTF-8 写入 | PowerShell `Set-Content -Encoding utf8` 加 BOM 会让 Gradle 报 `Unexpected '\ufeff'` |
| D24 | KDoc 里不写 `/*`（例如 `dir/*.json`） | Kotlin 块注释会嵌套，触发 "Unclosed comment" |
| D25 | `expense_chain_ref.py` 作为哈希链的**可执行规范** | 后端与 Kotlin 校验都以它的 `canonical()` 为准，测试向量在 `docs/expense-versions.md` §3.2 |
