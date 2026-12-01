# CoNest

<p align="center">
  <a href="README.md"><b>简体中文</b></a> ·
  <a href="README.en.md">English</a> ·
  <a href="docs/release-notes/1.1.1.md">更新说明 / Release notes</a> ·
  <a href="#客户端更新更新通道p18">客户端更新</a>
</p>

面向大学宿舍的账本 App：邮箱登录 → 建/加宿舍（6 位邀请码）→ 宿舍记账（多币种、类别、分摊，**只能改/作废不能删**）→ 日/周/月/学期/学年统计，成员与账单变更秒级同步。

> **English**: CoNest is a dorm-expense ledger for university students: email sign-in → create/join a dorm with a 6-digit invite code → log bills (multi-currency, categories, splits, **edit/void only — never delete**) → day/week/month/term/year statistics, with near real-time sync between roommates. Full English overview: **[README.en.md](README.en.md)**.

## 截图

**客户端（Android Studio · Kotlin + Compose + Miuix）**

![CoNest 客户端源码与 Compose 界面在 Android Studio 中的样子](docs/images/android-studio.png)

**服务端管理后台（Docker 容器 · `http://localhost:8080/`）**

![CoNest 服务端管理后台概览：KPI 卡片、近 14 天记账柱状图、最近审计与系统信息](docs/images/docker-admin.png)

仓库现在是**客户端 + 服务端 + 共享契约**三模块：

```
APP/
├── app/                    # Android 客户端（Kotlin + Jetpack Compose + Miuix）
├── server/                 # 服务端（Kotlin/JVM，JDK HttpServer，零三方依赖）
├── shared/                 # 共享契约：版本链哈希、金额/类别/分摊规则（纯 Kotlin）
├── docs/                   # 接口契约与版本链规范
├── tools/                  # 名单生成、哈希链参考实现
├── ARCHITECTURE.md         # 分层与实现要点
├── DECISIONS.md            # 技术/业务决策记录
├── PROJECT.md              # 项目状态与入口（新会话先读这个）
├── STRUCTURE.md            # 文件结构与职责
├── TODO.md                 # 待办、缺陷、技术债
├── CHANGELOG.md            # 各期变更与验收
├── README.md
└── .gitignore
```

- 包名 `com.kernixdev.conest` ／ 应用名 **CoNest**
- 客户端 Kotlin + Jetpack Compose + [Miuix](https://github.com/compose-miuix-ui/miuix)（HyperOS 设计语言，不用 Material3）
- 客户端默认走本地 Mock（离线可跑），`conest.mockApi=false` 即切到 `:server`

## 现在能做什么

| 能力 | 状态 |
| --- | --- |
| 邮箱注册 / 登录（验证码 + 60s 倒计时）、token 持久化与 401 自动刷新、登出 | ✅ P1 |
| 个人资料：昵称、头像（相册选图 + 本地缓存 + 直传票据） | ✅ P2 |
| 宿舍：创建（6 位邀请码）、邀请码加入、一人一宿舍、信息页 | ✅ P3 |
| 选校：内置 25 862 所中学 + 3 308 所高校，分组/索引/搜索 + **省份快筛**，名单可在线更新 | ✅ P3.5 / P3.6 / P9 |
| 成员列表 + 实时同步（Mock 定时器 / 真实 WebSocket） | ✅ P4 |
| 记账：新增（金额/币种/类别/说明/付款人/分摊）、倒序列表、分页、幂等提交 | ✅ P5 / P9 |
| 统计（日/周/月/**学期/学年**）、账单详情、编辑（乐观锁）、版本历史与哈希链校验、学期配置 | ✅ P6 / P9 |
| **只改/作废/撤销作废**（列表「改 · 作废」徽标 + 变更记录时间线，不删任何 commit） | ✅ P9 |
| **宿舍长**：改名、管理模式（转让 / 移除成员）、只有宿舍长能改/作废账单 | ✅ P9 |
| 打磨 / 视觉统一（三态、触底加载、设计小件、深色复核） | ✅ P7 / P8 |
| 服务端：认证、宿舍、账单（版本链 + 作废/恢复）、统计、学校名单 | ✅ P9（JDK HttpServer） |
| **多学期**（学期 CRUD + 统计按学期查）、**邀请码有效期**（分钟/小时/天/月/年/永久） | ✅ P10 |
| **宿舍审计日志**（服务端 append-only，客户端只读）、被移除成员提示页 | ✅ P10 |
| **账单导出 Excel**（`.xlsx`，零依赖手写）、**本地通知**（新账单/室友变动，含轮询兜底） | ✅ P10 |
| **网络头像**（Coil 3）、「改」徽标改紫色底 | ✅ P10 |
| **Docker 化 + 管理仪表盘**（`http://localhost:8080/`，41 条路由、计数与审计） | ✅ P10 |
| **管理后台账号密码登录**（超管 `CoNest` 密码每次启动重生成、不落盘）+ 账号管理 + 默认头像下发 + Web 终端 | ✅ P15–P17 |
| **还款 = 成员提交申请 → 垫付人审核**：主页还款卡（还款 / 查看订单）+ 还款页 + `GET /settlements/mine` | ✅ P17 |
| **多语言（简体中文 / 繁體中文 / English）**：登录页右上角就能切，设置页里也能切，界面即时生效，不用重启 App | ✅ P18 / P18.1 |
| **客户端更新通道**：启动自动查更新 + 好看的新版弹窗（可强制更新）+ 后台「客户端更新」页（上传 APK / 外链 / 一键 GitHub 构建） | ✅ P18 |
| **设置页 + 关于**：基本设置（语言 / 更新通道 / 启动检查）与关于（版本 / 项目地址 / 开发者 Kernix） | ✅ P18 |
| **GitHub Actions 自动出包**：推 tag 或手动触发，**可现场改版本号 / 包名 / 应用名 / 图标**，构建 APK 并挂到 Release | ✅ P18 / P18.1 |
| **后台「清空所有数据」**：侧栏最下面一键把服务端重置成刚部署的样子（手打 `RESET` 确认，保留后台账号与邮件配置） | ✅ P18.1 |

## 界面截图

### 客户端（Android · Kotlin + Compose + Miuix）

| 登录 / 验证码 | 主页 | 账单 |
| --- | --- | --- |
| ![客户端登录页：邮箱验证码登录](docs/screenshots/app-login.png) | ![客户端主页：宿舍卡、还款卡、关于](docs/screenshots/app-home.png) | ![账单总览：筛选与统计](docs/screenshots/app-bills.png) |

| 记一笔 | 宿舍详情 | 创建 / 加入宿舍 |
| --- | --- | --- |
| ![新建账单：金额、类别、分摊](docs/screenshots/app-bill-new.png) | ![宿舍详情：成员、邀请码、学期](docs/screenshots/app-dorm.png) | ![创建或加入宿舍](docs/screenshots/app-dorm-setup.png) |

| 我的 | 收款码 | 导出表格 |
| --- | --- | --- |
| ![我的页：资料、设置入口](docs/screenshots/app-profile.png) | ![保存收款码](docs/screenshots/app-payment-qr.png) | ![导出账单 Excel](docs/screenshots/app-export.png) |

### 管理后台（服务端 · 原生 HTML/CSS/JS，零 CDN）

| 登录 | 概览 | 宿舍与用户 |
| --- | --- | --- |
| ![后台登录](docs/screenshots/admin-login.png) | ![概览：KPI / 近 14 天 / 审计](docs/screenshots/admin-overview.png) | ![宿舍与用户](docs/screenshots/admin-members.png) |

| 单个用户管理 | 账单审计 | 宿舍审计 |
| --- | --- | --- |
| ![用户详情：改资料 / 重置密码 / 调整宿舍](docs/screenshots/admin-user-detail.png) | ![账单审计：按宿舍分组 + commits](docs/screenshots/admin-ledger.png) | ![宿舍审计时间线](docs/screenshots/admin-dorm-audit.png) |

| 学校名单 | 邮箱系统 | 默认头像下发 |
| --- | --- | --- |
| ![学校名单：高校 / 中学逐条 + 搜索](docs/screenshots/admin-schools.png) | ![邮箱系统：SMTP / 模板 / 验证码日志](docs/screenshots/admin-mail.png) | ![默认头像上传与下发](docs/screenshots/admin-avatars.png) |

| 账号管理 | 接口实验室 | 系统状态 |
| --- | --- | --- |
| ![后台账号管理](docs/screenshots/admin-accounts.png) | ![接口实验室：85+ 条路由带用途说明](docs/screenshots/admin-endpoints.png) | ![系统状态：运行环境与数据文件](docs/screenshots/admin-system.png) |

| Web 终端（容器内 shell） | 部署日志 | 项目总览（IDE） |
| --- | --- | --- |
| ![后台 Web 终端](docs/screenshots/admin-terminal.png) | ![服务器 Docker 运行日志](docs/screenshots/server-docker-logs.png) | ![Android Studio 里的项目结构](docs/screenshots/overview.png) |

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
$env:JAVA_HOME = "$env:LOCALAPPDATA\android-toolchain\android-studio\jbr"

# 客户端
.\gradlew.bat :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk

# 纯 JVM 单测（版本链向量 / 金额 / 分摊 / 学期），不需要模拟器
.\gradlew.bat :app:testDebugUnitTest

# 共享契约模块
.\gradlew.bat :shared:build

# 服务端（默认 127.0.0.1:8080，数据落 server/data/）
.\gradlew.bat :server:run
```

Mock 与真实后端切换（**地址只有一个来源**，详见 [docs/server-address.md](docs/server-address.md)）：

```properties
# 1) 本机私有：local.properties（已 git 忽略）—— 换服务器只改这一行
conest.apiBaseUrl=http://192.168.1.20:8080/api/v1/   # 末尾少写 "/" 会自动补
conest.mockApi=false

# 2) 入库的出厂默认值：gradle.properties（上面的文件没写时才用它）
conest.apiBaseUrl=http://127.0.0.1:8080/api/v1/
```

Mock 约定：验证码固定 `123456`，任意合法邮箱可登录，`error@conest.local` 复现「邮箱或密码错误」。
服务端的接口、数据目录与冒烟记录见 [`server/README.md`](server/README.md)。

## 部署服务端（Docker）

完整步骤、备份/恢复、升级与排障见 **[docs/server-deploy.md](docs/server-deploy.md)**，最短路径：

```bash
cd server
docker compose up -d --build     # 首次构建约 3–5 分钟（容器内跑 gradle）
docker compose ps                # 等到 (healthy)
# 管理后台：http://localhost:8080/  初始超管 CoNest，密码看启动日志：
docker logs conest-server 2>&1 | grep -A5 初始超级管理员
docker compose down              # 数据在 volume conest-data，不会丢
```

- 镜像也可手工构建：`docker build -f server/Dockerfile -t conest-server .`（**构建上下文必须是仓库根**）。
- 服务端监听 `0.0.0.0:8080`，数据目录容器内 `/data`（命名卷 `conest-data`），健康检查打公开接口 `GET /api/v1/health`。
- **初始超管 `CoNest` 的密码每次启动重新生成，只打印在容器日志里**（不落盘、删不掉、改不了密码）；
  忘了就 `docker restart conest-server` 看新的一行。要密码稳定的常驻账号，登录后在「账号管理」新建。
- 后台 `/` 与 `/api/v1/admin/**` 需要账号密码登录（8 小时内存会话 + HttpOnly cookie）；
  `server/.env` 的 `CONEST_ADMIN_TOKEN` 是运维旁路（请求头 `X-Admin-Token`），建议只留在服务器本地。
- 客户端连本机服务端：在 `local.properties` 写 `conest.mockApi=false` + `conest.apiBaseUrl=http://<电脑局域网IP>:8080/api/v1/`（模拟器与真机同一条路）。

## 客户端更新（更新通道，P18）

客户端 ↔ 服务端一条完整的更新链：

```
后台「客户端更新」登记版本 →（上传 APK 或填外部链接）→ 发布
        ↓
客户端启动时 GET /api/v1/app/update?channel=stable&versionCode=N
        ↓
本地 versionCode 更小 → 弹出更新卡片（强制更新则不给「稍后」）
        ↓
点「立即更新」→ 系统浏览器下载 APK → 覆盖安装（数据不动）
```

- **通道**：`stable` / `beta`，客户端在设置页里选，服务端按通道各给一条最新版本。
- **说明双语**：一个版本存中文 + 英文说明，客户端按当前语言显示（缺英文自动回落中文）。
- **三种发布方式**（都在后台同一页）：
  1. **上传 APK**：拖拽或点选，原始字节直传（≤200 MB，服务端算 sha256），链接形如
     `http://<host>/api/v1/app/download/<releaseId>.apk`；
  2. **外部链接**：填 GitHub Release / CDN 直链，客户端直接跳到那边下载；
  3. **GitHub 一键构建**：服务端 `workflow_dispatch` 触发
     [`.github/workflows/android-release.yml`](.github/workflows/android-release.yml)，
     跑完在 Actions 里下载 APK，再回后台登记（或让它自动出 Release）。
- **强制更新**：单版本勾「强制更新」，或设置「最低支持的 versionCode」做全量兜底。
- **总开关**：关掉后 `GET /app/update` 返回 `enabled=false`，客户端完全不提示。

## 发布与 CI（GitHub Actions）

| 触发 | 做什么 |
| --- | --- |
| 推 `v*` tag（`git tag v1.1.1 && git push origin v1.1.1`） | 跑单测 → 构建 release APK → 上传 artifact → **创建 GitHub Release 并挂上 APK** |
| Actions 页面手动 Run workflow | 同上；**可临时改版本名 / versionCode / 包名 / 应用名 / 图标 URL**，并决定是否发 Release |
| 服务端后台「立即构建」 | `workflow_dispatch`，同一套参数（版本 / 包名 / 应用名 / 图标）都能在网页里填 |

- 产物命名：`CoNest-<versionName>-<versionCode>.apk`，构建完成后可直接拖到后台「客户端更新」上传。
- 参数覆盖由 [`.github/scripts/apply-build-overrides.sh`](.github/scripts/apply-build-overrides.sh) 完成：
  只动 `versionName` / `versionCode` / `applicationId` / `app_name`（三套语言）与图标资源，
  图标会缩放并居中裁成 432×432 PNG 写进 `res/drawable-xxxhdpi/ic_launcher_foreground.png`。
- **CI 里的后端地址**：仓库 Settings → Secrets and variables → Actions → **Variables** 加
  `CONEST_API_BASE_URL`（例如 `http://192.168.1.20:8080/api/v1/`）。优先级：`local.properties` →
  `CONEST_API_BASE_URL` → `gradle.properties` 出厂默认，所以流水线不会打出连 `127.0.0.1` 的包。
- 签名：配了 keystore（`local.properties` 的 `conest.keystore.*` 或 `CONEST_KEYSTORE_*` 环境变量）就用正式签名；
  没配时 release 构建回退到 debug 签名，所以流水线永远能出一个**能装**的 APK。
- 版本号只有一处真相：`app/build.gradle.kts` 的 `versionCode` / `versionName`（当前 `2` / `1.1.0`）。
- 最近一版的更新说明见 [`docs/release-notes/1.1.1.md`](docs/release-notes/1.1.1.md)（中英双语）。

## 管理后台

`http://localhost:8080/`（原生 HTML/CSS/JS，零 CDN，打进 jar）：

- 视觉：Apple HIG + Linear 风格的设计 token（**云灰画布 + 纯白卡面 + 靛蓝主色**、红仅危险、绿仅健康；18px 卡片圆角、玻璃侧栏与顶栏、浮层才用重阴影），**浅色 + 深色**自动跟随并可手动切换。
- 页面：概览（KPI + 近 14 天柱状图 + 最近审计 + 系统卡）／宿舍与用户／账单审计／宿舍审计／邮箱系统／**客户端更新**（登记版本 / 上传 APK / 外链 / GitHub 一键构建）／接口实验室（按模块分组，GET 可直接预览响应）／**学校名单（逐条列表 + 搜索 + 分页）**／系统状态／终端／账号管理／默认头像。
- 侧栏最下面是 **「清空所有数据」**：先展示将要清掉的规模，再手打 `RESET` 执行 —— 把服务端恢复成刚部署的样子，**保留后台账号、SMTP 配置与 `secret.key`**，不需要重启。
- 只读：`/api/v1/admin/*` 以查询为主，写操作（改账 / 作废 / 建号 / 改名 / 终端执行 / 清空数据）全部落 `admin_audit.json`。

## 文档导航

| 文件 | 内容 |
| --- | --- |
| [`PROJECT.md`](PROJECT.md) | **项目状态与入口**（新会话先读这个） |
| [`ARCHITECTURE.md`](ARCHITECTURE.md) | 分层、接口层、令牌、实时、名单、构建陷阱 |
| [`STRUCTURE.md`](STRUCTURE.md) | 文件结构与每个文件的职责 |
| [`DECISIONS.md`](DECISIONS.md) | 技术决策记录（含已拍板的业务规则） |
| [`TODO.md`](TODO.md) | 待办、已知缺陷、技术债 |
| [`CHANGELOG.md`](CHANGELOG.md) | 各期变更与验收记录 |
| [`docs/api.md`](docs/api.md) | v1 接口契约（响应包/错误码/认证/宿舍/学期/账单/WS/学校/**客户端更新**） |
| [`docs/release-notes/1.1.1.md`](docs/release-notes/1.1.1.md) | **1.1.1 更新说明（中英双语 / bilingual release notes）** |
| [`README.en.md`](README.en.md) | **English overview** |
| [`docs/server-deploy.md`](docs/server-deploy.md) | **服务端 Docker 部署**：构建/启动/超管密码/数据卷备份/升级/排障 |
| [`docs/expense-versions.md`](docs/expense-versions.md) | 账单 commit 与哈希链规范 |

## 字体

MiSans（小米官方免费字体）已子集化到 GB2312 常用字 + ASCII，单字重约 1.6 MB，位于 `app/src/main/res/font/`。
许可：MiSans 字体知识产权许可协议（https://hyperos.mi.com/font/ ）。
