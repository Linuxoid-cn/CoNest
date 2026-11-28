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

## 工具链

| # | 决策 | 理由 / 影响 |
| --- | --- | --- |
| D23 | `libs.versions.toml` 用无 BOM 的 UTF-8 写入 | PowerShell `Set-Content -Encoding utf8` 加 BOM 会让 Gradle 报 `Unexpected '\ufeff'` |
| D24 | KDoc 里不写 `/*`（例如 `dir/*.json`） | Kotlin 块注释会嵌套，触发 "Unclosed comment" |
| D25 | `expense_chain_ref.py` 作为哈希链的**可执行规范** | 后端与 Kotlin 校验都以它的 `canonical()` 为准，测试向量在 `docs/expense-versions.md` §3.2 |
