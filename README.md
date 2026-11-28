# CoNest

面向大学宿舍的账本 App（Android 原生）：邮箱登录 → 建/加宿舍（6 位邀请码）→ 宿舍记账（多币种）→ 日/周/月/年/学期统计，成员与账单变更秒级同步。

- 包名 `com.kernixdev.conest` ／ 应用名 **CoNest**
- 技术栈 Kotlin + Jetpack Compose + [Miuix](https://github.com/compose-miuix-ui/miuix)（HyperOS 设计语言，不用 Material3）
- 只做前端 + 接口层：后端未实现，全部走本地 Mock，改一个开关即切真实后端

## 现在能做什么

| 能力 | 状态 |
| --- | --- |
| 邮箱注册 / 登录（验证码 + 60s 倒计时）、token 持久化与 401 自动刷新、登出 | ✅ P1 |
| 个人资料：昵称、头像（相册选图 + 本地缓存 + 直传票据） | ✅ P2 |
| 宿舍：创建（6 位邀请码）、邀请码加入、一人一宿舍、信息页 | ✅ P3 |
| 选校：内置 25 862 所中学 + 3 308 所高校，分组/索引/搜索，名单可在线更新 | ✅ P3.5 / P3.6 |
| 成员列表 + 实时同步（Mock 定时器 / 真实 WebSocket） | ✅ P4 |
| 记账：新增（金额/币种/说明/付款人）、倒序列表、分页、幂等提交 | ✅ P5 |
| 统计（日/周/月/年/学期）、账单详情、编辑（乐观锁）、版本历史与哈希链校验、学期配置 | ✅ P6 |
| 打磨：三态统一、触底自动加载、API 37 回归、性能测量 | ✅ P7 |

## 技术栈

| 项 | 版本 |
| --- | --- |
| Kotlin / AGP / Gradle | 2.4.21 / 9.5.3 / 9.9.2 |
| compileSdk / minSdk / targetSdk | 37.2 / 26 / 37 |
| Compose BOM / Miuix | 2026.11.01 / 0.9.5-rc02 |
| Retrofit / OkHttp / kotlinx.serialization | 3.0.0 / 5.5.1 / 1.13.0 |
| DataStore | 1.3.0 |

依赖与插件版本统一在 `gradle/libs.versions.toml`。

## 快速开始

```powershell
$env:JAVA_HOME = "C:\Users\Kernix\AppData\Local\android-toolchain\android-studio\jbr"
.\gradlew.bat :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
# 纯 JVM 单测（版本链向量 / 金额 / 学期），不需要模拟器
.\gradlew.bat :app:testDebugUnitTest
```

Mock 与真实后端切换（`gradle.properties`）：

```properties
conest.mockApi=true                                  # true = 本地 Mock（离线可跑）
conest.apiBaseUrl=https://api.example.com/api/v1/    # 必须 / 结尾
```

Mock 约定：验证码固定 `123456`，任意合法邮箱可登录，`error@conest.local` 复现「邮箱或密码错误」。

## 文档导航

| 文件 | 内容 |
| --- | --- |
| [`PROJECT.md`](PROJECT.md) | **项目状态与入口**（新会话先读这个） |
| [`ARCHITECTURE.md`](ARCHITECTURE.md) | 分层、接口层、令牌、实时、名单、构建陷阱 |
| [`STRUCTURE.md`](STRUCTURE.md) | 文件结构与每个文件的职责 |
| [`DECISIONS.md`](DECISIONS.md) | 技术决策记录（含已拍板的业务规则） |
| [`TODO.md`](TODO.md) | 待办、已知缺陷、技术债 |
| [`CHANGELOG.md`](CHANGELOG.md) | 各期变更与验收记录 |
| [`docs/api.md`](docs/api.md) | v1 接口契约（响应包/错误码/认证/宿舍/学期/账单/WS/学校） |
| [`docs/expense-versions.md`](docs/expense-versions.md) | 账单 commit 与哈希链规范 |

## 字体

MiSans（小米官方免费字体）已子集化到 GB2312 常用字 + ASCII，单字重约 1.6 MB，位于 `app/src/main/res/font/`。
许可：MiSans 字体知识产权许可协议（https://hyperos.mi.com/font/ ）。
