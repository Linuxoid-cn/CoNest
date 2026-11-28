# CHANGELOG — 分期变更与验收

> 层级：历史 · 更新：2026-11-28 · 何时改：每期完成时追加一段

> 每期一段：做了什么 / 怎么验证的 / 对应提交。细节看代码与 `docs/`，这里只留摘要。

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

## 文档体系（commit 待补）

- 建立项目记忆：`PROJECT.md` / `ARCHITECTURE.md` / `STRUCTURE.md` / `DECISIONS.md` / `TODO.md` / `CHANGELOG.md`。
