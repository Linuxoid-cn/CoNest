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
| D20 | `HomeViewModel`/`DormViewModel` 在 `user.id` 变化时重新拉取 | 它们是 Activity 作用域，换账号不会自动重建（P3 踩过） |
| D21 | `member.joined` 同时刷新宿舍与成员列表 | 只刷列表会导致「N 位成员」不更新（P4 踩过） |
| D22 | 玻璃着色器做运行时探测并降级 | `const float2 kVogel[25]` 在部分驱动 SkSL 编译失败会直接崩进程 |

## 工具链

| # | 决策 | 理由 / 影响 |
| --- | --- | --- |
| D23 | `libs.versions.toml` 用无 BOM 的 UTF-8 写入 | PowerShell `Set-Content -Encoding utf8` 加 BOM 会让 Gradle 报 `Unexpected '\ufeff'` |
| D24 | KDoc 里不写 `/*`（例如 `dir/*.json`） | Kotlin 块注释会嵌套，触发 "Unclosed comment" |
| D25 | `expense_chain_ref.py` 作为哈希链的**可执行规范** | 后端与 Kotlin 校验都以它的 `canonical()` 为准，测试向量在 `docs/expense-versions.md` §3.2 |
