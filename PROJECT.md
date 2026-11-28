# PROJECT — CoNest 项目状态

> **新会话请先读本文件。** 只在本文件写「当前状态与入口」，细节按需去读其他记忆文件（见文末索引）。
> 最后更新：2026-11-28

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
| **P5** | **记账：新增账单页 + 账单列表（倒序、时区）** | ⬜ 下一步 |
| P6 | 统计（日/周/月/年/学期）+ 账单详情 + 编辑历史 | ⬜ 未开始 |
| P7 | 打磨：空态/错误态/弱网、API 37 回归、性能 | ⬜ 未开始 |

## 关键事实

| 项 | 值 |
| --- | --- |
| 包名 / 应用名 | `com.kernixdev.conest` / **CoNest** |
| 技术栈 | Kotlin 2.4.21 · AGP 9.5.3 · Gradle 9.9.2 · Compose BOM 2026.11.01 · Miuix 0.9.5-rc02 |
| SDK | compileSdk 37（minor 2）/ **minSdk 26** / targetSdk 37 |
| 网络 | Retrofit 3.0.0 · OkHttp 5.5.1 · kotlinx.serialization 1.13.0 |
| 本地存储 | DataStore 1.3.0（token）· filesDir（Mock 数据/头像/名单缓存） |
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

| 文件 | 什么时候读 |
| --- | --- |
| [ARCHITECTURE.md](ARCHITECTURE.md) | 动接口层、状态管理、实时通道、名单、构建环境 |
| [STRUCTURE.md](STRUCTURE.md) | 找文件位置、确认目录职责 |
| [DECISIONS.md](DECISIONS.md) | 想知道「为什么这么设计」、避免推翻已定方案 |
| [TODO.md](TODO.md) | 接活、排下一期、看已知缺陷与技术债 |
| [CHANGELOG.md](CHANGELOG.md) | 查某期做了什么、验收结论、对应的 commit |
| [README.md](README.md) | 对外介绍（GitHub 首页），与记忆文件不重复 |
| [HANDOFF.md](HANDOFF.md) | 旧交接文档，仅保留迁移说明 |
