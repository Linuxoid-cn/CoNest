# PROJECT — CoNest 项目状态

> 层级：入口 / 状态 · 更新：2026-12-01 · 何时改：每完成一期、或阶段/关键事实变化时
> **新会话请先读本文件。** 只在本文件写「当前状态与入口」，细节按需去读其他记忆文件（见文末索引）。

## 一句话

CoNest 是面向大学宿舍的账本 App：Android 客户端（`app/`）+ Kotlin 服务端（`server/`）+ 共享契约（`shared/`）。邮箱登录 → 建/加宿舍（6 位邀请码）→ 宿舍记账（多币种、类别、分摊，**只能改/作废/撤销作废，从不删除**）→ 日/周/月/学期/学年统计，成员与账单变更秒级同步。服务端自带一套 **Apple HIG + Linear 风格的管理后台**（`http://localhost:8080/`）。客户端默认连自建服务端，也保留一键切回离线 Mock。

## 当前状态（一句话交接）

**P0–P18.1 完成。** 134 条服务端路由、37 条客户端单测 + 23 条服务端单测全绿；
管理后台 12 个页面（含「客户端更新」）**已加口令鉴权**（`adminToken` + 账号密码会话），侧栏底部多了「清空所有数据」。
本轮新增（P18.1）：**登录页右上角语言切换**、**学校名单多音字首字母修正（厦门 S→X 等 1034 条，名单 v3）**、
**后台「清空所有数据」（超管 + 手打 RESET，不用重启）**、**CI 构建可现场改版本号 / 包名 / 应用名 / 图标**、
**容器配好 GitHub 构建**、**README 双语截图画廊（24 张）**；版本 **1.1.1（code 3）**。
**详细说明见 [docs/REVIEW-2026-11.md](docs/REVIEW-2026-11.md) 与本文件 P18/P18.1 段；1.1.1 更新说明见
[docs/release-notes/1.1.1.md](docs/release-notes/1.1.1.md)（中英双语）。**

## 本期（P18.1 · 2026-12-01）交接摘要

- **登录页语言切换（用户点名）**：`ui/common/LanguageSwitcher.kt` 一套组件（按钮 / 语言弹窗 / 通用单选弹窗 /
  `switchLanguage`），登录与注册页右上角直接切；设置页复用同一套，删掉了私有实现。
- **学校名单多音字**：`厦门` 原来落在 S（shà），改成 X（xià）；顺带修 重庆 Z→C、长\* Z→C（长子县保留 Z）、
  番禺 F→P、泌阳 M→B、单县 D→S，共 **1034 条**；`SchoolService.CATALOG_VERSION` 2 → **3**（客户端会重新拉名单）。
- **后台清空所有数据**：`DataResetService` + 各 store 的 `reset()`（内存 + 文件，**不重启**）；
  `GET /admin/reset/preview` 只读预览、`POST /admin/reset` 需超管且手打 `RESET`；
  侧栏最下面红色入口 → 弹窗（规模 + 是否连客户端更新 / 运营审计 + 确认词）。
  保留：后台管理员账号、SMTP 配置与模板、`secret.key`。
- **CI 参数化（用户点名）**：workflow 输入 `version_name` / `version_code` / `application_id` / `app_name` /
  `icon_url` / `publish_release`；`.github/scripts/apply-build-overrides.sh` 只改版本、包名、三套 `app_name`
  与图标资源（432×432 PNG）。服务端 `AppBuildBody` 同步扩展，后台「立即构建」能填这几个值。
- **容器 GitHub 构建**：`docker-compose.yml` 透传 `CONEST_GITHUB_*`，`server/.env`（gitignored）已配
  `Linuxoid-cn/CoNest` + token → 后台卡片显示「已配置 · 可一键出包」。
- **截图**：`screemshots/` 里 24 张按语义重命名到 `docs/screenshots/`（ASCII 名），README 中英各加一个画廊章节。
- **版本**：`versionCode 3` / `versionName 1.1.1`；`docs/release-notes/1.1.1.md`（中英双语）。

## 上一期（P18 · 2026-12-01）交接摘要

- **多语言（用户点名）**：`values-en` / `values-zh-rTW` 各 440 条，键与占位符逐条对齐；
  `core/i18n/AppLanguage.kt`（枚举 + `AppPrefs` + `wrapWithLanguage`），`CoNestApp` / `MainActivity`
  的 `attachBaseContext` 包一层 `Configuration`；设置页切语言 → `recreate()` 立即生效，不重启进程。
- **设置页 + 关于**：语言 / 更新通道（stable·beta）/ 启动时检查更新 / 手动检查；关于区展示版本、
  **项目地址 `https://github.com/Linuxoid-cn/CoNest`**、**开发者 Kernix**、接口地址；「我的」页加入口。
- **注册确认密码**：两遍不一致实时红字 + 提交按钮禁用；本地校验提示改用 `errorRes` / `hintRes`（跟随语言）。
- **更新弹窗**：启动自动查（可关）→ 渐变卡片（版本 / 通道 / 体积 / 中英说明）→「立即更新」走系统浏览器；
  服务端 `forceUpdate` 或低于 `minSupportedVersionCode` 时**没有「稍后」、点外部也关不掉**。
- **主页关于卡**：项目地址 + 开发者 + 版本 + 检查更新（用户要求写在主页）。
- **服务端更新管理**：`AppReleaseStore`（`data/app_releases.json` + `data/apks/<id>.apk`）、
  `AppReleaseAppService`、`GitHubActionsClient`（JDK `java.net.http`）；公开 `GET /app/update` +
  `GET /app/download/{id}.apk`；后台 8 条 `admin/app*`（设置 / CRUD / 原始字节 APK ≤200 MB / 触发构建 / 构建列表）。
- **后台新页面**：侧栏「开发 → 客户端更新」`#/appupdate`（英雄卡 + 更新设置 + GitHub 构建 + 登记版本 + 版本表 + 拖拽上传 + 预览客户端 JSON）。
- **修 UI**：学校名单页「高校 / 中学」分段按钮与下方列表过近 → `.tool-pad` + `#schoolList` 间距。
- **CI**：`.github/workflows/android-release.yml`（tag / 手动 / `workflow_dispatch`）→ 单测 → release APK →
  artifact + GitHub Release；`versionCode 2` / `versionName 1.1.0`；release 构建无 keystore 时回退 debug 签名。
- **验证**：`:server:test` / `:server:installDist` 绿；8091 端到端（登录 → 登记 1.1.0/2 → 上传 22.2 MB APK →
  `GET /app/update` 绝对地址 → 下载 200 22 240 299 字节；通道隔离 / 上下线 / 强制语义 / 未配置 GitHub 的报错均实测）；
  `:app:assembleDebug` + `:app:assembleRelease` + `:app:testDebugUnitTest` 绿。

## 上一期（P17 · 2026-11-29）交接摘要

- **初始超级管理员不再落盘（用户明确要求）**：`AdminAccountStore` 每次启动 `rotateBootstrap()` 生成新的 16 位密码，
  只放在内存 + **打印在启动日志**（`docker logs <容器> 2>&1 | grep -A5 初始超级管理员`），
  `admin_accounts.json` 里**只有普通管理员**；旧版本落盘过的那条超管记录会在构造时被清掉。
  超管**删不掉 / 改不了密码 / 禁不掉 / 降不了级**（`PATCH` `DELETE /admin/accounts/{id}` → 403；
  store 层 `update` 返回 null、`delete` 返回 false），后台账号表上它的操作列直接显示说明文字。
- **后台「默认头像」上传区重做**：去掉原生 `<input type=file>` 那个突兀的方框，改成 `.upload-drop`
  虚线卡片（可点击 / 可拖拽）+ 圆形缩略图预览 + 文件名与大小 + 「浏览…」胶囊 + 拖拽高亮；
  选图只做预览，点「上传」才真的发（≤2 MB）。
- **还款改成「普通成员提交申请 → 垫付人审核」**（用户口径）：`request` 只允许**分摊到这笔账、且不是垫付人**的成员；  `confirm` / `reject` **只有垫付人**能做（宿舍长也不行），没有 `pending` 时确认 → `3007`。
- **新接口 `GET /api/v1/settlements/mine`**：一次返回 `pay`（我该还的，带 `myShareMinor`）/ `review`（等我审核）/
  `waiting`（我提交的）+ `owesTotals` 合计。
- **客户新页面「还款」**（`ui/repayment/`）：顶部渐变概览（我还欠多少 + 还款 + 查看订单）→ 等我审核（确认收款 / 驳回）
  → 我提交的（等 XX 审核）→ 我该还的（还款按钮，可看收款码）；弹窗复用详情页的「提交还款申请 / 驳回 / 看图」。
- **主页新增还款卡**：待还合计 + 非零计数副标题 + 「还款」（进还款页）与「查看订单」（切到账单 tab）两个按钮；
  从还款页点账单进详情，返回回到还款页（`detailOrigin`）。
- **验证**：`:server:test` 23 条、`:server:installDist` 绿；`GET /settlements/mine` 端到端跑通
  （成员提交 → 垫付人 review=1 → 提交人 confirm 被 403 → 垫付人 confirm → settled，两边清空）；
  超管接口实测（登录 200 / 删除 403 / 改密 403 / 旧密码 401 / 数据目录里没有 `admin_accounts.json` / 重启后密码轮换）；
  `:app:assembleDebug` + 37 条单测绿；模拟器实测主页还款卡、还款页、提交申请、确认收款。

## 上一期（P16 · 2026-11-29）交接摘要

- **后台改成账号密码登录（与客户端账号完全隔离）**：新增 `admin_accounts.json` + `AdminAccountStore`
  （PBKDF2 摘要）；首次启动自动建超级管理员 **`CoNest`**，密码 **16 位随机**，**只在启动日志打印一次**
  （库里只有哈希）。登录走 `POST /api/v1/admin/session`（表单或 JSON）→ 内存会话 8 小时 +
  HttpOnly cookie `conest_admin_session`；`X-Admin-Session` 给脚本，`X-Admin-Token` 保留为运维旁路。
- **账号管理（侧栏新页，仅超管）**：列表 / 新建（密码留空 = 服务端生成 16 位并只回一次）/
  改角色 / 禁用 / 重置密码 / 删除；不能删/降/禁自己，不能干掉最后一个可用超管；改密即踢会话。
- **默认头像「上传 → 下发」页（侧栏新页）**：`AvatarLibraryStore`（`avatars.json` + `data/avatars/`），
  后台上传（base64，≤2 MB）→ 启用/停用/排序/删除 → 「下发」把版本 +1；客户端
  `GET /avatars/presets` = 内置 8 张 + 已启用上传项（每次打开头像选择器都拉，立刻生效）。
- **审计与 commit 可编辑 / 可删除 / 可清空**（客户端仍只读，后台才有权限）：
  `admin/dorm-events`（列表/改说明/删单条/按类型清空）、`admin/audit-ops`（超管：改/删/清空，
  清空本身也写 `audit.clear`）、`admin/expenses/{id}/commits/{v}` 与 `…/commits`（删一版 / 清空历史，
  都 `reseal` 重算整链，`verify` 仍然通过；至少留 1 版）。
- **服务端 8 线程并发**（体检 P1-1）：`workerThreads` 可配；先把 `TerminalService` 的 cwd 改成
  **按会话隔离**（`adminSessionId`），`MailService` 本来就有 `@Synchronized`。
- **客户端离线缓存 + 待发队列**（体检 P1-2）：最近一次列表落盘（断网用缓存渲染 + 顶部提示）；
  记账网络失败进待发队列，`refresh` 时按同一 `Idempotency-Key` 重放。
- **还款增强**（体检 P1-4 的第四项）：`GET /expenses/debts`（谁欠谁多少，按分摊人头）、
  `POST /expenses/{id}/remind`（一键催收，写宿舍审计）、Excel 导出加「还款状态」列。
- **修 UI 反馈**：新增/编辑账单的「币种符号 + 金额」不再用 TextField 的 `leadingIcon`，
  改成 Row 自己排（左内边距 + 底部对齐），不再歪、不再贴着输入框最左边。
- **服务端单测**（体检 P1-4）：`AdminAccountStoreTest`(5) / `FileStoreTest`(4) / `ExpenseServiceTest`(7)，
  `:server:test` 16 条全绿；`ExpenseServiceTest` 直接用临时目录 + store，不起 HTTP。
- **验证**：P16 脚本 24/24；容器重建后 `healthy`、121 条路由、初始化超管密码见 `docker logs`；
  `:app:assembleDebug` + 37 条单测绿；模拟器复查记账页金额排版。

## 上一期（P15）交接摘要

- **后台鉴权（体检 P0-1 落地）**：`adminToken`（配置 / `-Dconest.adminToken` / `CONEST_ADMIN_TOKEN`）保护
  `/` 与 `/api/v1/admin/**`；新增服务端渲染的 `/login` + `POST /api/v1/admin/session`（HttpOnly cookie
  `conest_admin=sha256(口令)`）与 `DELETE` 登出；脚本用 `X-Admin-Token` 头。留空 = 不启用（本机开发）。
  另加公开 `GET /api/v1/health` 给 Docker healthcheck（否则加口令后容器会被判 unhealthy）。
- **服务端下发内置头像**：`GET /avatars/presets` 返回 8 张真实 PNG（`AvatarPresets` 逐像素生成 + 手写
  PNG 编码，零依赖、不依赖 AWT/字体），`GET /avatars/preset/{n}.png` 公开可缓存；客户端点一下即
  `PATCH /me`，Coil 直接显示（服务端不再返回打不开的占位地址）。
- **文件直传（≤5 MB）**：`POST /files/upload-ticket` → `PUT /files/{id}`（原始字节，非 multipart）→
  `GET /files/{id}?sig=<hmac>` 可显示。落 `data/files/<id>.bin` + `files.json`；签名密钥复用 `secret.key`。
- **账单凭据附件**：`POST/DELETE /expenses/{id}/attachments`，图片/小票/PDF 都行，单笔最多 6 个、
  单个 ≤5 MB；任何成员可加，上传者或宿舍长可删；不写 commit 但写宿舍审计。
- **已还 / 未还 / 待确认**：`settlement` 状态机（`unsettled → pending → settled`，可驳回），
  `POST /expenses/{id}/settle/{request,confirm,reject}`；列表 `?settle=` 过滤、统计加
  `unsettledTotals/pendingCount/settledCount`；**默认未还、默认由宿舍长垫付**（服务端 `payerId` 为空即取
  宿舍长，客户端默认付款人也选宿舍长）。
- **每人自己的收款码**：`PUT /me/pay-qr`（图片直传后挂到资料），成员列表带 `payQrUrl`；
  详情页「看收款码」直接显示垫付人的码，扫码转账。
- **客户端 UI**：账单页加「全部 / 未还 / 待确认 / 已还」+ 行内「已还 / 待确认」徽标 + 顶部「还没还 ¥x」；
  详情页新增「还款」卡（含凭据、确认、驳回、收款码）与「凭据」卡（缩略图 + 添加 + 删除）；
  「我的」页新增收款码入口；编辑页默认付款人 = 宿舍长。
- **验证**：`:server:installDist` 绿；P15 脚本 **30 项断言全过**（鉴权 302/401/200、8 张 PNG 可下载、
  上传/签名读回/越权 403、附件、settle 三态、pay-qr、6 MB 拒绝）；容器重建后 `healthy`、99 条路由、
  带口令 `X-Admin-Token` 200 / 不带 401；`:app:assembleDebug` + 37 条单测绿；模拟器实测：
  新建账单（默认垫付人=宿舍长）→「我已转账」→「确认已收到」→「已还」，头像选内置 PNG 立即生效。

## 上一期（P14）交接摘要

- **后端地址收敛成唯一参数**：`local.properties`（本机私有、已 git 忽略）→ `gradle.properties`（出厂默认）
  → 兜底 `http://127.0.0.1:8080/api/v1/`；`app/build.gradle.kts` 读取并自动补末尾 `/`，注入
  `BuildConfig.API_BASE_URL`，`AppConfig.apiBaseUrl` 是唯一入口，Retrofit 与 WebSocket 都从它派生
  （`AppConfig.realtimeUrlOf`）。换服务器 = 改一行 + 重新 `assembleDebug`。
- **远程作废在客户端不同步（已修）**：服务端 `/realtime` 仍 501，旧轮询只比较「有没有新 id」，改账/作废永远
  发现不了。现在轮询比较指纹 `id:version:status`（12s 一次），变化即静默重拉列表/统计/详情；`ON_RESUME`
  与切回「账单」tab 也各同步一次。
- **「后台作废」显示成「改」（已修）**：客户端原来按字面量 `when (op)` 匹配，`admin_revoke` 落进兜底分支。
  新增 `ExpenseOpKind`（按后缀归类）+ 徽标「后台作废 / 后台改 / 后台恢复」+ 显示后台填的 `reason`；
  服务端 `ExpenseCommitDto` 增加 `origin` / `reason`，后台动作作者显示「系统管理员」；
  `AdminOpsService.patchBill` 改状态时按语义写 `admin_revoke` / `admin_restore`。
- **仓库净化**：文档与注释里的测试宿舍名、邀请码、账号、内网 IP、本机绝对路径全部换成占位符；
  `local.properties` 承载私有地址；新增 `tools/check-clean.ps1` 做发布前扫描（0 命中才放行）。
- **后台学校名单逐条**：新增 `GET /api/v1/admin/schools/items`（类型 + 关键字 + 游标分页，单页 ≤200），
  页面加「高校 / 中学」分段、命中计数、复制校名、加载更多；2.6 万条不一次性下发。
- **视觉改版**：客户端换整套配色（云灰 `#F4F6FB` / 夜幕 `#12141A` + 靛蓝 `#4C6FFF`），加
  `AmbientBackdrop` 冷/暖双柔光渐变、`AppShapes`（卡片 22dp / 控件 14dp / 徽标 10dp / 全胶囊）、
  `AppCard` 统一卡片；所有 `Scaffold` 与 `SmallTopAppBar` 透明化让渐变透出。后台 `web/app.css` 同步
  改版（卡片 18dp、玻璃侧栏/顶栏、KPI 渐变数字、表格斑马 hover、细滚动条）。
- **验证**：`:server:installDist` 绿 + 8091 预览（学校名单接口 3308/25862 条、`q=北京` 命中 113 条）；
  端到端脚本跑通「注册 → 建房 → 记账 → 后台改 → 后台作废」，客户端 `GET /expenses` 得
  `status=revoked / lastOp=admin_revoke`，历史里 v2 `origin=admin`、v3 `op=admin_revoke`；
  `:app:assembleDebug` + 37 条单测绿；模拟器实机截图确认登录、首页、账单、详情（含「后台作废」徽标）。

## 上一期（P13 + 联调修复）交接摘要

- **信息架构收敛**：侧栏只留「宿舍与用户」「账单审计」，删掉重复的「宿舍 / 用户 / 账单」；旧链接
  `#/dorms`、`#/users` 自动落到宿舍与用户，`#/expenses` 落到账单审计。侧栏分三组：数据 / 开发 / 系统。
- **概览可点**：用户、宿舍、账单、邮箱验证码、审计事件五张 KPI 卡整卡可点；「近 14 天记账」跳账单审计，
  「最近审计」跳宿舍审计，「系统」卡右上角跳系统状态。
- **系统信息**：概览「系统」卡显示发行版 / 内核 / 终端（`web(sh)` · `/bin/bash`）/ 运行时长 / 容器 / 数据目录；
  系统状态页给全量（主机名、内核、架构、用户与主目录、工作目录、时区、locale、JVM、CPU、堆内存、
  系统运行时长、数据目录可写）；**数据文件带用途**（profiles / dorms / expenses / mail / admin_audit / dorm_events / secret.key），
  点一下直接在终端里打开所在目录。
- **接口实验室写清用途**：`EndpointCatalog` 为 85 条路由逐条登记「一句话用途 + 调用方（客户端 / 管理后台 / 运维）」，
  页面支持按路径 / 用途搜索；新增路由若忘记登记会显示黄色「未登记说明」。
- **Web 终端**：新增 `GET/POST /api/v1/admin/terminal`，在**服务端容器内**执行 shell 命令；
  cwd 跨命令保留、输出分流、200k 字符上限、10s 超时、stdin 立即关闭；每条命令写入 `admin_audit.json`
  （`terminal.exec`，输出不落库）。容器里没有 docker CLI，是容器内 shell 而不是宿主机。
- **验证**：`:server:installDist` 全绿；本机 8090 预览验证 `system` / `dataFiles` / 85 条接口说明全登记 / 终端
  `echo`、`cd`、`dir` 正常；容器内 `ls -la /data`、`uname -a` 正常；概览与系统页数据同源。
- **联调修复（未提交）**：App 里「发送验证码 / 登录」提示网络不可用。定位到本机 API 37 模拟器上
  `adb reverse` 数据通道不通（设备侧连上、host 收到 0 字节），且**应用 UID 访问 `10.0.2.2` 超时**（shell 可通）；
  改用宿主机 LAN IP 后正常。现在地址统一走 `local.properties` 的 `conest.apiBaseUrl`（本机私有、不入库），
  `AppConfig` 去掉 `10.0.2.2` 自动改写。实测 App 内 `GET /me → 200`、`POST /auth/login → 200`、
  `POST /auth/email/code → 200`（界面提示「验证码已发送，请查收邮箱」）。换网络后改 `local.properties` 那一行并重新 `assembleDebug`。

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
| P12 | **邮箱系统**（真实 SMTP / 捕获模式、6 位验证码、模板占位符、核对日志大框）、**宿舍与用户管理**（宿舍 UID、归档、拉人 / 移出 / 建号 / 禁用 / 重置密码）、**账单审计**（按宿舍分组、`admin_edit`、标签、`rewrite`、运营审计） | ✅ 完成 |
| P13 | **信息架构收敛**（侧栏去重、概览可点、数据文件带用途）、**接口用途说明**（85 条全登记）、**运行环境卡片**、**Web 终端**（容器内 shell，命令进审计） | ✅ 完成 |
| P14 | **地址单一来源**（`local.properties` 优先）、**远程作废/改账同步**（指纹轮询 + 回前台刷新）、**后台动作显示修正**（`ExpenseOpKind` + `origin/reason`）、**仓库净化 + 检查脚本**、**后台学校名单逐条列表**、**视觉改版**（云灰/夜幕 + 靛蓝 + 渐变 + 更大圆角） | ✅ 完成 |
| P15 | **后台口令鉴权**（登录页 + cookie + `X-Admin-Token` + `/health`）、**服务端内置头像（PNG）**、**文件直传 ≤5 MB**、**账单凭据附件**、**已还/未还/待确认 + 默认宿舍长垫付 + 收款码** | ✅ 完成 |
| P16 | **后台账号密码登录 + 账号管理（超管/普通管理员）**、**默认头像上传下发页**、**审计与 commit 可编辑/删除/清空**、**8 线程并发**、**离线缓存 + 待发队列**、**谁欠谁 + 催收 + Excel 还款列**、**服务端 16 条单测** | ✅ 完成 |
| P17 | **初始超管「每次启动重生成、只打日志、不落盘、不可删改」**、**后台上传区改拖拽/预览**、**还款 = 成员提交 → 垫付人审核**、**`GET /settlements/mine` + 还款页 + 主页还款卡（还款 / 查看订单）**、**服务端 23 条单测**、**`docs/server-deploy.md`** | ✅ 完成 |
| P18 | **多语言（简中 / 繁中 / EN，运行时切换）**、**设置页 + 关于（项目地址 / 开发者 Kernix）**、**注册确认密码**、**更新通道弹窗（可强制）**、**后台「客户端更新」页（登记版本 / 上传 APK / 外链 / GitHub 一键构建）**、**主页关于卡**、**学校名单分段间距修正**、**GitHub Actions 出包 + 版本 1.1.0** | ✅ 完成 |
| 修复 | 模拟器联调：`adb reverse` / `10.0.2.2` 都不可用 → 客户端改走宿主机 LAN IP | ✅ 完成 |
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
| `a6f129b` | P11 收尾：时间线竖线可见性修正 |
| `3c67d1f` | P11 文档总结：交接摘要与下一步候选（已推送） |
| `6eeebb1` | **P12 + P13**：邮箱系统、宿舍与用户管理、账单审计、Web 终端、接口用途说明、概览可点（已推送） |
| `eb8d993` | **P14–P16**：地址单一来源 / 远程作废同步 / 视觉改版 + 后台账号密码与账号管理 + 内置头像下发 + 凭据与还款 + 离线缓存 + 服务端单测（已推送） |
| `d473678` | 后台登录页去掉 Markdown 星号（已推送） |
| `9721468` | **P17**：还款改「成员提交 → 垫付人审核」+ 还款页/主页还款卡；初始超管每次启动重生成且不落盘；后台上传区重做；`docs/server-deploy.md`；仓库净化 0 命中（已推送） |
| P18 | 多语言 + 设置页 + 更新通道弹窗 + 后台「客户端更新」+ GitHub Actions 出包；`versionCode 2` / `1.1.0`；`README.en.md` + `docs/release-notes/1.1.0.md` |
| — | 已把 **1.1.0（code 2）** 发到本机服务端更新通道（`data/app_releases.json` + `data/apks/rel_312baff9.apk`）并挂了 GitHub Release `v1.1.0`；容器已升级到 `conest-server:0.14.0` |
| — | CI：`.github/workflows/android-release.yml` 在 GitHub 上实跑成功（run `46627715421`，产出 `CoNest-1.1.0-2.apk`）；仓库 Variables 里加了 `CONEST_API_BASE_URL` |
| — | P18.1：**1.1.1（code 3）** 已发到本机更新通道（`rel_2082d0fe`）并挂 GitHub Release `v1.1.1`；容器升级到 `0.15.0`；后台「立即构建」实测触发 run `46639461131`（success） |

## 关键事实

| 项 | 值 |
| --- | --- |
| 仓库结构 | `app/`（Android）· `server/`（Kotlin/JVM 服务端）· `shared/`（版本链与金额规则）· `docs/` · `tools/` + 根文档 |
| 包名 / 应用名 | `com.kernixdev.conest` / **CoNest** |
| 技术栈 | Kotlin 2.4.21 · AGP 9.5.3 · Gradle 9.9.2 · Compose BOM 2026.11.01 · Miuix 0.9.5-rc02 |
| SDK | compileSdk 37（minor 2）/ **minSdk 26** / targetSdk 37 |
| 网络 | Retrofit 3.0.0 · OkHttp 5.5.1 · kotlinx.serialization 1.13.0 |
| 服务端 | 纯 Kotlin/JVM + JDK `HttpServer`（零三方依赖）· JSON 落盘 `server/data/` · 文件落 `server/data/files/` · **134 条路由**（含 54 条 admin 接口）· Docker 部署 |
| 管理后台 | `server/src/main/resources/web/`（原生 HTML/CSS/JS，零 CDN）· `http://localhost:8080/` · 浅/深色 + **12 页**（新增「客户端更新」）· 侧栏三组（数据/开发/系统）· **账号密码登录**（`/login` + 内存会话 + HttpOnly cookie；脚本 `X-Admin-Session` / 运维 `X-Admin-Token`）· 表格/时间线/柱状图/日志控制台/Web 终端/学校名单/头像下发/账号管理/客户端更新 |
| 客户端更新 | **公开** `GET /api/v1/app/update?channel=&versionCode=` · `GET /api/v1/app/download/{id}.apk`；后台 `/api/v1/admin/app*` 8 条；元数据 `server/data/app_releases.json` + APK `server/data/apks/<id>.apk`（≤200 MB，自动 sha256）；强制更新 = 版本勾选 或 `minSupportedVersionCode` 下限；GitHub 构建读 `CONEST_GITHUB_REPO` / `CONEST_GITHUB_TOKEN` / `CONEST_GITHUB_WORKFLOW` / `CONEST_GITHUB_REF` |
| 多语言 | `res/values`（简中 440 条）· `res/values-en` · `res/values-zh-rTW`；切换靠 `AppPrefs`（SharedPreferences `conest.app`）+ `attachBaseContext` 包 `Configuration` + `Activity.recreate()`；文案里的省略号/占位符三份逐条对齐 |
| 文件与头像 | 内置头像 8 张（`server/image/AvatarPresets` 逐像素生成 PNG，公开可缓存）· 直传票 `POST /files/upload-ticket` → `PUT /files/{id}` → `GET /files/{id}?sig=`（单文件 ≤5 MB，元数据 `files.json`，本体 `data/files/`） |
| 还款口径 | 账单默认「未还」，`payerId` = 垫付人（不传就取宿舍长）· `settlement.status`：`unsettled / pending / settled` · **成员提交申请（`request`）→ 垫付人审核（`confirm` / `reject`）**，宿舍长不能代审核 · `GET /settlements/mine` 给主页还款卡与还款页 · 凭据与还款状态**不进版本链**，但都写宿舍审计 |
| 视觉规范 | 客户端：云灰底 `#F4F6FB`（深色 `#12141A`）+ 靛蓝 `#4C6FFF`（深色 `#7C93FF`）+ `AmbientBackdrop` 渐变 + 卡片 22dp / 控件 14dp / 徽标 10dp（`ui/theme/Shapes.kt`）；后台：卡片 18dp、玻璃侧栏与顶栏、KPI 渐变数字 |
| Web 终端 | `POST /api/v1/admin/terminal/exec` · 容器内 `sh -c` · cwd 保留 / 环境不保留 · 200k 输出上限 / 10s 超时 · 每条命令进 `admin_audit.json` |
| 邮箱系统 | `server/data/mail.json`（config / template / codes / logs）· 捕获模式默认 · SMTP `ssl`/`starttls`/`plain` · 模板占位符 10 个 · 日志上限 3000 条 |
| 运营审计 | `server/data/admin_audit.json`（append-only，before/after 快照）· `GET /api/v1/admin/audit-ops` |
| 客户端连服务端 | **只改一处**：`local.properties` 的 `conest.apiBaseUrl=http://<服务器IP>:8080/api/v1/`（本机私有、已 git 忽略；漏写 `/` 会自动补）。`gradle.properties` 里那份是入库的出厂默认值 `http://127.0.0.1:8080/api/v1/`。本机 API 37 模拟器上 `adb reverse` 数据通道不通、应用 UID 访问 `10.0.2.2` 会超时，所以模拟器与真机都直接用 LAN IP；换网络后改 `local.properties` 并重新 `assembleDebug` |
| 本机运行态 | Docker Desktop 29.6.2，容器 `conest-server`（镜像 **`conest-server:0.15.0`**，`--restart unless-stopped`，volume `conest-data` → `/data`），控制台 `http://localhost:8080/`（**134 条路由**，侧栏含「客户端更新」与底部「清空所有数据」）。**后台初始超管 `CoNest` 的密码每次启动重新生成、只打印在启动日志**（`docker logs conest-server 2>&1 \| grep -A5 初始超级管理员`），不落盘、不显示在任何页面、删不掉也改不了 —— 忘了就 `docker restart conest-server` 看新密码；需要常驻账号请在「账号管理」新建。`server/.env`（gitignored）里配了 `CONEST_ADMIN_TOKEN` 与 `CONEST_GITHUB_REPO/TOKEN/WORKFLOW/REF`（GitHub 一键构建用） |
| 本地存储 | DataStore 1.3.0（token）· filesDir（Mock 用户/宿舍/账单+commit 链/学期/头像/名单缓存） |
| 仓库 | `https://github.com/Linuxoid-cn/CoNest`（Private，`main`） |
| 构建 | `gradlew.bat :app:assembleDebug` · `:server:run` · `:shared:build`（JAVA_HOME 用 Android Studio 自带 JBR） |
| 单测 | `gradlew.bat :app:testDebugUnitTest`（纯 JVM，37 条，不需要模拟器） |
| 验证设备 | `emulator-5554`（Pixel 10 Pro AVD / API 37）；**软件渲染**，`gfxinfo` 不能代表真机帧率 |
| 版本 | versionName 1.1.0 / versionCode 2（P18 起；发版前改 `app/build.gradle.kts` 一处） |
| 设备当前状态 | `emulator-5554` 装的是最新 Debug APK，当前停在登录页；可用自建的联调账号登录（本地 `local.properties` 指向的服务器上自己注册的账号，例如 `you@example.com` / 你的密码）。测试宿舍名与邀请码不写进本文件（发布前会被清空） |
| 服务端演示数据 | **以 `/api/v1/admin/overview` 为准**（计数随你自己造的数据变）。本地 `server/data/`（Docker 是 volume）已被 git 忽略；要重新造数据直接用管理后台「宿舍与用户 / 账单审计」两页 |

## 必守约束（用户明确要求）

1. **不擅自增加功能**，新想法先问。
2. 按分期交付，一期可运行、可验证；不提前实现后续阶段。
3. 架构保持简单：`ui / data / 接口层` 分层，不引入 Hilt、多模块；新依赖必须先说明理由并登记 `libs.versions.toml`。
4. 深色模式不做开关，只跟随系统；UI 用 Miuix，不用 Material3。
5. 金额一律整数「分」，时间一律 ISO-8601 带时区，接口前缀 `/api/v1`。
6. 一个用户只能属于一个宿舍；宿舍人数不限。
7. UI 遵循 P14 的视觉规范：底色用 `AmbientBackdrop`、卡片用 `AppCard`、圆角走 `AppShapes`、
   小件优先用 `ui/common` 的 `Pieces` / `StatusCards`，不各写一套（见 [ARCHITECTURE.md](ARCHITECTURE.md) §7）。
8. **账单不能删除**：只能修改、作废、撤销作废；每次动作都追加 commit，历史与版本链一律保留。
9. **所有 commit 存在服务端**：客户端只读版本数据、只提交「账是什么」；服务端负责哈希、链头与 `verify`。
10. **修改/作废/恢复只允许宿舍长**（服务端另有管理权限）；创建者是默认宿舍长，可在宿舍页转让/移除成员/改名（群主式管理）。
11. **不做对账汇总**（本 App 的定位是水电费等日常分摊，不是 AA 结算工具）。
12. **改完自动提交**（2026-11-29 用户要求）：完成可交付的改动后直接 `git add -A` + `git commit`（Conventional Commits，
    中文 subject + 正文要点），提到「更新 GitHub / push」时提交后直接推送；推送前先跑 `tools/check-clean.ps1`（0 命中才推）。

## 下一步候选（等用户拍板，别自己开工）

> P12/P13 已交付用户点名的能力（邮箱系统、宿舍与用户管理、账单审计、Web 终端），P14 交付
> 「地址单一来源 / 远程作废同步 / 仓库净化 / 学校名单逐条 / 视觉改版」并出了全量体检报告
> （[docs/REVIEW-2026-11.md](docs/REVIEW-2026-11.md)）。**下面这些还没做，先等用户选：**

| # | 方向 | 需要先定的规则 / 备注 |
| --- | --- | --- |
| 0 | ~~**后台鉴权**（体检 P0-1）~~ | ✅ P15 已完成：`adminToken` + `/login` + cookie + `X-Admin-Token` |
| 1 | 服务端线程池（体检 P1-1） | 先修 `TerminalService` 的进程级 cwd 与 `MailService` 的冷却竞态 |
| 2 | 客户端离线缓存 + 待发队列（体检 P1-2） | 服务端幂等键已支持重放，补 DataStore/Room 即可 |
| 3 | 服务端自动化测试（体检 P1-4） | 把 smoke / P15 脚本的关键断言搬进 `server/src/test` |
| 4 | 还款增强（可选） | 分摊到人头的「谁欠谁多少」、一键催收通知、Excel 导出加「已还/未还」列 |
| 5 | 服务端真 WebSocket | `/realtime` 仍是 501；补上后客户端可关掉 12s 指纹轮询 |
| 4 | 邮件模板多套（注册 / 登录 / 重置各一份）+ 变量预览 | 当前一套模板三段；多套只需给 `template` 加 `purpose` 维度 |
| 5 | 验证码「收件箱」模拟页（后台直接读信、点链接完成验证） | 需要把 mail.json 的 logs 渲染成邮件列表 |
| 6 | 登录二步验证强制开关（服务端策略） | `POST /auth/login` 已支持带 `code`，缺的是「必须带」的策略位 |
| 4 | 邮件重试队列 + 退信处理 | 现在失败只落日志；加重试要有退避与上限 |
| 5 | 邮件重试队列 + 退信处理 | 现在失败只落日志；加重试要有退避与上限 |

其他技术方向（未排期）：服务端框架升级（JDK HttpServer → Ktor/Spring）、持久化 JSON → SQLite/Postgres、跨币种汇率、选校拼音全拼/城市筛选、类别自定义。

## 开工三步

1. 读本文件 → 读 [TODO.md](TODO.md) 确认是否有新任务/新缺陷；确认用户这次要的方向。
2. 涉及接口改动读 [docs/api.md](docs/api.md)（账单版本链再读 [docs/expense-versions.md](docs/expense-versions.md)）。
3. 改代码前看 [ARCHITECTURE.md](ARCHITECTURE.md) 的分层与陷阱；改完跑 `:app:assembleDebug` + `:app:testDebugUnitTest`，UI 改动在 AVD 上截图核对浅色/深色，再更新 [STRUCTURE.md](STRUCTURE.md) 与 [CHANGELOG.md](CHANGELOG.md)。
4. 推 GitHub 前跑 `tools/check-clean.ps1`（见 [docs/publish-clean.md](docs/publish-clean.md)），0 命中才 push。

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
| [docs/server-address.md](docs/server-address.md) | 操作 | 换服务器 / 换网络 / 连接不通时 | 地址机制或排查步骤变化时 |
| [docs/server-deploy.md](docs/server-deploy.md) | 操作 | 部署 / 升级 / 备份服务端容器时 | Docker 流程、超管密码规则、卷与端口变化时 |
| [docs/publish-clean.md](docs/publish-clean.md) | 操作 | 每次 push 到 GitHub 前 | 新增敏感文件类型时 |
| [docs/REVIEW-2026-11.md](docs/REVIEW-2026-11.md) | 体检 | 排期前先看 P0/P1 清单 | 每轮体检后追加/划掉 |
| [README.md](README.md) | 对外 | — | 能力/技术栈/构建方式变化时 |

## 记忆维护清单（完成一期后逐条过）

1. `PROJECT.md`：阶段表状态、最近提交、关键事实（版本/设备/设备数据状态）是否有变。
2. `TODO.md`：删掉已完成项，补下一期拆解与新发现的缺陷。
3. `CHANGELOG.md`：追加本期的「做了什么 / 怎么验证 / commit」。
4. `STRUCTURE.md`：新增或移动了文件就同步（可用 `git ls-files` 反向核对）。
5. `ARCHITECTURE.md` / `DECISIONS.md`：只在结构或决策真的变了才改，不重复已有内容。
6. `docs/api.md`：接口有增删改必须同步；否则代码与契约会漂移。

> 原则：只写结论、契约与验证方式；**不把聊天记录搬进记忆文件**。
