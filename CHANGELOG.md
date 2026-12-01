# CHANGELOG — 分期变更与验收

> 层级：历史 · 更新：2026-11-28 · 何时改：每期完成时追加一段

> 每期一段：做了什么 / 怎么验证的 / 对应提交。细节看代码与 `docs/`，这里只留摘要。

## P18.1 — 登录页语言切换 + 学校名单多音字 + 清空数据 + 构建参数化（2026-12-01）

- **登录页就能换语言**：`ui/common/LanguageSwitcher.kt`（`LanguageSwitcherButton` / `LanguagePickerDialog` /
  `OptionPickerDialog` / `switchLanguage`）—— 登录 / 注册页右上角加语言胶囊，选中即落盘 + `recreate()`；
  设置页改用同一套组件（删掉自己那份私有 PickerDialog）。
- **学校名单多音字首字母**：`app/src/main/assets/*.json` 按前缀修正 —— 厦门 S→**X**（112 条）、
  重庆 Z→C（399）、长\* Z→C（492，长子县保留 Z）、番禺 F→P（26）、泌阳 M→B（2）、单县 D→S（3），共 1034 条；
  `SchoolService.CATALOG_VERSION` 2 → **3**，客户端下次同步会重新拉这份名单。
- **后台「清空所有数据」**：新增 `DataResetService` + 各 store 的 `reset()`（内存与文件一起清，**不用重启**）；
  `GET /admin/reset/preview`（只读规模）+ `POST /admin/reset`（超管 + 手打 `RESET`）；
  侧栏最下面红色入口 → 弹窗展示「将清掉多少」+ 两个勾选（是否连客户端更新 / 运营审计）+ 确认词。
  **保留**后台账号、SMTP 配置与模板、`secret.key`。
- **构建参数化（CI）**：`.github/workflows/android-release.yml` 新增 `version_name` / `version_code` /
  `application_id` / `app_name` / `icon_url` / `publish_release` 输入；
  `.github/scripts/apply-build-overrides.sh` 只改 `build.gradle.kts` 的版本与 `applicationId`、
  三套 `strings.xml` 的 `app_name`、以及 `res/drawable-xxxhdpi/ic_launcher_foreground.png`（432×432，居中裁切）。
  服务端 `AppBuildBody` 同步扩展，后台「立即构建」多了这几个输入框。
- **服务端可一键构建了**：`docker-compose.yml` 透传 `CONEST_GITHUB_*`，`server/.env`（已忽略）里配好
  `CONEST_GITHUB_REPO` / `CONEST_GITHUB_TOKEN` → 后台卡片从「未配置」变成可点。
- **文档**：`README.md` / `README.en.md` 增加「界面截图」画廊（24 张，`docs/screenshots/`）、
  更新能力表与 CI 说明；`docs/api.md` §15 补构建参数与清空数据接口；新增 `docs/release-notes/1.1.1.md`。
- **版本**：`versionCode 3` / `versionName 1.1.1`。

## P18 — 多语言 + 设置页 + 客户端更新通道 + 后台更新管理 + GitHub Actions（2026-12-01）

- **多语言（运行时切换）**：`values-en` / `values-zh-rTW` 两套完整资源（各 440 条，键与占位符逐条对齐）；
  `core/i18n/AppLanguage.kt`（`AppLanguage` 枚举 + `AppPrefs` SharedPreferences + `wrapWithLanguage()`），
  `CoNestApp` / `MainActivity` 的 `attachBaseContext` 各自包一层 `Configuration`，
  设置页切语言 → `Activity.recreate()` 即生效；`stringResource()` 与 `getString()` 口径一致，不用重启进程。
- **设置页（新）**：`ui/settings/SettingsScreen.kt` —— 基本设置（语言 / 更新通道 stable·beta /
  启动时检查更新 / 手动检查）+ 关于（版本、项目地址、开发者 **Kernix**、接口地址）；「我的」页加入口，右侧显示当前语言。
- **注册确认密码**：`AuthFormState.passwordConfirm` + `AuthViewModel.onPasswordConfirmChange` +
  实时不一致红字 + 提交按钮禁用；`errorRes` / `hintRes` 让本地校验提示也跟随语言。
- **更新通道弹窗（新）**：`ui/update/`（`UpdateViewModel` + `UpdateDialog`）——启动自动查（可关），
  渐变卡片展示版本 / 通道 / 体积 / 中英说明；服务端标记强制更新时**没有「稍后」且不可点外部关闭**；
  「立即更新」交给系统浏览器（APK 直链与 GitHub Release 页都能开）。
- **主页关于卡**：项目地址（可点）、开发者 Kernix、版本 + 「检查更新」，有新版本挂版本胶囊。
- **服务端更新管理（新）**：`store/AppReleaseStore`（`data/app_releases.json` + `data/apks/<id>.apk`）、
  `service/AppReleaseAppService`、`service/GitHubActionsClient`（JDK `java.net.http`，零依赖）。
  公开 `GET /app/update` + `GET /app/download/{id}.apk`；后台 `admin/app` 系列 8 条
  （设置 / 版本 CRUD / 原始字节上传 APK ≤200 MB / 触发构建 / 构建列表）；路由 122 → **132 条**。
- **后台页面（新）**：侧栏「开发 → 客户端更新」`#/appupdate` —— 当前发布英雄卡（双语说明、下载地址、
  复制、预览客户端 JSON）+ 更新设置（开关 / 下载入口前缀 / 最低支持 versionCode）+ GitHub 构建卡
  （仓库/工作流/分支/上次触发/最近运行）+ 登记版本表单 + 版本表（上传 / 改 / 发布 / 强制 / 复制 / 删除），
  上传走拖拽预览；`web/app.css` 新增 `.apk-*` / `.kv-row` 等样式。
- **修 UI 反馈**：后台「学校名单」页「高校 / 中学」分段按钮原来贴着一行列表（`padding-bottom:0`），
  改成 `.tool-pad` + `#schoolList` 上内边距，给 16px + 8px 呼吸感。
- **版本与签名**：`versionCode 2` / `versionName 1.1.0`；`app/build.gradle.kts` 支持可选
  `release` 签名（`conest.keystore.*` 或 `CONEST_KEYSTORE_*`），没配时 release 构建回退 debug 签名。
- **CI**：`.github/workflows/android-release.yml` —— 推 `v*` tag / 手动 / 服务端 `workflow_dispatch` 触发，
  跑 `:app:testDebugUnitTest :server:test` → `:app:assembleRelease` → 产物 `CoNest-<name>-<code>.apk`
  → artifact + GitHub Release。
- **文档**：`README.md` 加语言切换与「客户端更新 / 发布与 CI」两节 + 新增 `README.en.md`；
  `docs/release-notes/1.1.0.md`（中英双语）；`docs/api.md` 新增 §15。
- **验证**：`:server:test` + `:server:installDist` 绿；8091 预览端到端跑通「登录 → 登记版本 → 上传 22.2 MB APK
  （sha256 自动算）→ `GET /app/update` 给出绝对下载地址 → 打开 `/app/download/…apk` 200 200 OK 22 240 299 字节」、
  通道隔离（beta 无版本）、发布/下线即时生效、`minSupportedVersionCode` 与强制更新语义、未配置 GitHub 时
  `POST /app/build` 返回可读原因；`:app:assembleDebug` + `:app:assembleRelease` + `:app:testDebugUnitTest` 绿。

## P16 — 后台账号密码 + 账号管理 + 默认头像下发 + 审计可清空（2026-11-29）

- **后台鉴权改成账号密码**（与客户端账号彻底隔离）：`AdminAccountStore`（`admin_accounts.json`，PBKDF2）；
  首次启动建超管 **`CoNest`**，密码 16 位随机、**只在启动日志打印一次**；`AdminSessionStore` 内存会话 8 小时；
  `POST /api/v1/admin/session` 表单/JSON 都收；cookie `conest_admin_session`（HttpOnly）、脚本 `X-Admin-Session`；
  `adminToken` 退化为运维旁路（`X-Admin-Token`）。新增 `/login` 用户名+密码页。
- **账号管理页（侧栏，仅超管）**：`admin/accounts` CRUD（新建时密码留空 = 服务端生成并只回一次）、
  角色切换、禁用、重置密码、删除；防呆：不能删/降/禁自己，不能干掉最后一个可用超管，改密即踢会话。
- **默认头像上传 / 下发页（侧栏）**：`AvatarLibraryStore`（`avatars.json` + `data/avatars/`）；
  上传 base64（≤2 MB）、启停、排序、删除、`POST admin/avatars/publish` 版本 +1；
  客户端 `GET /avatars/presets` = 内置 8 + 已启用上传项。
- **审计 / commit 可编辑·删除·清空**：`admin/dorm-events`（改说明 / 删 / 按类型清空）、
  `admin/audit-ops`（超管：改 / 删 / 清空，清空本身写 `audit.clear`）、
  `DELETE admin/expenses/{id}/commits/{v}` 与 `…/commits`（`reseal` 重算整链，`verify` 仍通过，至少留 1 版）；
  后台宿舍审计页加「编辑 / 删除 / 清空审计」按钮。
- **并发**：`Executors.newFixedThreadPool(workerThreads=8)`；`TerminalService` cwd 按会话隔离。
- **客户端离线**：`OfflineCache`（列表缓存 + 待发队列，同 `Idempotency-Key` 重放），断网可看、可记。
- **还款增强**：`GET /expenses/debts` + `POST /expenses/{id}/remind` + 账单页「谁欠谁」卡 +
  详情页「催一下」+ Excel 导出「还款状态」列（列数 9 → 10）。
- **UI 修复**：记账页金额行改成 `¥` + TextField 的 Row 布局（不再歪、不贴左边）。
- **测试**：服务端新增 16 条 JUnit（账号/文件/账单服务），`:server:test` 全绿；P16 脚本 24/24。
- **验证**：容器重建后 `healthy`、121 条路由；`/api/v1/admin/accounts|avatars|dorm-events` 带会话 200、不带 401。

## P15 — 后台鉴权 + 内置头像 + 凭据附件 + 已还/未还（2026-11-29，未提交）

- **后台鉴权（体检 P0-1）**：`adminToken`（配置 / `-Dconest.adminToken` / `CONEST_ADMIN_TOKEN`）保护
  `/` 与 `/api/v1/admin/**`（含 Web 终端）；`GET /login` 服务端渲染登录页 → `POST /api/v1/admin/session`
  写 `Set-Cookie: conest_admin=<sha256(口令)>; HttpOnly; SameSite=Lax`；`DELETE` 登出；脚本用
  `X-Admin-Token`。留空 = 不启用（本机开发）。新增公开 `GET /api/v1/health`，Docker healthcheck 改打它
  （否则加口令后容器被判 unhealthy）；`web/app.js` 收到 401 自动跳登录页，侧栏加「退出后台」。
- **服务端下发内置头像**：`image/PngEncoder`（手写 IHDR/IDAT/IEND + Deflater/CRC32，零依赖）+
  `image/AvatarPresets`（8 张 256×256 渐变图，逐像素生成、进程内缓存）；
  `GET /avatars/presets` 返回 8 条（相对路径 + 中文名），`GET /avatars/preset/{n}.png` 公开 + 缓存一天。
  客户端选预设头像即 `PATCH /me`，Coil 直接显示相对路径（`AppConfig.absoluteUrl` 补 baseUrl）。
- **文件直传（≤5 MB）**：`store/FileStore`（`files.json` + `data/files/<id>.bin`，原子写、按用途记录）+
  `service/FileService`；`POST /files/upload-ticket` → `PUT /files/{id}`（原始字节）→
  `GET /files/{id}?sig=<hmac>`（`<img>`/Coil 不带 token 也能取）；越权 `403`、超限 `4002`。
- **账单凭据附件**：`StoredExpense.attachments` + `POST/DELETE /expenses/{id}/attachments`
  （单笔最多 6 个、单个 ≤5 MB；任何成员可加，上传者或宿舍长可删；不写 commit，写宿舍审计）。
- **已还 / 未还 / 待确认**：`StoredSettlement` 状态机 + `settle/{request,confirm,reject}`；
  `GET /expenses?settle=`、`summary` 增 `unsettledTotals/pendingCount/settledCount`；
  **默认未还、默认宿舍长垫付**（`payerId` 为空服务端取宿舍长）；作废的账不参与结算。
- **每人自己的收款码**：`PUT /me/pay-qr`（直传后挂资料），成员列表带 `payQrUrl`（+ `isLeader`）。
- **客户端**：账单页「全部/未还/待确认/已还」+ 行内徽标 + 顶部「还没还 ¥x」；详情页「还款」卡
  （凭据/确认/驳回/看收款码）+「凭据」卡（缩略图/添加/删除）；「我的」页收款码；编辑页默认付款人=宿舍长；
  头像与收款码改走真实直传（不再存本地 `file://`）。
- **验证**：`verify-p15.ps1` **30/30 通过**；容器重建后 `healthy`、`/health` 200、无口令 401 / 带口令 200、
  99 条路由；`:app:assembleDebug` + 37 条单测绿；模拟器实测「新建 → 我已转账 → 确认已收到 → 已还」全链路。

## P14 — 地址单一来源 + 远程作废同步 + 仓库净化 + 视觉改版（2026-11-29，未提交）

- **地址只有一个参数**：`local.properties`（本机私有、git 忽略）优先 → `gradle.properties`（出厂默认
  `http://127.0.0.1:8080/api/v1/`）→ 兜底；`app/build.gradle.kts` 读配置、自动补末尾 `/`、注入
  `BuildConfig.API_BASE_URL`；`AppConfig.apiBaseUrl` 是唯一入口，`AppConfig.realtimeUrlOf()` 派生 WebSocket
  地址，`OkHttpRealtimeClient` 不再自己拼协议。小白教程见 `docs/server-address.md`。
- **远程作废在客户端不显示（根因）**：服务端 `/api/v1/realtime` 仍是 501；旧轮询只比较「有没有新 id」，
  所以改账/作废永远触发不了刷新 → 客户端停在旧快照。现在轮询算指纹 `id:version:status`（12s），
  一变就 `refreshQuietly()` + `reloadCurrent()`；`ON_RESUME` 与切回「账单」tab 各同步一次。
- **「后台作废」被渲染成「改」（根因）**：客户端用字面量 `when (op)` 匹配，`admin_revoke` 落进兜底。
  新增 `ExpenseOpKind.of(op)`（`endsWith("revoke")` 等语义匹配）、徽标「后台作废 / 后台改 / 后台恢复」、
  显示后台填的 `reason`；服务端 `ExpenseCommitDto` 增 `origin` / `reason`，后台作者显示「系统管理员」；
  `AdminOpsService.patchBill` 在 PATCH 改状态时按语义写 `admin_revoke` / `admin_restore`（不再写 `admin_edit`）。
- **仓库净化**：`PROJECT.md` / `CHANGELOG.md` / `server/README.md` / `server/config/application.properties`
  里的测试宿舍名、邀请码、账号、内网 IP、本机绝对路径全部换成占位符；`HomeScreen` Preview 改示例数据；
  新增 `tools/check-clean.ps1`（个人邮箱域名 / 内网 IP / 测试口令 / 绝对路径 / 私钥，0 命中才放行），
  手册见 `docs/publish-clean.md`。
- **后台学校名单逐条**：`GET /api/v1/admin/schools/items?type=&q=&limit=&cursor=`（校名/省份/城市搜索，
  游标分页，单页 ≤200），页面加「高校 / 中学」分段、命中计数、复制校名、加载更多。
- **视觉改版**：客户端配色改为云灰 `#F4F6FB` + 靛蓝 `#4C6FFF`（深色夜幕 `#12141A` / `#7C93FF`）、
  `AmbientBackdrop` 冷+暖双柔光渐变、`AppShapes`（卡片 22 / 控件 14 / 徽标 10 / 全胶囊）、`AppCard`，
  所有 `Scaffold`、`SmallTopAppBar` 透明化让渐变透出；后台 `app.css` 卡片 18dp、玻璃侧栏/顶栏、
  KPI 渐变数字、nav 选中条、表格 hover、细滚动条。
- **验收**：`:server:installDist` 绿；8091 预览 `admin/schools/items` 高校 3308 / 中学 25862，`q=北京`
  命中 113；端到端脚本「注册 → 建房 → 记账 → 后台 PATCH → 后台作废」后客户端 `GET /expenses` 得
  `status=revoked / lastOp=admin_revoke`，`GET /expenses/{id}/history` 里 v2 `origin=admin`、
  v3 `op=admin_revoke / authorName=系统管理员`；`:app:assembleDebug` + 37 条单测绿；模拟器安装实测：
  首页渐变底 + 大圆角卡片、账单页（作废徽标）、详情页「后台作废」徽标与原因。

## P0 — 工程改造与接口层（commit `b7fc589`）

- 演示工程改造为 CoNest：包名 `com.kernixdev.conest`、应用名 CoNest，删除 26k 学校名单演示业务与 3 MB assets。
- 主题（Miuix + MiSans + 玻璃降级）、单 Activity、三 Tab 玻璃导航壳。
- 接口层：统一响应/错误/`apiCall`、自写 JSON 转换器、`NetworkModule` 两套 client、`ConestApi`（`GET /me`）。
- `MockConestApi` 与真实后端同接口，`gradle.properties` 一键切换；`docs/api.md` 冻结 v1 契约。
- 验收：`:app:assembleDebug` 通过；AVD 启动无崩溃，首页自检卡显示 Mock `/me`。

## P1 — 认证（commit `3cd9062`、`f38cece`）

- `AuthApi`：验证码 / 注册 / 登录 / 刷新 / 登出；独立 authClient 防刷新递归。
- `TokenStore`（DataStore）+ `AuthInterceptor` + `TokenAuthenticator`（401 → 刷新 → 重放一次）。
- `AuthRepository` + `SessionState`：启动恢复、登录、登出；`AppRoot` 改为会话路由。
- 登录/注册一页双态、60s 倒计时、密码可见切换、中文错误、`1010` 自动展开验证码；「我的」页加退出登录。
- 验收：登录/注册/错误提示/`force-stop` 重开仍登录/登出后表单清空，均在 AVD 实测。

## P2 — 个人资料（commit `9863879`、`4673a50`）

- `PATCH /me`、`GET /avatars/presets`、`POST /files/upload-ticket`。
- `AvatarStore`：相册图复制到 `filesDir/avatars`（相册 URI 只有临时权限），只留最新一张。
- `MockProfileStore`：Mock 的用户表落盘，改完昵称重启仍在。
- 「我的」页：可点头像（系统 Photo Picker，免权限）、昵称弹窗编辑、上传中遮罩；改动实时同步全局会话。
- 验收：改昵称 → 首页自检卡同步；换头像 → 重启后仍在；`run-as` 核对 `mock_profiles.json` 与 `files/avatars/`。

## P3 — 宿舍（commit `a483dd9`、`75a847c`）

- `POST /dorms`、`POST /dorms/join`、`GET /dorms/current`；`MockDormStore` 落盘 `mock_dorms.json`；邀请码 6 位（排除 I/O/0/1）。
- 一人一宿舍（2001）、邀请码无效（2002）、没有宿舍（2003 → 空态）。
- 创建/加入同屏、宿舍信息页（大字邀请码 + 复制）、主页宿舍卡；`MainScreen` 增加宿舍页面栈。
- 验收：A 建房拿到 `LP69BL` 并复制；重启仍在；B 用码加入后变 2 位成员。
- 顺带修复：换账号后首页自检与宿舍状态停留在旧账号。

## P3.5 — 选校（commit `48e4d81`、`4ad78c7`）

- 恢复离线名单：`tools/build_school_data.py` 生成中学 25 862 / 高校 3 308（含 `initial` 拼音首字母）。
- 类型页 → 名单页（搜索 + 分组 + 右侧索引条），2.5 万条 LazyColumn。
- 验收：A–Z 分组正常；索引条点 H 精确落位；搜索 `Harrow` 命中；选中后回写。
- 修复：索引条改用 `awaitEachGesture`（原 `detectVerticalDragGestures` 单击无效且映射错位）。

## P3.6 — 学校归个人 + 名单下发（commit `37a0a3d`、`6fca665`）

- 学校迁到 `MeDto.school`，入口移到「我的」；删除宿舍侧 school 与 `PATCH /dorms/current`。
- 新增 `GET /schools/catalog`、`/schools/middle`、`/schools/university`；`SchoolRepository` 三级读取 + 版本比对下载落盘。
- 名单页显示「内置名单 · N 所 / 在线名单 v2 · N 所」。
- 验收：首次进选校触发下载（Mock 版本 2），`files/schools/` 落盘 2.44 MB + 288 KB + `meta.json`；学校重启保留。

## P4 — 成员与实时（commit `92f6e66`、`49ec35f`）

- `GET /dorms/current/members`（`joinedAt` 升序 + id 兜底）；`MockDormStore` 记录加入时间。
- `RealtimeClient` 抽象：`MockRealtimeClient`（15s 真的加人，上限 4）、`OkHttpRealtimeClient`（wss/Bearer/心跳/退避/since）。
- 宿舍详情页成员卡片（字母头像 + 昵称 + 日期），进页即拉、推送静默刷新；连接生命周期挂 `MainScreen`。
- 验收：停留 20 秒自动出现 `roommate1/2`；到 4 人停止；重启后「4 位成员」与列表一致。
- 修复：`member.joined` 原本只刷成员列表，「N 位成员」不同步。

## P5 — 记账（commit `5383797`）

- 接口：`GET /expenses`（`limit` / `cursor` / `tz`，`occurredAt` 倒序）、`POST /expenses`（`Idempotency-Key`）；`docs/api.md` 补 §8.6 Mock 行为与变更记录。
- 新增账单页：金额（最多 9 位整数 + 2 位小数，提交时才转整数「分」）、币种三选一（CNY/USD/HKD，符号跟着变）、说明（≤200）、付款人（必须本宿舍成员，默认自己）。
- 账单列表：首屏 20 条、手动「加载更多」、翻页按 id 去重；空态 / 无宿舍引导 / 错误态分开处理；时间按设备时区展示。
- Mock：`MockExpenseStore` 落盘 `filesDir/mock_expenses.json`；校验 3003/3004/1001；同 `Idempotency-Key` 返回首次结果；写入 `version = 1` 的创世 commit。
- `ExpenseCommitHash`：按 `docs/expense-versions.md` §3 的 canonical JSON + SHA-256 算 `headHash`。**用 `tools/expense_chain_ref.py` 的测试向量 + 真实落盘数据双向核对过**（v1 向量 `e64d612b…` 逐字节一致）。
- 修复（P5 验收时发现）：退出登录再登录后首页/宿舍/账单仍是上一个账号的数据 —— 原 `lastUserId` 守卫在「MainScreen 已离开组合」后失效；改为 `LaunchedEffect(user.id)` 无条件重载，账单用 `bindUser(userId)` 换账号清空并重拉（ViewModel 不再在 `init` 里只拉一次）。
- 验收：AVD 实测 —— 记两笔（¥32.50 付款人 roommate1 / $12.00 无说明）、倒序正确、`run-as` 核对落盘 JSON 与 hash；塞 25 条后首屏 20 条 + 「加载更多」→ 25 条且按钮消失；`force-stop` 重开数据仍在；新账号进账单是「还没有宿舍」引导；切回 ame 两笔账自动回来。

## P6 — 统计 + 账单详情 + 编辑历史（commit `5383797`）

- 接口：`GET /expenses/{id}`、`PATCH /expenses/{id}`（`expectedVersion` 乐观锁）、`GET .../history`（`order=asc`）、`GET .../verify`、`GET /expenses/summary`、`GET/PUT /dorms/current/term`；`docs/api.md` 补 §5 空配置、§6.4 清空说明、§8.7 Mock 行为与变更记录。
- 哈希链：`data/mock/ExpenseCommitHash` 提升为 `core/validation/ExpenseChain`（canonical + hash + 整链校验），Mock 写入、服务端校验、客户端本地校验**共用同一套规则**；P5 旧数据在加载时补 v1 创世 commit 并重算链头。
- 统计卡：账单页顶部 `日/周/月/年/学期` 切换，分币种合计与笔数（不换算汇率）；`term` 未配置时服务端回落「本月」并标 `fallback`，界面给「去设置学期」入口。
- 账单详情：金额/说明/付款人/时间/版本/链头 + 只读版本历史（创建/编辑、作者、变更字段、每版金额）+ **本地链校验**结论。
- 编辑：详情页进「编辑账单」，预填后只提交变化字段；保存回到详情并重拉（版本/历史/校验同步）。
- 学期配置：宿舍信息页新增学期卡，两个模板（09-01~次年01-31 / 02-20~07-10）填日期后可改，保存即落 `mock_dorms.json`；校验 `startDate < endDate`、跨度 ≤ 400 天（UI 与 Mock 共用 `TermValidation`）。
- 实时：`expense.edited` 除刷列表/统计外，详情页开着时按 id 静默重拉；`dorm.updated` 同时重拉学期。
- 修复：学期保存成功后表单不收起（`state.term` 更新时同步收起编辑态）。
- 验收：AVD 实测 —— 月/日/周/年范围与合计正确（周为 11-23~11-29，ISO 周一）；学期卡写入 `mock_dorms.json` 后统计范围变 2026-09-01~2027-01-31；详情显示 v1 + 链校验通过（1 版）；编辑金额 32.50→35.00、说明追加后变成 v2、历史 2 版、链校验通过（2 版）；`docs/expense-versions.md` §3.2 三条测试向量 + 篡改检测用临时 `kotlinc` 跑通；`run-as` 取出 `mock_expenses.json` 后用 PowerShell 独立实现重算三版 hash **全部匹配**；手工改库里 v1 的 `amountMinor` 后重启，详情页如期显示「第 1 版校验失败」。

## P7 — 打磨（commit `3d5a2e5`）

- **三态统一**：新增 `ui/common/StatusCards`（`StatusHintCard` / `StatusErrorCard` / `StatusEmptyCard`），账单、账单详情、宿舍详情、选校四处替换各写一套的提示卡片；学校名单加载失败现在有「重试」。
- **触底自动翻页**：账单列表滚动到距底部 600px 内自动拉下一页，去掉手动「加载更多」按钮；滚动监听用 `snapshotFlow`，不把 `scrollState.value` 读在组合期（避免每像素重组整页）。
- **回归**：在 Pixel 10 Pro AVD（API 37）按 主页 → 账单（统计 5 周期）→ 详情 → 编辑 → 宿舍（成员 + 学期）→ 选校 → 我的 全流程走查；空态（清空 `mock_expenses.json`）显示「还没有账单」+ 记一笔入口；新建 ¥12.50 / $8.00 两笔账、统计与列表同步。
- **性能测量**：`dumpsys gfxinfo` 采样 —— 本 AVD 的 `ro.hardware.egl=emulation`（软件渲染），宿舍详情页（无列表）滑动中位数已 ~101ms/帧，账单列表（60 行）~129ms/帧，说明这台模拟器无法代表真机帧率；只确认了「列表未引入数量级恶化」，真机帧率需要另测（记在 TODO）。
- 剩余待用户决策项不变（跨币种、编辑权限、作废、学期历史等），见 `TODO.md`。

## 测试补强（P7 后）

- 新增 `app/src/test`（纯 JVM，JUnit 4.13.2，登记在 `libs.versions.toml`）：把之前「临时 `kotlinc` 跑一遍」的验证固化成用例。
- `ExpenseChainTest`（7 条）：`docs/expense-versions.md` §3.2 的 v1/v2/v3 向量逐字节比对、乱序整链校验、篡改快照在第 2 版断链、prevHash 断链、canonical 键序与非 ASCII/转义规则。
- `ExpenseValidationTest`（6 条）：元↔分解析（含千分位、截断规则）、非法输入、金额上限、符号与千分位展示、编辑框回填往返、说明/币种规则。
- `TermValidationTest`（6 条）：日期解析、错误文案、区间顺序与 400 天边界、两个学期模板跨学年、模板自检。
- 验收：`gradlew.bat :app:testDebugUnitTest` 全绿（19 条，0 失败 0 跳过），不需要模拟器。

## P8 — 视觉统一（commit `cef9f98`）

- 新增 `ui/common/Pieces`：`SectionLabel`（章节小标题）、`Pill`（状态/币种/邀请码胶囊）、`KeyValueRow`（详情键值行）、`SettingsRow`（左标签右值 + 箭头/文字操作）。
- 九屏重排：登录（品牌圆标 + 卡片输入 + 主按钮）、主页（问候 + 宿舍主视觉 + 运行环境）、账单（统计大字 + 列表箭头）、账单详情（38sp 金额 + 键值行 + 版本徽章 + 校验胶囊）、记账/编辑（币种胶囊 + 34sp 金额输入 + 底部固定保存）、宿舍（邀请码大字 + 成员行 + 学期卡）、我的（头像主视觉 + 设置行 + 红色退出）、选校类型（图标卡）、名单（搜索图标 + 分组标题 + 已选胶囊）。
- 子页面统一顶栏返回箭头，去掉底部「返回 / 返回主页」文字按钮；编辑页保存按钮固定在底部并避开手势条。
- 深色模式复核：卡片、胶囊、渐变光晕对比度均正常（只跟随系统，不加开关）。
- 顺带修：`Pill` 默认底色在浅色主题下几乎不可见（改 `secondaryContainer`）；邀请码字距 8sp → 4sp。
- 验收：AVD 上逐屏截图核对浅色 + 深色；`assembleDebug` 通过；`testDebugUnitTest` 19 条仍全绿。

## P9 — 只改/作废 + 分摊 + 宿舍长 + 省份快筛（commit `f717e5e`）

- **账单只改不删**：新增 `POST /expenses/{id}/revoke`，作废写一版 `op = revoke` 的 commit（`fields = []`），`status = revoked`、`lastOp = revoke`；没有任何物理删除接口。作废的账不进统计，列表/详情照常可见。
- **列表右侧徽标**：`historyCount > 1` 显示「改」；`status = revoked` 显示「作废」并把金额置灰 + 删除线；行内新增类别色点、分摊人数（`3 人分摊 · ame · 11-28 16:46`）。
- **变更记录**：详情页「版本历史」改名「变更记录」，按最新在前的时间线展示 动作（创建/编辑/作废）+ `vN` + 操作人 + 时间 + 该版金额 + 中文变更字段（`ExpenseValidation.fieldLabel`）。
- **分摊**：`CreateExpenseRequest` / `UpdateExpenseRequest` 加 `splitMemberIds`，出参加 `splits[]`（每人应付）；编辑器里勾选参与人（新建默认全选）、实时显示「N 人 · 每人 ¥X」（除不尽给区间），服务端按 `ExpenseValidation.splitShares` 均分（余数从前往后各 +1 分）。
- **类别**：`ExpenseCategory` 枚举（水电费/房租/日用品/吃饭/其他）+ 编辑器两行胶囊（选中态用类别强调色），空串 = 未分类；改类别/分摊写 `edit` commit，`change.fields` 里出现 `category` / `splitMemberIds`。
- **宿舍长与权限**：`DormDto` 加 `leaderId` / `leaderName`，`role` 真正返回 `leader` / `member`；创建者默认宿舍长；`POST /dorms/current/leader` 转让；`PATCH` / `revoke` 非宿舍长返回 `3005`、已作废返回 `3006`。UI 非宿舍长看不到编辑/作废入口（只显示「只有宿舍长可以修改或作废账单」），宿舍页成员行有「宿舍长」徽标与转让确认弹窗。
- **统计周期**：枚举顺序改为 日 / 周 / 月 / **学期 / 学年**，「年」改称「学年」（`apiValue` 不变）。
- **选校省份快筛**：搜索栏下方一排小圆角省份胶囊（`全部` + 按学校数倒序的省名），可横向滑动，点选即筛、再点取消；切换省份自动回到列表顶部。
- **体系**：新增 `data/model/ExpenseCategory.kt`、`ui/bills/ExpenseVisuals.kt`（类别色点/胶囊/「改·作废」徽标）；`docs/api.md` 补 §6.1 字段、§6.2/§6.4 新参数、§6.8 作废、§8.8 Mock 行为与 `3005`/`3006`；`docs/expense-versions.md` 新增 §2.2（类别/分摊不进哈希）、§2.3（revoke）。
- **单测**：`ExpenseChainTest` 加 `revoke commit keeps the chain valid`；`ExpenseValidationTest` 加类别规则、均分守恒（含余数与「总额小于人数」边界）、字段中文名，共 24 条全绿。
- **验收（AVD API 37，浅色 + 深色）**：新建 ¥150 水电费 · 3 人分摊 → 列表显示类别 + 「3 人分摊」、统计 ¥162.50；编辑成 ¥180 → 列表出现「改」、详情 v2 变更记录含时间与人、链校验通过（2 版）；作废 → 列表「作废」徽标 + 金额删除线、统计回落到 ¥12.50、详情 v3 作废记录（红点）与「已作废：不计入统计」提示；非宿舍长账号进详情只读；宿舍页转让宿舍长后 `role` 变 `member`、转让按钮消失、成员徽标换人；选校页点「广东省」后列表只剩广东省学校（25 862 → 省内子集）。

## P9.1 — 撤销作废 + 宿舍管理 + 三模块拆分（commit `f717e5e`）

- **撤销作废**：新增 `POST /expenses/{id}/restore`，追加 `op = restore` 的 commit（`fields = []`），`status` 回到 `active`、`lastOp = restore`；非作废状态 → `1001`，非宿舍长 → `3005`，版本不符 → `3002`。详情页「变更记录」里 `作废 → 恢复` 各占一行（时间 + 操作人），列表徽标从「作废」变回「改」，统计重新计入。
- **宿舍管理（群主式）**：新增 `PATCH /dorms/current`（改名）与 `DELETE /dorms/current/members/{memberId}`（移除成员），都只有宿舍长可调；不能移除自己（要先转让）；被移除者的历史账单与 commit 保留。宿舍页把原来的「转让」按钮换成「管理」弹窗（设为宿舍长 / 移除成员），房名旁给「改名」。
- **仓库拆成三模块**：`app/`（Android）+ `server/`（服务端）+ `shared/`（契约）；`settings.gradle.kts` 加 `:shared` / `:server`，根 `build.gradle.kts` 统一声明插件版本，`:app` 依赖 `:shared`。
- **共享契约**：`ExpenseChain` / `ExpenseValidation` 从 `app` 移到 `shared`（包名保持 `com.kernixdev.conest.core.validation`，客户端 import 零改动）；`ExpenseValidation.categories` 改为契约值列表，客户端 `ExpenseCategory` 中文名保留在 UI 层，单测断言两边一致。
- **服务端骨架**：纯 Kotlin/JVM + JDK `HttpServer`（零三方依赖，离线可构建），实现 31 条路由：认证、资料、宿舍（创建/加入/改名/移除/转让/学期）、账单（列表/新增/编辑/作废/恢复/历史/校验/统计，commit 全部落服务端）、学校名单（classpath 复用 `app/src/main/assets`）；数据 JSON 落 `server/data/`（`.tmp` + ATOMIC_MOVE），`/realtime` 暂返 501。
- **验收**：`:app:assembleDebug`、`:app:testDebugUnitTest`（25 条）、`:shared:build`、`:server:compileKotlin` 全绿；`server/scripts/smoke.ps1` 66 项端到端断言全通过（含作废→恢复后 `verify` 仍 `valid:true`、统计排除已作废、`3002`/`3005`/`3006` 等错误路径、强杀重启后数据仍在）；客户端 AVD 实测撤销作废（列表变「改」、统计恢复 ¥192.50）、宿舍改名、移除成员（4 人 → 3 人）。

## P10 — 导出 / 多学期 / 审计 / 通知 / 头像 / Docker 仪表盘（commit `7cdc169`）

- **账单导出 Excel**：`ui/bills/BillExporter.kt` 零依赖手写最小 XLSX（`ZipOutputStream` + `inlineStr`，无 sharedStrings/styles），列：时间/金额/币种/类别/说明/付款人/分摊人数/状态/版本；账单页顶栏新增导出图标，落 `cacheDir/exports` 并通过 `FileProvider` 分享；全量自动翻页，超过 500 条截断并提示。
- **「改」徽标紫色化**：`ExpenseVisuals` 新增 `EditPurple`（容器 `alpha=0.16`），列表与详情「变更记录」里的「编辑」统一紫底紫字；创建蓝、作废红、恢复蓝紫。
- **多学期历史**：`TermDto` 加 `id`，宿舍可保存多份学期（`GET/POST/PATCH/DELETE /dorms/current/terms`，旧 `/term` 兼容）；宿舍页学期卡改成列表（改/删/新增 + 两套模板），统计「学期」下新增学期胶囊，`summary?termId=` 指定区间。
- **邀请码有效期**：`PATCH /dorms/current/invite`（`ttlSeconds`，`null`=永久；≤10 年），加入时过期返回 `2004`；宿舍页显示「永久有效 / 剩 6 天 3 小时 / 已过期」，弹窗用数字 + 分钟/小时/天/月/年/永久；`InviteTtl` 纯逻辑带单测。
- **宿舍审计日志**：服务端 append-only `dorm_events.json`（8 种事件），`GET /dorms/current/audit` 只读、倒序、可按 type 过滤；宿舍页底部「管理日志」触底加载，**客户端没有任何写入口**。
- **被移除提示页**：`GET /me/removed` + `RemovedNoticeCard`，宿舍空态显示「你已被移出 X（时间，操作人）」并给创建/加入入口。
- **本地通知**：`NotificationHelper` 三渠道（新账单 / 成员变动 / 系统），实时事件 + **45s 轮询兜底**（服务端 WS 还是 501），共用 `alreadyNotified` 去重；API 33+ 一次性请求通知权限。
- **网络头像**：引入 Coil 3（`coil-compose` + `coil-network-okhttp`，登记 `libs.versions.toml`），`AvatarBadge` 支持 https 头像，失败回退首字母；Mock 里用 DiceBear 地址验证链路。
- **服务端升级**：41 条路由（多学期 / 邀请码 TTL / 审计 / `/me/removed` / 仪表盘），`AdminService` 出 HTML + `/api/v1/admin/overview`（计数、审计、路由表、存储文件），无鉴权仅内网；`server/scripts/smoke.ps1` 扩到 **115 项断言**。
- **Docker 化**：`server/Dockerfile`（多阶段：jdk 构建 `installDist` → jre 运行，`USER conest`、`VOLUME /data`、healthcheck）、`docker-compose.yml`（context 仓库根、8080、`conest-data`）、`.dockerignore`、`run.ps1`；Linux 三条命令部署。
- **客户端对接**：`conest.mockApi=false` + `http://127.0.0.1:8080/api/v1/`，模拟器 `adb reverse tcp:8080 tcp:8080`；`ApiCall` 修正为**优先解析错误响应体里的业务码**（`2003/3002/3005/3006` 才能正确分流）；manifest 打开 `usesCleartextTraffic`（本地 http 开发）。
- **单测**：新增 `InviteTtlTest`（5）、`BillExporterTest`（7），共 **37 条**全绿。
- **验收**：Docker 镜像本机构建成功并运行（`Up (healthy)`）；客户端登录 → 建房（测试宿舍A）→ 记 ¥66 → 导出 xlsx（openpyxl 校验 2 行 × 9 列、金额为数字）→ 仪表盘计数与库内一致；`GET /` 返回仪表盘 HTML（含版本、计数、审计表、41 条路由）。

## P11 — 管理后台重设计 + 预留接口接线（commit `0278679`）

- **后台视觉体系**：按 Apple HIG + Linear 重做 `server/src/main/resources/web/`（原生 HTML/CSS/JS，零 CDN）。设计 token：白/浅灰/深灰主色，蓝 `#0a84ff` 只用于主操作与选中，红仅危险、绿仅健康；13 档字号（32/22/16/14/13/12）、4/8/12/16/24/32 间距、卡片 12px / 控件 8–10px 圆角、1px 细边框、浮层才用阴影；Inter/SF/PingFang 字体栈，金额等宽数字。**浅色 + 深色**（跟随系统 + 手动切换 + `localStorage` 记忆，head 内联脚本防闪白）。
- **8 个页面**：概览（4 KPI + 近 14 天柱状图 hover tooltip + 最近审计 + 系统卡）、宿舍、账单（全部/正常/已作废分段筛选、类别胶囊、作废删除线）、用户、审计（时间线 + 类型筛选 + 游标加载更多）、接口实验室（按模块分组、GET 行展开只读 JSON、stub/未实现标记）、学校名单、系统状态。
- **交互**：切页 150ms 淡入、浮层 scale+fade、刷新旋转、骨架 shimmer、toast、`focus-visible`、`prefers-reduced-motion` 全关动画；<1024px 侧栏收成图标条、<720px 单列 + 表格横滚；所有 fetch 失败都有「加载失败 + 重试」，不白屏。
- **服务端只读管理接口**：`/api/v1/admin/{overview,dorms,users,expenses,audit,endpoints,schools}`（分页 `idx:n`、搜索、type/status 过滤），`overview` 新增 `series`（近 14 天笔数/金额，作废只计笔数）；静态资源走 `GET /`、`/app.css`、`/app.js`、`/favicon.svg`。
- **客户端预留接口接线**：`GET /avatars/presets`（P2 起就打通、界面一直没用）现在在「我的 → 预设头像」里可选，网络图由 Coil 加载，选中即 `PATCH /me`；接口实验室同时把 `avatars/presets`、`files/upload-ticket` 标为 `stub`、`realtime` 标为 `not_implemented`。
- **验收**：`:server:installDist` + 本机 8090 预览 → Chrome headless 截图（概览/账单/宿舍/审计/接口实验室/学校/系统/深色/700px 窄屏）；部署新镜像到 `conest-server`（`Up (healthy)`），`localhost:8080` 概览 `users=3 dorms=3 expenses=9 audit=5`，`/admin/dorms|users|expenses|audit|endpoints|schools` 全部 200；`:app:assembleDebug` + 37 条单测仍全绿。

## P12 — 邮箱系统 / 宿舍与用户管理 / 账单审计（本轮，未提交）

- **邮箱验证码真实化**：新增 `service/MailService` + `mail/SmtpMailer`（JDK Socket 零依赖，`ssl`/`starttls`/`plain`、`AUTH PLAIN`/`LOGIN`、base64 UTF-8 MIME）+ `mail/MailTemplateRenderer`（10 个占位符，未知占位符原样保留）。
  `POST /auth/email/code` 现在生成真实 6 位码（TTL/冷却/日限/尝试上限），注册与带 `code` 的登录都走真实核对；`EmailCodeDto` 扩展 `delivered` / `channel` / `expiresInSeconds` / `devCode`（客户端 `ignoreUnknownKeys`，零改动）。
- **两种发送模式**：默认 `capture`（只落日志，本地联调不配邮箱也能注册）；`enabled=true` 走 SMTP，`testMode + testTarget` 可把所有验证码邮件改投测试邮箱（真实收件人仍记日志）。
- **后台「邮箱系统」页**：SMTP 配置（发送邮箱 / 测试收件人 / 端口 / 加密 / 限流）、模板编辑器（标题 / 纯文本 / HTML + 占位符点插 + 实时预览）、测试发送、手动签发、在途验证码表（可作废）、**底部大日志框**（生成 / 投递 / 核对 / 失败 / 过期 / 锁定，5s 自动刷新、按事件与邮箱与关键词筛选、点验证码复制）。
- **宿舍与用户管理**：宿舍新增运营短编号 `uid`（`D` + 6 位，老数据自动补、库内唯一）；后台可建宿舍 / 改名 / 备注 / **归档（不删除，可恢复）** / 拉人（强制一人一宿舍）/ 移出 / 转让宿舍长 / 换邀请码；用户侧可建号、改昵称学校、**禁用**（登录 `1004`）、重置密码、调整宿舍；宿舍长被移出时自动提升最早成员。
- **账单审计**：`GET /admin/ledger` 按宿舍分组汇总（笔数 / commit / 金额 / 改过数量 / 链校验），`GET /admin/expenses/{id}` 给完整 commits（`origin` / `reason` / `rewritten` / hash）；`PATCH /admin/expenses/{id}` 追加 `admin_edit` commit（链仍 `verify` 通过，账单打 `admin-patched` + `modified` 标签）；`rewrite` 可重写某一版快照并重算整链（必填理由，标 `chain-rewritten`）；`tags` 接口只改标签。
- **运营审计**：新增 append-only `admin_audit.json`（`action` / `targetType` / before-after JSON / ip / requestId），`GET /api/v1/admin/audit-ops` 分页查询；后台写操作全部留痕。
- **数据结构**：新增 `server/data/mail.json`（config / template / codes / logs，日志上限 3000、验证码上限 500）与 `admin_audit.json`；`dorms.json` 加 `uid/archived/archivedAt/note`，`profiles.json` 加 `disabled/disabledAt/lastLoginAt`，`expenses.json` 加 `tags/adminPatchCount/adminEditedAt/adminEditedBy`，commit 加 `origin/reason/rewritten`（全部带默认值，老库直接加载）。
- **后台前端**：新增 `web/admin-extras.js`（事件委托 + 三个新页 + 弹层/表单/日志控制台组件）与 `app.css` 扩展样式；`index.html` 增补图标与 3 个导航项（邮箱系统 / 宿舍与用户 / 账单审计），`GET /admin-extras.js` 单独路由。
- **文档**：`docs/api.md` 新增 §11（邮箱系统）/ §12（宿舍与用户管理）/ §13（账单审计 + `mail.json` 与 `admin_audit.json` 结构），§2.1 改为真实验证码语义。
- **验收**：`:server:installDist` 全绿；8090 预览库跑通「发码 → 注册 → 建宿舍 → 记账 → 后台改账（v2）→ 重写 v1 并重算整链（verify 仍 true）→ 建宿舍 / 迁人 / 转让 / 禁用 / 重置密码 / 归档 → audit-ops 16 条」；`/me`、`/avatars/presets`、`/admin/*` 回归 200。

## P13 — 信息架构收敛 + 接口用途说明 + 运行环境 + Web 终端（本轮，未提交）

- **侧栏去重**：删除重复的「宿舍 / 用户 / 账单」三项，只保留「宿舍与用户」「账单审计」；`#/dorms`、`#/users` 自动落到宿舍与用户，`#/expenses` 落到账单审计（旧书签不 404）。侧栏分三组：数据（概览 / 宿舍与用户 / 账单审计 / 宿舍审计 / 邮箱系统）、开发（接口实验室 / 终端）、系统（学校名单 / 系统状态）。
- **概览可点**：五张 KPI 卡（用户 / 宿舍 / 账单 / 邮箱验证码 / 审计事件）整卡可点跳对应页面；「近 14 天记账」→ 账单审计，「最近审计」→ 宿舍审计，「系统」卡 → 系统状态；卡片悬停抬升 + 右上角箭头。
- **系统信息**：`AdminSystemInfoDto` 新增运行环境快照（发行版 / 内核 / 架构 / shell 与版本 / 终端形态 / 用户与主目录 / 工作目录 / 时区 / locale / 容器标记 / JVM / CPU / 堆内存 / 系统与服务运行时长 / 数据目录可写），概览摘要 + 系统状态页全量展示；Linux 读 `/etc/os-release` 与 `/proc/uptime`，Windows/macOS 走系统属性兜底。
- **数据文件地图**：`AdminDataFileDto` 给 8 份文件登记「分组 + 用途 + 绝对路径 + 大小 + 是否存在」，概览页 chips、系统页表格，点「终端」直接定位到目录（`#/terminal?cwd=`）。
- **接口用途说明**：新增 `EndpointCatalog`，为 85 条路由逐条登记「一句话用途 + 调用方」；`GET /admin/endpoints` 出参新增 `desc` / `audience`，接口实验室展示说明并支持按用途搜索，漏登记会显黄色「未登记说明」（当前 0 条）。
- **Web 终端**：新增 `service/TerminalService` + `GET/POST /api/v1/admin/terminal`；`sh -c`（Windows `cmd /c`）执行、cwd 跨命令保留、`cd` 服务端解析、stdout/stderr 分流、200 000 字符上限、10s 超时强杀、stdin 立即关闭；`terminal.exec` 写入 `admin_audit.json`（命令原文 + exit code，输出不落库）；后台新增终端页（示例命令、历史、↑↓、Ctrl+L 清屏、深色控制台）。
- **顺带修复**：`SystemInfoService` 在 Windows 上用 `cmd.exe --version` 会进交互模式把启动卡死，改为 `cmd /c ver`。
- **验收**：`:server:installDist` 全绿；8090 预览 `system` / `dataFiles` / `85 条说明全登记` / 终端 `echo`、`cd`、`dir` 正常；8080 容器内 `ls -la /data`、`uname -a` 正常。

## 修复 — 模拟器「网络不可用」（未提交）

- 现象：App 里发送验证码 / 登录都提示网络不可用。
- 排查：`adb reverse --list` 为空；补上 reverse 后设备侧能连上但**数据不转发**（host 监听收到 0 字节）；
  `run-as com.kernixdev.conest nc 10.0.2.2 8080` 超时，而 shell（uid 2000）可通 —— 应用 UID 访问不了 10.0.2.2；
  应用 UID 访问宿主机 LAN IP（形如 `192.168.x.x:8080`）返回 200。
- 修复：`conest.apiBaseUrl` 改为宿主机 LAN IP；后来统一收敛到 `local.properties`（本机私有、不入库）；
  `AppConfig` 去掉 10.0.2.2 自动改写并补充注释。
- 验证：重装 APK 后 `GET /me → 200`、`POST /auth/login → 200`（随后 `/dorms/current`、`/expenses`、`summary` 全 200）、
  `POST /auth/email/code → 200`，UI 显示「验证码已发送，请查收邮箱」。

## 文档体系（commit `93c864b`）

- 建立项目记忆：`PROJECT.md` / `ARCHITECTURE.md` / `STRUCTURE.md` / `DECISIONS.md` / `TODO.md` / `CHANGELOG.md`。

## P14–P16 概要（补记，未提交）

- **P14**：地址单一来源（`local.properties` → `local.properties`/`gradle.properties`/兜底）、远程作废/改账同步（12s 指纹轮询 `id:version:status`）、
  后台动作显示修正（`ExpenseOpKind` + `origin/reason`）、仓库净化 + `tools/check-clean.ps1`、后台学校名单逐条分页、视觉改版
  （云灰 `#F4F6FB` / 夜幕 `#12141A` + 靛蓝 `#4C6FFF` + `AmbientBackdrop` + 卡片 22dp）。
- **P15**：后台口令鉴权（`adminToken` + `/login` + cookie + `X-Admin-Token` + `/health`）、服务端内置 8 张 PNG 头像、
  文件直传 ≤5 MB、账单凭据附件、`settlement` 三态（未还/待确认/已还）+ 默认宿舍长垫付 + 每人收款码。
- **P16**：后台账号密码登录 + 账号管理、默认头像上传/下发页、审计与 commit 可编辑/删除/清空、8 线程并发、
  客户端离线缓存 + 待发队列、`GET /expenses/debts` 谁欠谁 + 一键催收 + Excel 还款列、服务端单测起步。

## P17 — 超管不落盘 + 后台上传区 + 还款改「成员提交 → 垫付人审核」+ 还款页（本轮，未提交）

- **初始超级管理员改成「每次启动重生成」**（用户要求「不存文件、只看日志」）：
  `AdminAccountStore` 构造时 `rotateBootstrap()` —— 新 16 位密码只放内存里的 PBKDF2 摘要，明文只在启动日志打印；
  `admin_accounts.json` 只存普通管理员，旧版本落盘的 `CoNest` 记录在加载时被清掉并回写。
  超管 `PATCH` / `DELETE` → 403（store 层 `update` 返回 null、`delete` 返回 false），后台账号表的操作列改成说明文字；
  登录页与「说明」卡同步改成「重启服务端看新密码」。启动日志永远打印（不再只在首启打印一次）——
  之前找不到密码就是因为容器里已有超管记录，`ensureBootstrap` 走了 else 分支。
- **后台「默认头像」上传区**：去掉原生 `<input type=file>`（渲染成一个突兀的输入框方框），改成
  `.upload-drop` 虚线卡片：可点击/拖拽、圆形缩略图预览、文件名 + 大小、「浏览…」胶囊、拖拽高亮；
  选图只预览，点「上传」才发请求（≤2 MB，图片类型校验）。
- **还款语义按用户口径重做**：`request` 只允许分摊到这笔账且不是垫付人的成员；`confirm` / `reject` 只有垫付人
  （宿舍长不再能代审）；`confirm` 必须先有 `pending`（否则 `3007`）。新增 `isParticipant` / `shareOf` 两个内部口径，
  与 `debts()` 一致。
- **新接口 `GET /settlements/mine`**：`items[]`（`direction = pay/review/waiting`，含 `myShareMinor`、`payerPayQrUrl`、
  `proofUrl`、`rejectReason`）+ `owesTotals` + 三个计数；路由数 121 → 122。
- **客户端还款页**（`ui/repayment/`）：概览（我还欠 / 全部还清 + 还款 + 查看订单）、等我审核（确认收款 / 驳回 / 看凭据）、
  我提交的（等 XX 审核）、我该还的（还款 + 看收款码）；多笔时先弹「选一笔」。弹窗复用详情页的
  `SettleProofDialog` / `RejectDialog` / `ImagePreviewDialog`（改成 `internal`）。
- **主页还款卡**：待还合计 + 只列非零计数的副标题 + 「还款」（进还款页）与「查看订单」（切账单 tab）；
  `detailOrigin` 让从还款页进的详情返回时回到还款页。
- **详情页还款卡同步收紧**：`canConfirm = 垫付人 && pending`；垫付人看到「等成员提交申请」，非分摊成员看到
  「没有分摊给你」；被驳回的显示原因。文案统一成「还款申请 / 确认收款」。
- **验证**：`:server:test` 23 条（新增「垫付人才能审核」「垫付人不能自己提交」「没申请不能确认」「非分摊成员不能提交」
  「还款概览分组与份额」5 条）；`:server:installDist` 绿、122 条路由；本地 8098 端到端：
  成员提交 → 垫付人 `review=1` → 提交人 confirm 403 → 垫付人 confirm → `settled`、两边清空；
  超管接口实测：登录 200、删除 403、改密 403、旧密码 401、错误密码 401、数据目录无 `admin_accounts.json`、重启后密码轮换；
  `:app:assembleDebug` + 37 条单测绿；模拟器实测主页还款卡、还款页、提交申请、确认收款（浅色）。

