# PROJECT — CoNest 项目状态

> 层级：入口 / 状态 · 更新：2026-11-28 · 何时改：每完成一期、或阶段/关键事实变化时
> **新会话请先读本文件。** 只在本文件写「当前状态与入口」，细节按需去读其他记忆文件（见文末索引）。

## 一句话

CoNest 是面向大学宿舍的账本 App（Android 原生）：邮箱登录 → 建/加宿舍（6 位邀请码）→ 宿舍记账（多币种）→ 日/周/月/年/学期统计，成员与账单变更秒级同步。**当前只有前端 + 接口层，后端未实现（全部走 Mock，可一键切真实后端）。**

## 当前阶段

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| P0 | 工程改造、接口层、Mock 可切换 | ✅ 完成 |
| P1 | 邮箱注册/登录、验证码、token 持久化与自动刷新、登出 | ✅ 完成 |
| P2 | 个人资料：昵称、头像（相册选图 + 本地缓存 + 直传票据） | ✅ 完成 |
| P3 | 宿舍：创建、邀请码加入、宿舍信息页、一人一宿舍 | ✅ 完成 |
| P3.5 | 选校：离线中学/高校名单、分组、索引条、搜索 | ✅ 完成 |
| P3.6 | 学校归个人资料；名单版本比对 + 在线下发落盘 | ✅ 完成 |
| P4 | 成员列表 + 实时通道（Mock 定时器 / 真实 WebSocket） | ✅ 完成 |
| P5 | 记账：新增账单页（金额/币种/说明/付款人）+ 倒序列表 + 分页 + 幂等 | ✅ 完成 |
| P6 | 统计（日/周/月/年/学期）+ 账单详情 + 编辑历史与链校验 + 学期配置 | ✅ 完成 |
| P7 | 打磨：三态统一、触底自动加载、API 37 回归、性能测量 | ✅ 完成 |
| P8 | 视觉统一：设计小件（章节标签/胶囊/设置行）、九个页面重排、深色复核 | ✅ 完成 |
| — | 下一步待定：接真实后端，或新功能（先问用户） | ⬜ 待定 |

## 关键事实

| 项 | 值 |
| --- | --- |
| 包名 / 应用名 | `com.kernixdev.conest` / **CoNest** |
| 技术栈 | Kotlin 2.4.21 · AGP 9.5.3 · Gradle 9.9.2 · Compose BOM 2026.11.01 · Miuix 0.9.5-rc02 |
| SDK | compileSdk 37（minor 2）/ **minSdk 26** / targetSdk 37 |
| 网络 | Retrofit 3.0.0 · OkHttp 5.5.1 · kotlinx.serialization 1.13.0 |
| 本地存储 | DataStore 1.3.0（token）· filesDir（Mock 数据/头像/名单缓存/账单） |
| 仓库 | `https://github.com/Linuxoid-cn/CoNest`（Private，`main`） |
| 构建 | `gradlew.bat :app:assembleDebug`（JAVA_HOME 用 Android Studio 自带 JBR） |
| 验证设备 | `emulator-5554`（Pixel 10 Pro AVD / API 37） |
| 版本 | versionName 1.0.0 / versionCode 1 |

## 必守约束（用户明确要求）

1. **不擅自增加功能**，新想法先问。
2. 按分期交付，一期可运行、可验证；不提前实现后续阶段。
3. 架构保持简单：`ui / data / 接口层` 分层，不引入 Hilt、多模块；新依赖必须先说明理由并登记 `libs.versions.toml`。
4. 深色模式不做开关，只跟随系统；UI 用 Miuix，不用 Material3。
5. 金额一律整数「分」，时间一律 ISO-8601 带时区，接口前缀 `/api/v1`。
6. 一个用户只能属于一个宿舍；宿舍人数不限；暂不做角色/权限。

## 开工三步

1. 读本文件 → 读 [TODO.md](TODO.md) 确认下一期范围。
2. 涉及接口改动读 [docs/api.md](docs/api.md)（账单版本链再读 [docs/expense-versions.md](docs/expense-versions.md)）。
3. 改代码前看 [ARCHITECTURE.md](ARCHITECTURE.md) 的分层与陷阱，改结构后更新 [STRUCTURE.md](STRUCTURE.md)。

## 记忆文件索引

| 文件 | 层级 | 什么时候读 | 什么时候改 |
| --- | --- | --- | --- |
| [ARCHITECTURE.md](ARCHITECTURE.md) | 实现 | 动接口层、状态管理、实时通道、名单、构建环境 | 分层/数据流/关键实现变化时 |
| [STRUCTURE.md](STRUCTURE.md) | 实现 | 找文件位置、确认目录职责 | 增删或移动文件时（逐文件对齐） |
| [DECISIONS.md](DECISIONS.md) | 决策 | 想知道「为什么这么设计」、避免推翻已定方案 | 出现新的已定技术/业务决策时 |
| [TODO.md](TODO.md) | 计划 | 接活、排下一期、看已知缺陷与技术债 | 每期开始与结束时 |
| [CHANGELOG.md](CHANGELOG.md) | 历史 | 查某期做了什么、验收结论、对应 commit | 每期完成时追加一段 |
| [docs/api.md](docs/api.md) | 契约 | 改接口前必读 | 接口增删改时 |
| [docs/expense-versions.md](docs/expense-versions.md) | 契约 | 做账单编辑/校验时 | 链规则变化时 |
| [README.md](README.md) | 对外 | — | 能力/技术栈/构建方式变化时 |

## 记忆维护清单（完成一期后逐条过）

1. `PROJECT.md`：阶段表状态 + 关键事实（版本/设备/仓库）是否有变。
2. `TODO.md`：删掉已完成项，补下一期拆解与新发现的缺陷。
3. `CHANGELOG.md`：追加本期的「做了什么 / 怎么验证 / commit」。
4. `STRUCTURE.md`：新增或移动了文件就同步（可用 `git ls-files` 反向核对）。
5. `ARCHITECTURE.md` / `DECISIONS.md`：只在结构或决策真的变了才改，不重复已有内容。
6. `docs/api.md`：接口有增删改必须同步；否则代码与契约会漂移。

> 原则：只写结论、契约与验证方式；**不把聊天记录搬进记忆文件**。
