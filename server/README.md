# CoNest 服务端（零第三方依赖）

> **先看这里（2026-11 更新）**：本文件里 P0–P13 时代的部分描述已过时（例如「仪表盘无鉴权」「41/83 条路由」）。
> 现在的对接事实是：**122 条路由**、后台 `/` 与 `/api/v1/admin/**` **需要账号密码登录**（初始超管 `CoNest`
> 的密码每次启动重新生成、只打印在容器日志里），健康检查走公开的 `GET /api/v1/health`。
> 部署、升级、备份、排障请以 **[`docs/server-deploy.md`](../docs/server-deploy.md)** 为准；
> 接口契约以 **[`docs/api.md`](../docs/api.md)** 为准。

`docs/api.md` 那套契约（P0–P9）的**可跑实现**：JDK 17 自带的 `com.sun.net.httpserver.HttpServer`
+ `kotlinx.serialization.json`，数据落本地 JSON 文件，进程重启不丢。

- 入口：`com.kernixdev.conest.server.MainKt`（`server/build.gradle.kts` 的 `mainClass`）
- 共享规则来自 `:shared`：版本链哈希 `ExpenseChain`、金额/类别/分摊 `ExpenseValidation`（**服务端不重写哈希**）
- 不使用 Ktor / Spring / 数据库 / 连接池，构建只需要 JDK + 已缓存的 serialization

**本期（v0.12.0）在 51 条路由上新增 32 条，共 83 条**：

| 能力 | 新接口 |
| --- | --- |
| 邮箱系统（SMTP / 模板 / 日志） | `GET /api/v1/admin/mail`、`PUT .../config`、`PUT .../template`、`POST .../preview`、`POST .../test`、`POST .../code`、`GET .../logs`、`GET .../codes`、`DELETE .../codes/{id}`、`DELETE .../logs` |
| 宿舍管理（写操作） | `POST /api/v1/admin/dorms`、`GET/PATCH .../dorms/{id}`、`POST .../members`、`DELETE .../members/{userId}`、`POST .../leader`、`POST .../invite` |
| 用户管理（写操作） | `POST /api/v1/admin/users`、`GET/PATCH .../users/{id}`、`POST .../password`、`POST .../dorm` |
| 账单审计 | `GET /api/v1/admin/ledger`、`GET .../ledger/{dormId}`、`GET .../expenses/{id}`、`PATCH .../expenses/{id}`、`POST .../revoke|restore|rewrite|tags`、`GET .../audit-ops` |

另外：`POST /auth/email/code` 现在**真实签发 6 位验证码**（SMTP 或捕获模式，见 `docs/api.md` §11），
注册 / 登录带 `code` 时真实核对；新增 `server/data/mail.json` 与 `admin_audit.json`，
`dorms.json` 加 `uid / archived / note`，`profiles.json` 加 `disabled / lastLoginAt`，
`expenses.json` 加 `tags / adminPatchCount / adminEditedAt` 与 commit 的 `origin / reason / rewritten`。

---

## 1. 目录

```
server/
├── build.gradle.kts                     # 已存在（mainClass 固定、resources 引用 app/src/main/assets）
├── config/application.properties        # 端口 / 监听地址 / 数据目录 / token 有效期
├── data/                                # 运行时自动创建，已在 .gitignore 里（删掉即重置）
│   ├── profiles.json                    # 用户表（PBKDF2 密码摘要 + 禁用 / 最近登录）
│   ├── dorms.json                       # 宿舍、成员、邀请码（含有效期）、宿舍长、多学期、uid / 归档
│   ├── dorm_events.json                 # 宿舍管理审计日志（append-only）
│   ├── expenses.json                    # 账单快照 + 版本链（全部 commit + 标签 / 后台改动标记）
│   ├── mail.json                        # 邮件系统：SMTP 配置 / 模板 / 验证码 / 日志
│   ├── admin_audit.json                 # 运营后台操作留痕（append-only，before/after）
│   ├── idempotency.json                 # Idempotency-Key → 账单 id（24h）
│   └── secret.key                       # 令牌 HMAC 密钥（重启后旧 token 仍有效）
├── scripts/smoke.ps1                    # 冒烟脚本（115 项断言，见 §8）
├── Dockerfile                           # 多阶段镜像：jdk 构建 → jre 运行（本期新增）
├── docker-compose.yml                   # 一条命令起容器 + 数据卷（本期新增）
├── .dockerignore                        # 排除 build/、data/、*.log
├── Dockerfile.dockerignore              # 构建上下文是仓库根时生效（同上排除项）
├── run.ps1                              # 本机一键 :server:run，先打印仪表盘地址（本期新增）
└── src/main/kotlin/com/kernixdev/conest/server/
    ├── Main.kt                          # 读配置 → 装配 → 启动 HttpServer → 优雅退出
    ├── config/ServerConfig.kt           # application.properties / classpath 兜底 / -D 覆盖
    ├── auth/TokenService.kt             # 无状态 token：HMAC + 过期戳，服务端不存会话
    ├── http/
    │   ├── ApiCodes.kt                  # 错误码 + 业务码 → HTTP 状态码（新增 2004）
    │   ├── ApiJson.kt                   # Json 配置、统一响应包、okBody/okElement/okNull/okEmptyObject
    │   ├── ApiException.kt              # 业务失败（抛它 = 失败响应）
    │   ├── Dtos.kt                      # 出参/入参 DTO（字段与客户端逐一对齐）
    │   ├── RequestContext.kt            # 路径/查询参数、请求体、当前登录用户、HTML 响应类型
    │   ├── Router.kt                    # 路由匹配 + 异常翻译 + 请求日志 + 路由表导出
    │   └── Routes.kt                    # 41 条接口注册
    ├── store/                           # 内存 + JSON 原子落盘
    │   ├── StoreFiles.kt                # .tmp → 原子替换
    │   ├── UserIds.kt                   # 邮箱 → u_<sha256 前 16 位>
    │   ├── ProfileStore.kt              # 用户表 + 密码校验
    │   ├── DormStore.kt                 # 宿舍/成员/邀请码有效期/多学期（含老数据迁移）
    │   ├── DormEventStore.kt            # 审计日志（append-only，只有 append 能写）
    │   ├── ExpenseStore.kt              # 账单 + commit 链（契约排序）
    │   └── IdempotencyStore.kt          # 24h 幂等表
    └── service/
        ├── AuthService.kt               # 验证码/注册/登录/刷新/登出
        ├── MeService.kt                 # 资料、头像预设（stub）、上传票据（stub）
        ├── DormService.kt               # 建房/加入/改名/移除成员/转让/多学期/邀请码 TTL/审计
        ├── ExpenseService.kt            # 列表/新建/编辑/作废/恢复/历史/校验/统计（支持 termId）
        ├── AdminService.kt              # 仪表盘 HTML + /admin/overview（本期新增）
        └── SchoolService.kt             # 从 classpath 读 schools_middle.json / universities.json
```

---

## 2. 怎么跑

前置：JDK 17+（Android Studio 自带 JBR 就够）。每开一个新终端先设 `JAVA_HOME`：

```powershell
$env:JAVA_HOME = "$env:LOCALAPPDATA\android-toolchain\android-studio\jbr"
cd <仓库根>
```

### 方式 A：Gradle 直接跑（开发常用）

```powershell
.\gradlew.bat :server:run
# 或者（等价，多打印仪表盘地址）
.\server\run.ps1
```

> `:server:run` 的工作目录是 `server/`，配置里的相对 `dataDir` 仍按**仓库根**解析，
> 所以数据照样落在 `<仓库根>\server\data`。

### 方式 B：打成可执行分发再启动（推荐给联调 / 容器化同款）

```powershell
.\gradlew.bat :server:installDist
.\server\build\install\server\bin\server.bat
```

### 方式 C：直接 java -cp（不经过 Gradle，配合后台启动）

```powershell
& "$env:JAVA_HOME\bin\java.exe" -Dconest.port=8080 `
    -cp "server\build\install\server\lib\*" com.kernixdev.conest.server.MainKt
```

启动日志（真实输出）：

```
CoNest 服务端已启动
  接口前缀  http://127.0.0.1:8080/api/v1
  仪表盘    http://127.0.0.1:8080/  （浏览器直接打开，10 秒自动刷新）
  数据目录  <仓库根>\server\data
  配置来源  文件 <仓库根>\server\config\application.properties
  令牌有效期 720 分钟（refreshToken 30 天）
  已注册接口 41 条；请求单线程串行处理
  按 Ctrl+C 停止
```

### 仪表盘（默认浏览器打开 localhost 就能看）

浏览器直接访问 **<http://127.0.0.1:8080/>**：自包含 HTML（内联 CSS，不引外部 CDN），中文，每 10 秒自动刷新：

- 标题 `CoNest Server` + 版本 `v0.10.0`、启动时间、运行时长、端口 / 监听地址；
- 计数：用户数、宿舍数、账单数、commit 总数、审计事件数；
- 最近 20 条审计事件（时间 / 类型 / 操作人 / 目标 / 详情）；
- 路由表（方法 + 路径，共 41 条）；
- 账号 / 宿舍 / 账单 / 审计等存储文件的路径与大小。

同一份数据的 JSON 版本：`GET /api/v1/admin/overview`（**无鉴权**，字段与页面同源同值）。

> ⚠️ `/` 与 `/api/v1/admin/overview` **没有鉴权**：只适合本机 / 内网。
> 默认监听 `127.0.0.1`；对外提供服务时请在网关层挡住这两个路径（或只暴露 `/api/v1` 前缀）。

停止：`Ctrl+C` 触发 shutdown hook（`server.stop(1)` → 线程池关闭）。
强杀（`taskkill /F`）也不会写坏数据：所有落盘都是「先写 `.tmp` 再原子替换」。

---

## 3. 配置

`server/config/application.properties`：

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `port` | `8080` | 监听端口，可被 `-Dconest.port=` 覆盖 |
| `host` | `127.0.0.1` | 监听地址；真机联调改 `0.0.0.0`（容器里由 `JAVA_OPTS` 覆盖） |
| `dataDir` | `server/data` | 数据目录；相对路径按**仓库根**解析 |
| `tokenTtlMinutes` | `720` | accessToken 有效期（分钟）；refreshToken 固定 30 天 |
| `adminToken` | 空 | **后台口令**（P15）：空 = 不启用鉴权；填了就要口令才能进 `/` 与 `/api/v1/admin/**`。<br>也可用 `-Dconest.adminToken=` 或环境变量 `CONEST_ADMIN_TOKEN`。浏览器登录后写 HttpOnly cookie `conest_admin`；脚本用 `X-Admin-Token` 头 |

> 后台口令存在 `server/.env`（`CONEST_ADMIN_TOKEN=…`，已被 `.gitignore` 忽略），`docker compose` 会读它。
> 改口令 = 所有已登录的浏览器立刻失效。

查找顺序：`-Dconest.config=<路径>` → 工作目录 `config/application.properties`
→ 工作目录 `server/config/application.properties` → `classpath:/application.properties` → 内置默认值。
单项还能用 `-Dconest.port=8081` / `-Dconest.dataDir=D:\tmp\conest` 之类临时覆盖。

重置数据：删掉 `server/data`（下次启动自动重建）。
`profiles.json` 的密码是 PBKDF2 摘要（每用户独立盐），不存明文。

---

## 4. 接口

前缀 `/api/v1`；统一响应包：

```json
{"code":0,"message":"ok","data":{},"requestId":"req_1a2b3c4d5e6f"}
```

`code != 0` 是业务失败，HTTP 状态码同时语义化。除 `GET /schools/*`、`POST /auth/*`、
`GET /`、`GET /api/v1/admin/overview` 外都需要 `Authorization: Bearer <accessToken>`。

### 4.1 认证

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/auth/email/code` | `{email,purpose}` → `{cooldownSeconds:60}`；60s 内重发 → `1006`（带剩余秒数） |
| POST | `/auth/register` | `{email,nickname,password,code}` → 会话；验证码固定 `123456`；已注册 → `1002` |
| POST | `/auth/login` | `{email,password,code?}` → 会话；`error@conest.local` 固定 `1004` |
| POST | `/auth/refresh` | `{refreshToken}` → 新会话 |
| POST | `/auth/logout` | `data:null` |

令牌格式（自定，服务端不存会话）：

```
a1.<base64url(MeDto JSON)>.<过期毫秒戳>.<HmacSHA256(secret, "a1.payload.过期戳")>
```

`r1.…` 是 refreshToken，类型前缀不同，两种令牌互不通用；签名覆盖过期时间，客户端改不了。

### 4.2 个人资料 / 被移除提示

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/me` | 用户资料（以服务端用户表为准） |
| PATCH | `/me` | `{nickname?,avatarUrl?,school?}`，`null`/缺省 = 不改 |
| GET | `/me/removed` | **本期新增**：我被谁从哪个宿舍移除了（最近 5 条，倒序） |
| GET | `/avatars/presets` | 4 条固定地址（**stub**） |
| POST | `/files/upload-ticket` | `{purpose,contentType,sizeBytes}`；`<=0` 或 `>5MB` → `4001`（**stub**） |

`GET /me/removed`：

```json
{ "items": [ { "dormId": "dorm_e64db…", "dormName": "冒烟宿舍B座174157",
               "removedAt": "2026-11-28T17:41:58.773326300+08:00", "removedBy": "smoke-a-174157" } ] }
```

- 数据来自审计日志里 `type = dorm.member_removed` 且 `targetId` = 自己的事件；
- **不要求当前有宿舍**（被移除的人正好没有宿舍，这正是它存在的意义）；
- 没有记录 → `items: []`（不是错误）。

### 4.3 宿舍

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/dorms` | `{name}` → `DormDto`，创建者 = 宿舍长；已在宿舍 → `2001`；记 `dorm.created` |
| POST | `/dorms/join` | `{inviteCode}`；码不存在 `2002`、**码已过期 `2004`**、已在宿舍 `2001` |
| GET | `/dorms/current` | 没有宿舍 → `2003` |
| PATCH | `/dorms/current` | `{name}` 改名；只有宿舍长（`3005`）；空/超 20 字 `1001`；记 `dorm.renamed` |
| GET | `/dorms/current/members` | `{items:[{id,nickname,avatarUrl,joinedAt}]}`，`joinedAt` 升序、同时间按 `id` |
| DELETE | `/dorms/current/members/{memberId}` | 移除成员：只有宿舍长（`3005`）；移除自己 `1001`；不是成员 `3004`；记 `dorm.member_removed` |
| POST | `/dorms/current/leader` | `{memberId}` 转让宿舍长；非现任宿舍长 `3005`；转给自己 `1001`；记 `dorm.leader_transferred` |
| PATCH | `/dorms/current/invite` | **本期新增**：`{ttlSeconds}` 设置邀请码有效期，见下 |
| GET | `/dorms/current/term` | 兼容旧接口：返回「当前学期」（`endDate` 最晚的一份），未配置 → 空串字段 |
| PUT | `/dorms/current/term` | 兼容旧接口：更新「当前学期」，没有则创建 |
| GET | `/dorms/current/terms` | **本期新增**：全部学期，`startDate` 升序 |
| POST | `/dorms/current/terms` | **本期新增**：新增一份学期 |
| PATCH | `/dorms/current/terms/{id}` | **本期新增**：部分字段更新 |
| DELETE | `/dorms/current/terms/{id}` | **本期新增**：删除一份学期，`data:{}` |
| GET | `/dorms/current/audit` | **本期新增**：宿舍管理审计（只读，没有写接口） |

`DormDto`（本期新增三个邀请码字段，其余不变）：

```json
{ "id":"dorm_e64db0eb9a5c4b67","name":"冒烟宿舍174157","inviteCode":"T45RH4",
  "inviteCodeIssuedAt":"2026-11-28T17:41:58.407828300+08:00",
  "inviteCodeTtlSeconds":null,"inviteCodeExpiresAt":null,
  "memberCount":1,"createdAt":"…","role":"leader","leaderId":"u_d537…","leaderName":"smoke-a-174157" }
```

- `inviteCodeIssuedAt`：签名时间，`PATCH /dorms/current/invite` 时以**当前时间**重新签发；
- `inviteCodeTtlSeconds`：`null` = 永久有效（老宿舍也是永久）；
- `inviteCodeExpiresAt` = `issuedAt + ttl`，`null` = 永久；客户端直接判断它即可。

**邀请码有效期** `PATCH /dorms/current/invite`：

```http
PATCH /api/v1/dorms/current/invite
{ "ttlSeconds": 86400 }
```

- 只有宿舍长（`3005`）；`ttlSeconds = null` = 永久；否则必须是 `0 < ttl ≤ 315 360 000`（10 年），否则 `1001`；
- 设置后 `inviteCodeIssuedAt = now`，**邀请码字符串不变**（同一张码重新计时）；
- 记一条 `dorm.invite_ttl_changed`（`detail` = `ttlSeconds=86400` / `ttlSeconds=null（永久）`）；
- `POST /dorms/join` 遇到「码存在但已过期」→ `2004`「邀请码已过期，请向宿舍长要新码」；码不存在仍是 `2002`。

被移除的人不再属于该宿舍（其 `GET /dorms/current` → `2003`），但历史账单与版本链完整保留，
且能在 `GET /me/removed` 看到自己被移除的记录。

### 4.4 多学期

一个宿舍可以有**多份**学期（比如第一学期 + 第二学期），统计时用 `termId` 选具体哪一份。

```http
GET  /api/v1/dorms/current/terms          → { "items":[ TermDto, … ] }   # startDate 升序
POST /api/v1/dorms/current/terms          { "name","startDate","endDate" } → TermDto
PATCH /api/v1/dorms/current/terms/{id}    { "name"?,"startDate"?,"endDate"? } → TermDto
DELETE /api/v1/dorms/current/terms/{id}   → data:{}
```

`TermDto`：

```json
{ "id":"term_a3131a61","name":"第一学期","startDate":"2026-09-01","endDate":"2027-01-31",
  "updatedAt":"2026-11-28T17:41:59.723025800+08:00","updatedBy":"u_b4a768c44e4d2622" }
```

- `id` 由服务端生成：`term_<uuid8>`；
- 校验（与旧单学期一致）：`startDate < endDate`、跨度 ≤ 400 天、`name` 1–20 字 → 否则 `1001`；
- **写操作只有宿舍长**（否则 `3005`）；`PATCH` / `DELETE` 找不到该学期 → `1001`「学期不存在」；
- `PATCH` 只改出现的字段（`null`/缺省 = 不改）；没有实际变化时不写盘、不记审计；
- `DELETE` 成功返回 `data:{}`（不是 `null`）；
- 每次写入都记一条审计：`term.created` / `term.updated` / `term.deleted`。

**旧接口兼容**（客户端老版本仍可用）：

- `GET /dorms/current/term` 返回「当前学期」= `endDate` 最晚的那一份（同 `endDate` 再比 `startDate`、`id`）；
  一份都没有 → 全空串的 `TermDto`（**不是 `data:null`**，老客户端据此显示「还没设置」）；
- `PUT /dorms/current/term` 更新「当前学期」，没有则创建（`id` 不变，不会新增第二份）；
  **刻意保持老语义**：老接口原本不校验宿舍长，这里不改行为（避免老客户端突然 403），
  强制「只有宿舍长」的是新的 `POST/PATCH/DELETE /dorms/current/terms`。

**统计区间**：

```http
GET /api/v1/expenses/summary?period=term&termId=term_a3131a61&tz=Asia/Shanghai
```

- `termId` 缺省 = 当前学期；
- 给了 `termId` 但本宿舍没有这份学期 → `1001`「学期不存在」（**不会**悄悄回落到本月）；
- 一份学期都没有（且没给 `termId`）→ 回落本月 + `fallback:true`（沿用旧行为）；
- 已作废的账仍不计入。

老数据迁移（`dorms.json`）：单学期时代的 `term` 字段在**加载时**迁移成一份 `terms`（自动补 `term_<uuid8>`），
之后写回文件里只剩 `terms`，`term` 不再出现。

### 4.5 宿舍管理审计

```http
GET /api/v1/dorms/current/audit?limit=50&cursor=<idx:n>&type=dorm.renamed
```

```json
{ "items": [
    { "id":"evt_9126cfab6f3c","dormId":"dorm_e0d6…","dormName":"学期宿舍B174157",
      "type":"dorm.member_removed","actorId":"u_b4a7…","actorName":"smoke-c-174157",
      "targetId":"u_e2ee…","targetName":"smoke-d-174157",
      "detail":"移除了成员 smoke-d-174157","createdAt":"2026-11-28T17:42:02.198025300+08:00" } ],
  "nextCursor": null }
```

- **append-only**：只有业务写操作能追加，服务端**没有**修改 / 删除接口，客户端只读；
- 事件类型固定 8 种：`dorm.created` / `dorm.renamed` / `dorm.leader_transferred` /
  `dorm.member_removed` / `dorm.invite_ttl_changed` / `term.created` / `term.updated` / `term.deleted`；
- `detail` 是人类可读补充：改名 `"旧名" -> "新名"`、有效期 `ttlSeconds=86400`、学期 `第一学期 2026-09-01 ~ 2027-01-31`；
- 顺序 `createdAt` 倒序（同一时间按写入顺序倒序，分页稳定）；`limit` 1–100（默认 50），游标 `idx:<offset>`；
- 只有本宿舍成员能读：没有宿舍 / 已被移除 → `2003`；
- 事件里额外带 `dormId` / `dormName`（按宿舍隔离 + 被移除提示要回显「哪个宿舍」，宿舍改名后历史记录不跟着变）。

### 4.6 账单

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/expenses?limit&cursor&tz` | `occurredAt`↓ → `createdAt`↓ → `id`↓；`limit` 1–100；`cursor=idx:<offset>` |
| POST | `/expenses` | `Idempotency-Key` 24h 去重；写 `version=1` 的创世 commit |
| GET | `/expenses/{id}` | 别的宿舍的账 → `3001` |
| PATCH | `/expenses/{id}` | `{expectedVersion,...}`；只有宿舍长 `3005`；已作废 `3006`；版本不符 `3002` |
| POST | `/expenses/{id}/revoke` | `{expectedVersion}` → 追加 `op=revoke`、`fields=[]` |
| POST | `/expenses/{id}/restore` | `{expectedVersion}` → 追加 `op=restore`、`fields=[]`；没作废 `1001` |
| GET | `/expenses/{id}/history?limit&cursor&order=asc\|desc` | 默认 version 倒序 |
| GET | `/expenses/{id}/verify` | `{valid,checkedVersions,brokenAtVersion}` |
| GET | `/expenses/summary?period=day\|week\|month\|year\|term&termId&tz` | 按币种汇总；作废不计入；`week` 周一为起点 |

`change.fields` 只记**实际变化**的字段（含 `category` / `splitMemberIds`），无变化不写 commit；
`version` / `hash` / `prevHash` / `authorId` / `createdAt` 由服务端生成，请求体里出现 → `1001`。

### 4.7 学校名单

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/schools/catalog` | `{version:2,middleCount:25862,universityCount:3308,updatedAt}` |
| GET | `/schools/middle` | 原始数组（25 862 条，`name/province/city/initial`） |
| GET | `/schools/university` | 原始数组（3 308 条） |

名单从 classpath 读（`server/build.gradle.kts` 把 `app/src/main/assets` 加进了 resources），
仓库里不存第二份。

### 4.8 实时通道

`GET /api/v1/realtime` → **HTTP 501**（WebSocket 不在本期范围，客户端仍走 `MockRealtimeClient`）。

### 4.9 仪表盘（无鉴权）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/` | 自包含 HTML 仪表盘（中文，内联 CSS，`<meta refresh>` 10 秒） |
| GET | `/api/v1/admin/overview` | 同一份数据的 JSON |
| GET | `/favicon.ico` | 空响应（浏览器自动请求，避免每 10 秒一条 404 日志） |

`/` 与 `/api/v1/...` 段数不同，路由是整段匹配，不会被前缀路由吞掉。

`GET /api/v1/admin/overview` 的真实返回（字段自定，与页面同源同值）：

```json
{"code":0,"message":"ok","data":{
  "version":"0.10.0",
  "startedAt":"2026-11-28T17:39:26.258036700+08:00",
  "now":"2026-11-28T17:42:05.393991900+08:00",
  "uptimeSeconds":159,"uptime":"2 分 39 秒",
  "host":"127.0.0.1","port":8080,"dataDir":"<仓库根>/server/data",
  "counts":{"users":13,"dorms":5,"expenses":6,"commits":14,"auditEvents":46},
  "recentEvents":[{"id":"evt_9126cfab6f3c","dormId":"dorm_…","dormName":"示例宿舍B",
     "type":"dorm.member_removed","actorId":"u_…","actorName":"smoke-c-…",
     "targetId":"u_…","targetName":"smoke-d-…","detail":"移除了成员 smoke-d-…",
     "createdAt":"2026-11-28T17:42:02.198025300+08:00"}, {
     "…":"最近 20 条，倒序"}],
  "routes":[{"method":"GET","path":"/"},{"method":"GET","path":"/api/v1/me"}, {
     "…":"41 条 method + path"}],
  "stores":[{"name":"profiles.json","path":"…\\profiles.json","sizeBytes":4236,"exists":true}, {
     "…":"dorms/dorm_events/expenses/idempotency/secret.key"}]
},"requestId":"req_…"}
```

### 4.10 错误码

| code | HTTP | 含义 |
| --- | --- | --- |
| 1001 | 400 | 参数不合法（含「学期不存在」） |
| 1002 | 409 | 邮箱已注册 |
| 1003 | 400 | 验证码错误或过期 |
| 1004 | 401 | 邮箱或密码错误 |
| 1005 | 401 | accessToken 失效 |
| 1006 | 429 | 验证码发送过于频繁（`data.cooldownSeconds`） |
| 2001 | 409 | 已在宿舍 |
| 2002 | 404 | 邀请码无效 |
| 2003 | 404 | 没有宿舍 |
| **2004** | **410** | **邀请码已过期**（码有效但超过宿舍长设置的有效期） |
| 3001 | 404 | 账单不存在 |
| 3002 | 409 | 版本冲突（`data.latestVersion` / `data.latestHeadHash`） |
| 3003 | 400 | 金额不合法 |
| 3004 | 400 | 付款人/分摊成员不是本宿舍成员 |
| 3005 | 403 | 不是宿舍长 |
| 3006 | 409 | 账单已作废 |
| 4001 | 400 | 上传票据失效 |
| 5000 | 500 | 服务端内部错误 |

未知路径 → HTTP 404；未捕获异常 → 5000（堆栈打到 stderr，客户端只看到通用文案）。

> `docs/api.md` §1.1 还没有 `2004`（那份文件本期不动），以本表为准；`410 Gone` 表示「资源曾经存在但已失效」。

---

## 5. 存储与实现要点

- **金额一律整数「分」**，时间一律 `OffsetDateTime.now().toString()`（ISO-8601 带时区）。
- **请求单线程串行处理**（`Executors.newSingleThreadExecutor`）+ `@Synchronized` 存储方法：
  写操作天然互斥，不会并发写坏 JSON。
- **落盘原子化**：写 `<file>.tmp` 再 `ATOMIC_MOVE` 替换，崩溃不会留半截 JSON。
- **审计 append-only**：`DormEventStore` 只有 `append()` 会写文件，没有 update / delete 方法。
- **版本链全部走 `:shared`**：`ExpenseChain.CREATE_FIELDS` / `GENESIS_PREV_HASH` / `hash()` / `verify()`，
  服务端只负责决定「这一版改了什么」，不自己拼 canonical。
- **幂等**：`Idempotency-Key` → 账单 id，落 `idempotency.json`，24h 内重放返回首次结果。
- **用户 id 确定性**：`u_` + `sha256(邮箱)` 前 16 位 hex，令牌/成员/账单三处天然一致。

`dorms.json`（多学期 + 邀请码有效期，真实结构；`terms` 可多份）：

```json
{"dorms":[{"id":"dorm_legacy00000001","name":"老宿舍","inviteCode":"ABC234",
  "createdAt":"2026-09-01T10:00:00+08:00",
  "memberEmails":["legacy@conest.local"],
  "joinedAt":{"legacy@conest.local":"2026-09-01T10:00:00+08:00"},
  "terms":[{"id":"term_73119262","name":"第一学期","startDate":"2026-09-01",
            "endDate":"2027-01-31","updatedAt":"2026-09-01T10:05:00+08:00",
            "updatedByEmail":"legacy@conest.local"}],
  "leaderEmail":"legacy@conest.local",
  "inviteCodeIssuedAt":"2026-11-28T17:42:35.952272+08:00",
  "inviteCodeTtlSeconds":3600}],
 "assignments":{"legacy@conest.local":"dorm_legacy00000001"}}
```

`dorm_events.json`（append-only，`dormId`/`dormName` 是本期补的定位字段）：

```json
{"events":[{"id":"evt_…","dormId":"dorm_…","dormName":"示例宿舍B",
  "type":"dorm.member_removed","actorId":"u_…","actorName":"smoke-c-…",
  "targetId":"u_…","targetName":"smoke-d-…",
  "detail":"移除了成员 smoke-d-…","createdAt":"2026-11-28T17:42:02.198025300+08:00"}]}
```

`expenses.json` 结构（真实样例，`commits` 截断）：

```json
{"expenses":[{
  "id":"exp_17958572817801a28bb","dormId":"dorm_13a66b334b8f46aa",
  "amountMinor":4000,"currency":"CNY","note":"外卖",
  "payerEmail":"smoke-a-171441@conest.local",
  "occurredAt":"2026-11-28T17:14:41+08:00",
  "createdAt":"2026-11-28T17:14:41.780565900+08:00",
  "updatedAt":"2026-11-28T17:14:42.012271400+08:00",
  "version":5,"headHash":"sha256:c5fdd3d6e9c0ce7ee3e89cb9df18c0d4d0621e1daab602c429c6bbee28427e0c",
  "authorEmail":"smoke-a-171441@conest.local",
  "category":"meal","splitEmails":["smoke-a-171441@conest.local","smoke-b-171441@conest.local"],
  "status":"active","lastOp":"edit",
  "commits":[{"version":1,"hash":"sha256:687d95…","prevHash":"sha256:0000…","authorEmail":"…",
              "createdAt":"…","op":"create",
              "fields":["amountMinor","currency","note","occurredAt","payerId"],
              "amountMinor":3200,"currency":"CNY","note":"外卖","occurredAt":"…","payerId":"u_eff4e6e9475ba447"}]}]}
```

---

## 6. Docker / Linux 部署

`server/Dockerfile` 是多阶段构建：

1. **构建阶段** `eclipse-temurin:17-jdk`：只拷 `settings.gradle.kts` / `build.gradle.kts` /
   `gradle.properties` / `gradle/` / `gradlew*` / `shared/` / `server/` / `app/src/main/assets/`（学校名单），
   然后 `./gradlew :server:installDist --no-daemon`（**不加 `--offline`**，容器里首次构建需要联网拉依赖）；
2. **运行阶段** `eclipse-temurin:17-jre`：只拷 `server/build/install/server`（`bin/` + `lib/*.jar`），
   `EXPOSE 8080`、`VOLUME /data`、非 root（uid 10001）运行，
   默认 `-Dconest.dataDir=/data -Dconest.host=0.0.0.0`，
   `HEALTHCHECK` 打 `GET /api/v1/admin/overview`。

> **构建上下文是仓库根，不是 `server/`**：Dockerfile 需要 `settings.gradle.kts`、`gradle/`、
> `shared/`、`app/src/main/assets/`，只把 `server/` 当上下文根本凑不齐。
> 所以 `docker-compose.yml` 写的是 `build: { context: .., dockerfile: server/Dockerfile }`
> （等价的手工命令：在仓库根执行 `docker build -f server/Dockerfile -t conest-server .`）。
> 排除项两份都给了：`server/.dockerignore`（上下文是 `server/` 时）与
> `server/Dockerfile.dockerignore`（上下文是仓库根时，BuildKit 优先读它）。

### Linux 上三条命令

```bash
# 在仓库根执行（compose 文件在 server/ 下）
cd server
docker compose up -d --build      # 构建 + 后台启动（首次会下依赖，几分钟）
docker compose logs -f            # 跟日志；看到「CoNest 服务端已启动 … 已注册接口 41 条」即可
docker compose down               # 停止并删除容器（数据卷 conest-data 保留）
```

浏览器/curl 验证：

```bash
curl -s http://127.0.0.1:8080/api/v1/admin/overview | head -c 400
open http://127.0.0.1:8080/       # 仪表盘
curl -s http://127.0.0.1:8080/api/v1/schools/catalog
```

容器/卷：

```bash
docker ps --filter name=conest-server
docker volume inspect conest-data     # 宿主机路径：/var/lib/docker/volumes/conest-data/_data
docker compose exec conest-server ls -l /data
```

### 数据卷与备份

所有运行时数据都在 `/data`（= 命名卷 `conest-data`）：
`profiles.json` / `dorms.json` / `dorm_events.json` / `expenses.json` / `idempotency.json` / `secret.key`。
`secret.key` 决定「旧 token 还能不能用」，**备份/迁移时一起带走**。

```bash
# 1) 备份整个数据卷到当前目录的 backup/（容器不用停，JSON 都是原子替换写的）
mkdir -p backup
docker run --rm -v conest-data:/data -v "$PWD/backup:/backup" alpine \
  sh -c 'cp -a /data/. /backup/ && ls -l /backup'

# 2) 只备份审计日志（append-only，最需要单独留档）
docker compose cp conest-server:/data/dorm_events.json ./backup/dorm_events.json
#    或： docker run --rm -v conest-data:/data -v "$PWD:/backup" alpine cp /data/dorm_events.json /backup/

# 3) 恢复：先停容器，再回灌，再启动
docker compose down
docker run --rm -v conest-data:/data -v "$PWD/backup:/backup" alpine \
  sh -c 'cp -a /backup/. /data/'
docker compose up -d
```

> `dorm_events.json` 是 **append-only** 审计：服务端不会改/删它，
> 但**管理员可以直接改文件**（这份实现的诚实边界，与 `docs/expense-versions.md` §6 的「外部锚定」同理）。
> 想更强就定期把整份文件拷贝到只写介质 / 外部存储。

定时备份（宿主机 cron，每天 03:10）：

```cron
10 3 * * * cd /opt/CoNest/server && docker run --rm -v conest-data:/data -v /opt/conest-backup:/backup alpine sh -c 'cp -a /data/. /backup/$(date +\%F)/' 
```

> 本机（Windows）只验证了 `docker --version`（CLI 存在）与 `docker compose config`（语法/路径正确），
> **没有真的 `docker build`**（Docker Desktop 守护进程未必在跑）。

### Windows 本机

```powershell
.\server\run.ps1                 # 等价 :server:run，先打印仪表盘地址
```

---

## 7. 怎么切客户端（Mock → 本服务端）

改根 `gradle.properties` 两行，业务代码零改动：

```properties
conest.mockApi=false
conest.apiBaseUrl=http://10.0.2.2:8080/api/v1/
```

- `10.0.2.2` 是 Android **模拟器**访问宿主机的地址；真机联调改成电脑的局域网 IP，
  同时把 `server/config/application.properties` 的 `host` 改成 `0.0.0.0`。
- `apiBaseUrl` **必须以 `/` 结尾**（Retrofit 相对路径的拼接要求）。
- 验证码固定 `123456`（Mock 阶段不发真实邮件）。
- 未注册邮箱 + 合法密码可直接登录（沿用 Mock 联调行为，见 §8）。

---

## 8. 已验证

### 8.1 构建

```powershell
$env:JAVA_HOME = "$env:LOCALAPPDATA\android-toolchain\android-studio\jbr"
.\gradlew.bat :server:compileKotlin
```

```
> Task :server:compileKotlin
BUILD SUCCESSFUL in 10s
3 actionable tasks: 1 executed, 2 up-to-date
```

### 8.2 冒烟（115 项断言，全部通过）

```powershell
# 1) 启动服务（后台）
$env:JAVA_HOME = "$env:LOCALAPPDATA\android-toolchain\android-studio\jbr"
Start-Process -FilePath "cmd.exe" `
  -ArgumentList "/c","server\build\install\server\bin\server.bat > server\build\smoke-server.log 2>&1" `
  -WorkingDirectory "<仓库根>" -WindowStyle Hidden

# 2) 跑断言
powershell -NoProfile -ExecutionPolicy Bypass -File .\server\scripts\smoke.ps1
```

> 脚本保存为 **UTF-8 with BOM**：Windows PowerShell 5.1 读不带 BOM 的文件会按 ANSI 解释中文，
> 直接语法报错。改脚本后请保留 BOM（`[System.IO.File]::WriteAllText($p, $text, (New-Object System.Text.UTF8Encoding($true)))`）。

结果：**115 项检查全部通过**（原有 66 项 + 本期 49 项）。

覆盖范围：登录/注册/验证码冷却/刷新、建房/加入/成员/改名/转让/移除、
记账/幂等/改金额/作废/恢复/历史/链校验/统计/学期、学校名单、上传票据、`/realtime` 501、未知路径 404，
以及本期新增的：

```
9) 多学期（CRUD + 统计区间）
  [ok]   C 建宿舍 -> 邀请码默认永久（ttl/expiresAt 均 null，issuedAt 非空）
  [ok]   D 用邀请码加入 C 的宿舍
  [ok]   POST terms -> 生成 term_<uuid8>
  [ok]   POST 第二份学期
  [ok]   GET terms 两份且按 startDate 升序
  [ok]   POST terms 倒置区间 -> 1001/400
  [ok]   POST terms 跨度 > 400 天 -> 1001
  [ok]   POST terms 名称 21 字 -> 1001
  [ok]   非宿舍长建学期 -> 3005/403
  [ok]   PATCH term 只改 name，区间不变
  [ok]   PATCH 不存在的学期 -> 1001「学期不存在」
  [ok]   两份学期各记一笔账单
  [ok]   summary termId=第一学期 -> 2026-09-01~2027-01-31 且只含 1111 分
  [ok]   summary termId=第二学期 -> 2027-02-20~2027-07-10 且只含 2222 分
  [ok]   summary period=term 缺省用当前学期（endDate 最晚 = 第二学期）
  [ok]   summary 未知 termId -> 1001「学期不存在」
  [ok]   GET /dorms/current/term 返回当前学期（第二学期，带 id）
  [ok]   PUT /dorms/current/term 更新最新一份（id 不变、不新增）
  [ok]   PUT 之后仍然是两份学期
  [ok]   DELETE term -> data 为空对象 {}
  [ok]   DELETE 已删除的学期 -> 1001「学期不存在」
10) 邀请码有效期（TTL / 过期 2004）
  [ok]   PATCH invite ttl=86400 -> expiresAt = issuedAt + 86400s，邀请码字符串不变
  [ok]   ttl=0 -> 1001/400
  [ok]   ttl > 10 年（315360000）-> 1001
  [ok]   非宿舍长改有效期 -> 3005/403
  [ok]   ttl=1 秒已生效
  [ok]   邀请码过期 -> 2004/410「邀请码已过期，请向宿舍长要新码」
  [ok]   ttl=null 恢复永久（ttl/expiresAt 均 null）
  [ok]   重新签发后同一个邀请码可用（E 加入，memberCount 3）
11) 宿舍审计（倒序 / type 过滤）+ /me/removed
  [ok]   C 改名成功（写一条 dorm.renamed）
  [ok]   C 转让给 D（写一条 dorm.leader_transferred）
  [ok]   D 把宿舍长转回 C
  [ok]   C 移除 D（写一条 dorm.member_removed，memberCount 2）
  [ok]   GET audit -> 8 种事件类型都有
  [ok]   audit 按 createdAt 倒序（最新一条 = 移除 D）
  [ok]   dorm.renamed 的 detail 是「旧名 -> 新名」
  [ok]   audit?type=term.created 只剩该类型且 >= 1 条
  [ok]   audit limit=2 -> 2 条 + nextCursor
  [ok]   audit 第二页与第一页不重复
  [ok]   非成员读审计 -> 2003/404
  [ok]   /me/removed（B）返回被移除的宿舍、时间与操作人
  [ok]   /me/removed（D）指向 C 的宿舍
  [ok]   没被移除过 -> 空数组
12) 仪表盘（HTML + admin overview）
  [ok]   GET / -> 200 且 HTML 含 CoNest / 10 秒自动刷新
  [ok]   GET /api/v1/admin/overview -> code 0 且计数齐全
  [ok]   overview 路由表含 / 与 /api/v1/admin/overview
  [ok]   overview 最近事件 <= 20 且倒序
  [ok]   HTML 里的用户数与 overview 同源同值
  [ok]   GET /favicon.ico -> 200（浏览器自动请求，不刷 404 日志）

== 结果：115 项检查全部通过
```

关键响应（真实输出，`RunId=174157`）：

```json
dorm                     : {"id":"dorm_e64db0eb9a5c4b67","name":"冒烟宿舍174157","inviteCode":"T45RH4",
                            "inviteCodeIssuedAt":"2026-11-28T17:41:58.407828300+08:00",
                            "inviteCodeTtlSeconds":null,"inviteCodeExpiresAt":null,
                            "memberCount":1,"createdAt":"…","role":"leader","leaderId":"u_d537…","leaderName":"smoke-a-174157"}
terms                    : {"items":[{"id":"term_a3131a61","name":"第一学期","startDate":"2026-09-01","endDate":"2027-01-31",…},
                                     {"id":"term_fc5f7c90","name":"第二学期","startDate":"2027-02-20","endDate":"2027-07-10",…}]}
summary(termId=第一学期)  : {"period":"term","start":"2026-09-01","end":"2027-01-31","totals":[{"currency":"CNY","totalMinor":1111,"count":1}],"fallback":false}
audit(最新一条)           : {"id":"evt_9126cfab6f3c","dormId":"dorm_e0d64c48b26f4603","dormName":"学期宿舍B174157",
                            "type":"dorm.member_removed","actorId":"u_b4a7…","actorName":"smoke-c-174157",
                            "targetId":"u_e2ee…","targetName":"smoke-d-174157","detail":"移除了成员 smoke-d-174157",
                            "createdAt":"2026-11-28T17:42:02.198025300+08:00"}
me/removed(B)            : {"items":[{"dormId":"dorm_e64db0eb9a5c4b67","dormName":"冒烟宿舍B座174157",
                                     "removedAt":"2026-11-28T17:41:58.773326300+08:00","removedBy":"smoke-a-174157"}]}
admin.overview.counts    : {"users":13,"dorms":5,"expenses":6,"commits":14,"auditEvents":46}
```

其它断言里的关键返回：

| 场景 | 结果 |
| --- | --- |
| 60s 内重发验证码 | `1006` / HTTP 429 |
| 重复注册 / 已有宿舍再建 | `1002` / `2001`，HTTP 409 |
| 无 token | `1005` / HTTP 401 |
| 金额 0 / 付款人不在宿舍 | `3003` / `3004`，HTTP 400 |
| 旧 `expectedVersion` | `3002` / HTTP 409，`data.latestVersion=2` |
| 缺 `expectedVersion` | `1001` / HTTP 400 |
| 请求体带 `version` | `1001` / HTTP 400 |
| 非宿舍长改账 / 改名 / 写学期 / 改邀请码有效期 | `3005` / HTTP 403 |
| 再次作废 / 作废后改账 | `3006` / HTTP 409 |
| 作废后统计 | `totals` 为空（不计入） |
| 被移除成员 `GET /dorms/current` | `2003` / HTTP 404 |
| 移除成员后 `historyCount` | 仍为 5（commit 不删） |
| 邀请码过期后 `POST /dorms/join` | `2004` / HTTP 410 |
| 非成员读审计 | `2003` / HTTP 404 |
| `GET /realtime` | HTTP 501 |
| 未知路径 | HTTP 404 |

### 8.3 老数据迁移（单学期 `term` → 多学期 `terms`）

拿一份单学期时代的 `dorms.json` 起在 8081（独立数据目录），登录后读回：

```
legacy GET /term : {"id":"term_73119262","name":"第一学期","startDate":"2026-09-01","endDate":"2027-01-31",…}
legacy GET /terms: {"items":[{"id":"term_73119262","name":"第一学期",…}]}
legacy GET /dorms/current: {"id":"dorm_legacy00000001","name":"老宿舍","inviteCode":"ABC234",
                            "inviteCodeIssuedAt":"2026-09-01T10:00:00+08:00","inviteCodeTtlSeconds":null,
                            "inviteCodeExpiresAt":null,…}
```

触发一次写盘后，`dorms.json` 里 `"term":` 消失、只剩 `"terms":[…]`（迁移幂等，不会重复补 id）。

### 8.4 重启后数据仍在（强杀验证）

`taskkill /F` 杀掉进程后重启，用同一账号登录读回：

```json
dorm    : {"id":"dorm_13a66b334b8f46aa","name":"冒烟宿舍B座171441","memberCount":1,"role":"leader", …}
expenses: {"items":[{"id":"exp_17958572817801a28bb","amountMinor":4000,"version":5,"historyCount":5,
                     "lastOp":"edit","status":"active"}],"nextCursor":null}
verify  : {"valid":true,"checkedVersions":5,"brokenAtVersion":null}
```

`server/data` 下无残留 `.tmp`，全部 JSON 可解析。

### 8.5 端口覆盖

```powershell
& "$env:JAVA_HOME\bin\java.exe" -Dconest.port=8081 -cp "server\build\install\server\lib\*" com.kernixdev.conest.server.MainKt
```

```
CoNest 服务端已启动
  接口前缀  http://127.0.0.1:8081/api/v1
  仪表盘    http://127.0.0.1:8081/  （浏览器直接打开，10 秒自动刷新）
```

### 8.6 统计窗口抽查（未配置学期的宿舍）

```json
summary(term, 未配置): {"period":"term","start":"2026-11-01","end":"2026-11-30","totals":[…],"fallback":true}
summary(week)        : {"period":"week","start":"2026-11-23","end":"2026-11-29", …}
summary(day)         : {"period":"day","start":"2026-11-28","end":"2026-11-28", …}
summary(year)        : {"period":"year","start":"2026-01-01","end":"2026-12-31", …}
```

`2026-11-23` 是周一，说明 `week` 以周一为起点；`term` 没配置时回落本月并标 `fallback:true`。

---

## 9. 已知缺口 / 与契约的差异

| 项 | 现状 | 后续 |
| --- | --- | --- |
| `docs/api.md` 未同步 | 本期新增的 `2004`、多学期、审计、`/me/removed`、仪表盘只在 README 里；`docs/` 不归本模块改 | 由契约负责人补进 §1.1 / §4 / §5 |
| 旧 `PUT /dorms/current/term` 的权限 | 保持老语义：不校验宿舍长（P6 客户端「谁都能保存学期」）；新 `terms` 接口才强制 `3005` | 客户端切到新接口后可收紧 |
| WebSocket 实时通道 | `GET /realtime` 返回 501，客户端仍走 Mock | 按 `docs/api.md` §7 接 `wss` + 事件续传 |
| 仪表盘鉴权 | `/` 与 `/api/v1/admin/overview` **无鉴权** | 网关层限制来源 IP / 只暴露 `/api/v1` |
| 审计不可篡改强度 | append-only 只是「服务端没有写接口」；管理员仍能直接改 `dorm_events.json` | 定期异地备份 / 外部锚定（同 `docs/expense-versions.md` §6） |
| 审计清理 | 只增不删，没有归档/轮转 | 量大了按天切文件 + 冷存 |
| 邀请码 TTL 精度 | 秒级；判定用「当前时间 ≥ issuedAt + ttl」，边界那一刻即过期 | 需要宽限可加 grace 字段 |
| 头像预设 | 4 条固定 URL，服务端不提供静态图片（stub） | 接 CDN 或对象存储 |
| 上传票据 | 返回模拟 OpenList 的 `uploadUrl` / `headers` / `fileUrl`（stub） | 接真实 OpenList 直传 |
| 未注册邮箱登录 | 直接建号（沿用 Mock 联调行为，便于随时起号） | 真实后端应返回 `1004` |
| 登出 / 刷新轮换 | 无状态令牌没有会话表：`logout` 不吊销，旧 refresh 到期前仍可用 | 需要吊销表时加一张 `revoked` 表 |
| 传输安全 | 明文 HTTP，仅本机/内网联调 | 前置 Nginx + TLS |
| 并发模型 | 单线程串行处理（简单、绝不写坏 JSON） | 并发上来换线程池 + 按 dormId 分段锁 |
| 时间精度 | `OffsetDateTime.now().toString()` 带纳秒（契约要求 ISO-8601 带时区，未截断） | 如需 `+08:00` 秒级，改 `truncatedTo(SECONDS)` |
| 学校名单版本 | 固定 `version=2`，`updatedAt` = 首次加载时间 | 名单更新时需要版本自增与增量下发 |
| 分页总数 | 只有 `nextCursor`，没有 `total`（契约未要求） | — |
| Docker 实测 | 只验证了 CLI 与 `docker compose config`，未在本机 `docker build` | CI 里加一次真实构建 + 健康检查 |

> 已实现但契约里没有的：`POST /expenses/{id}/restore`（撤销作废）、`PATCH /dorms/current`（改名）、
> `DELETE /dorms/current/members/{memberId}`（移除成员）、多学期 4 条、邀请码有效期、
> 审计、`/me/removed`、仪表盘 —— 语义与 `docs/api.md` 的「不删除、只追加」一致。

---

## 10. 小抄

```powershell
# 发验证码（固定 123456）
curl.exe -s -X POST http://127.0.0.1:8080/api/v1/auth/email/code -H "Content-Type: application/json" -d '{\"email\":\"a@b.com\",\"purpose\":\"login\"}'

# 登录拿 token
curl.exe -s -X POST http://127.0.0.1:8080/api/v1/auth/login -H "Content-Type: application/json" -d '{\"email\":\"a@b.com\",\"password\":\"Passw0rd123\"}'

# 仪表盘 / 运维概览 / 审计
curl.exe -s http://127.0.0.1:8080/ | more
curl.exe -s http://127.0.0.1:8080/api/v1/admin/overview
curl.exe -s "http://127.0.0.1:8080/api/v1/dorms/current/audit?limit=20" -H "Authorization: Bearer <token>"

# 多学期
curl.exe -s -X POST http://127.0.0.1:8080/api/v1/dorms/current/terms -H "Content-Type: application/json" -H "Authorization: Bearer <token>" -d "{\"name\":\"第二学期\",\"startDate\":\"2027-02-20\",\"endDate\":\"2027-07-10\"}"

# 邀请码 1 天有效 / 恢复永久
curl.exe -s -X PATCH http://127.0.0.1:8080/api/v1/dorms/current/invite -H "Content-Type: application/json" -H "Authorization: Bearer <token>" -d "{\"ttlSeconds\":86400}"
curl.exe -s -X PATCH http://127.0.0.1:8080/api/v1/dorms/current/invite -H "Content-Type: application/json" -H "Authorization: Bearer <token>" -d "{\"ttlSeconds\":null}"

# 统计（按某份学期）
curl.exe -s "http://127.0.0.1:8080/api/v1/expenses/summary?period=term&termId=term_xxxxxxxx&tz=Asia/Shanghai" -H "Authorization: Bearer <token>"
```
