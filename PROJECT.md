# PROJECT — CoNest 项目状态

> 层级：入口 / 状态 · 更新：2026-11-28 · 何时改：每完成一期、或阶段/关键事实变化时
> **新会话请先读本文件。** 只在本文件写「当前状态与入口」，细节按需去读其他记忆文件（见文末索引）。

## 一句话

CoNest 是面向大学宿舍的账本 App：Android 客户端（`app/`）+ Kotlin 服务端（`server/`）+ 共享契约（`shared/`）。邮箱登录 → 建/加宿舍（6 位邀请码）→ 宿舍记账（多币种、类别、分摊，**只能改/作废/撤销作废，从不删除**）→ 日/周/月/学期/学年统计，成员与账单变更秒级同步。客户端默认走本地 Mock，改一个开关即切到自建服务端。

## 当前状态（一句话交接）

**P0–P11 完成，已提交并推送（见文末最近提交）。** 客户端默认连自建服务端（`conest.mockApi=false` + `adb reverse`），本机 Docker 在跑 `conest-server`；**管理后台**：`http://localhost:8080/`（浅/深色、8 个页面：概览/宿舍/账单/用户/审计/接口实验室/学校/系统）。服务端 51 条路由、115 项冒烟断言；客户端 37 条单测。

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
| P9 | 账单只改/作废（改·作废徽标 + 变更记录）、分摊与类别、宿舍长权限与转让、省份快筛、学期排到学年前 | ✅ 完成 |
| P9.1 | **撤销作废**（`restore` commit，列表回到「改」）、**宿舍改名 / 移除成员**（群主式管理）、**仓库拆成 `app/` + `server/` + `shared/`**、服务端骨架落地 | ✅ 完成 |
| P10 | 账单导出 Excel、多学期历史、邀请码有效期、宿舍审计日志（服务端只读）、被移除提示页、本地通知、网络头像、服务端 Docker 化 + 管理仪表盘 | ✅ 完成 |
| P11 | 管理后台重设计（Apple HIG + Linear）、8 个只读页面、只读 admin 接口、客户端启用预设头像（预留接口） | ✅ 完成 |
| 测试 | 纯 JVM 单测：版本链 / 金额 / 分摊 / 类别 / 邀请码有效期 / xlsx 导出 / 学期（37 条） | ✅ 完成 |
| — | 下一步待定：接真实设备/局域网部署，或新功能（先问用户） | ⬜ 待定 |

### 最近提交（新会话可用 `git log --oneline` 核对）

| commit | 内容 |
| --- | --- |
| `5383797` | P5 记账 + P6 统计/详情/编辑历史与链校验（含换账号串数据修复） |
| `3d5a2e5` | P7 打磨：三态统一、触底自动加载、回归、性能采样 |
| `015c6c9` | 纯 JVM 单测（ExpenseChain / ExpenseValidation / TermValidation） |
| `cef9f98` | P8 视觉统一（设计小件 + 九屏重排 + 深色复核） |
| `f717e5e` | P9 + P9.1：只改/作废/撤销作废、分摊与类别、宿舍长管理、省份快筛、三模块拆分与服务端骨架（已推送） |
| `7cdc169` | P10：导出 xlsx、多学期、邀请码有效期、审计日志、被移除提示、本地通知、网络头像、Docker + 仪表盘（已推送） |
| `0278679` | P11：管理后台重设计（Apple HIG + Linear）、只读 admin 接口、预设头像（已推送） |

## 关键事实

| 项 | 值 |
| --- | --- |
| 仓库结构 | `app/`（Android）· `server/`（Kotlin/JVM 服务端）· `shared/`（版本链与金额规则）· `docs/` · `tools/` + 根文档 |
| 包名 / 应用名 | `com.kernixdev.conest` / **CoNest** |
| 技术栈 | Kotlin 2.4.21 · AGP 9.5.3 · Gradle 9.9.2 · Compose BOM 2026.11.01 · Miuix 0.9.5-rc02 |
| SDK | compileSdk 37（minor 2）/ **minSdk 26** / targetSdk 37 |
| 网络 | Retrofit 3.0.0 · OkHttp 5.5.1 · kotlinx.serialization 1.13.0 |
| 服务端 | 纯 Kotlin/JVM + JDK `HttpServer`（零三方依赖）· JSON 落盘 `server/data/` · 51 条路由（含只读 admin 接口）· Docker 部署 |
| 管理后台 | `server/src/main/resources/web/`（原生 HTML/CSS/JS，零 CDN）· `http://localhost:8080/` · 浅/深色 + 8 页 · **无鉴权，仅本机/内网** |
| 客户端连服务端 | `gradle.properties`：`conest.mockApi=false` + `conest.apiBaseUrl=http://127.0.0.1:8080/api/v1/`；模拟器/真机需 `adb reverse tcp:8080 tcp:8080`（局域网设备改宿主机 LAN IP） |
| 本机运行态 | Docker Desktop 29.6.2，容器 `conest-server`（`--restart unless-stopped`，volume `conest-data` → `/data`），仪表盘 `http://localhost:8080/` |
| 本地存储 | DataStore 1.3.0（token）· filesDir（Mock 用户/宿舍/账单+commit 链/学期/头像/名单缓存） |
| 仓库 | `https://github.com/Linuxoid-cn/CoNest`（Private，`main`） |
| 构建 | `gradlew.bat :app:assembleDebug` · `:server:run` · `:shared:build`（JAVA_HOME 用 Android Studio 自带 JBR） |
| 单测 | `gradlew.bat :app:testDebugUnitTest`（纯 JVM，37 条，不需要模拟器） |
| 验证设备 | `emulator-5554`（Pixel 10 Pro AVD / API 37）；**软件渲染**，`gfxinfo` 不能代表真机帧率 |
| 版本 | versionName 1.0.0 / versionCode 1 |
| 设备当前状态 | 已连真实服务端，登录 `roomie@conest.local`（密码 `conest123`）；宿舍 `Docker－Do－rm512`（邀请码 86BEWP，1 人，宿舍长 roomie）；1 笔账（¥66 其他 · 分摊 1 人）；已导出过 xlsx |

## 必守约束（用户明确要求）

1. **不擅自增加功能**，新想法先问。
2. 按分期交付，一期可运行、可验证；不提前实现后续阶段。
3. 架构保持简单：`ui / data / 接口层` 分层，不引入 Hilt、多模块；新依赖必须先说明理由并登记 `libs.versions.toml`。
4. 深色模式不做开关，只跟随系统；UI 用 Miuix，不用 Material3。
5. 金额一律整数「分」，时间一律 ISO-8601 带时区，接口前缀 `/api/v1`。
6. 一个用户只能属于一个宿舍；宿舍人数不限。
7. UI 遵循 P8 的视觉规范：优先用 `ui/common` 的 `Pieces` / `StatusCards`，不各写一套（见 [ARCHITECTURE.md](ARCHITECTURE.md) §7）。
8. **账单不能删除**：只能修改、作废、撤销作废；每次动作都追加 commit，历史与版本链一律保留。
9. **所有 commit 存在服务端**：客户端只读版本数据、只提交「账是什么」；服务端负责哈希、链头与 `verify`。
10. **修改/作废/恢复只允许宿舍长**（服务端另有管理权限）；创建者是默认宿舍长，可在宿舍页转让/移除成员/改名（群主式管理）。
11. **不做对账汇总**（本 App 的定位是水电费等日常分摊，不是 AA 结算工具）。

## 下一步候选（等用户拍板，别自己开工）

| 方向 | 需要先定的规则 |
| --- | --- |
| 服务端 WebSocket | 现在 `/realtime` 返 501，客户端靠 45s 轮询兜底通知；要上 WS 就得定帧格式与续传（`docs/api.md` §7） |
| 服务端框架升级 | 现在是 JDK HttpServer；要不要换 Ktor/Spring（需要引依赖、写路由分层） |
| 服务端持久化 | 现在 JSON 文件；要不要上 SQLite/Postgres（要定迁移与备份策略） |
| 服务端鉴权加固 | 仪表盘 `/` 与 `/admin/overview` 无鉴权、token 无吊销；上公网前必须补 |
| 导出增强 | 现在整宿舍全量、上限 500 条；要不要按时间范围/CSV/图片 |
| 跨币种换算 | 汇率来源与更新频率 |
| 选校筛选增强 | 拼音全拼搜索 / 城市二级筛选 |
| 类别自定义 | 允许宿舍自定义类别（当前五类固定） |

## 开工三步

1. 读本文件 → 读 [TODO.md](TODO.md) 确认是否有新任务/新缺陷；确认用户这次要的方向。
2. 涉及接口改动读 [docs/api.md](docs/api.md)（账单版本链再读 [docs/expense-versions.md](docs/expense-versions.md)）。
3. 改代码前看 [ARCHITECTURE.md](ARCHITECTURE.md) 的分层与陷阱；改完跑 `:app:assembleDebug` + `:app:testDebugUnitTest`，UI 改动在 AVD 上截图核对浅色/深色，再更新 [STRUCTURE.md](STRUCTURE.md) 与 [CHANGELOG.md](CHANGELOG.md)。

## 记忆文件索引

| 文件 | 层级 | 什么时候读 | 什么时候改 |
| --- | --- | --- | --- |
| [ARCHITECTURE.md](ARCHITECTURE.md) | 实现 | 动接口层、状态管理、实时通道、名单、账单链、UI 规范 | 分层/数据流/关键实现变化时 |
| [STRUCTURE.md](STRUCTURE.md) | 实现 | 找文件位置、确认目录职责（含 `app/src/test`） | 增删或移动文件时（逐文件对齐） |
| [DECISIONS.md](DECISIONS.md) | 决策 | 想知道「为什么这么设计」、避免推翻已定方案 | 出现新的已定技术/业务决策时 |
| [TODO.md](TODO.md) | 计划 | 接活、排下一期、看已知缺陷与技术债 | 每期开始与结束时 |
| [CHANGELOG.md](CHANGELOG.md) | 历史 | 查某期做了什么、验收结论、对应 commit | 每期完成时追加一段 |
| [docs/api.md](docs/api.md) | 契约 | 改接口前必读 | 接口增删改时 |
| [docs/expense-versions.md](docs/expense-versions.md) | 契约 | 做账单编辑/校验时 | 链规则变化时 |
| [README.md](README.md) | 对外 | — | 能力/技术栈/构建方式变化时 |

## 记忆维护清单（完成一期后逐条过）

1. `PROJECT.md`：阶段表状态、最近提交、关键事实（版本/设备/设备数据状态）是否有变。
2. `TODO.md`：删掉已完成项，补下一期拆解与新发现的缺陷。
3. `CHANGELOG.md`：追加本期的「做了什么 / 怎么验证 / commit」。
4. `STRUCTURE.md`：新增或移动了文件就同步（可用 `git ls-files` 反向核对）。
5. `ARCHITECTURE.md` / `DECISIONS.md`：只在结构或决策真的变了才改，不重复已有内容。
6. `docs/api.md`：接口有增删改必须同步；否则代码与契约会漂移。

> 原则：只写结论、契约与验证方式；**不把聊天记录搬进记忆文件**。
