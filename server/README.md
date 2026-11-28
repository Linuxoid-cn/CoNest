# CoNest 服务端（零第三方依赖）

`docs/api.md` 那套契约（P0–P9）的**可跑实现**：JDK 17 自带的 `com.sun.net.httpserver.HttpServer`
+ `kotlinx.serialization.json`，数据落本地 JSON 文件，进程重启不丢。

- 入口：`com.kernixdev.conest.server.MainKt`（`server/build.gradle.kts` 的 `mainClass`）
- 共享规则来自 `:shared`：版本链哈希 `ExpenseChain`、金额/类别/分摊 `ExpenseValidation`（**服务端不重写哈希**）
- 不使用 Ktor / Spring / 数据库 / 连接池，构建只需要 JDK + 已缓存的 serialization

---

## 1. 目录

```
server/
├── build.gradle.kts                     # 已存在（mainClass 固定、resources 引用 app/src/main/assets）
├── config/application.properties        # 端口 / 监听地址 / 数据目录 / token 有效期
├── data/                                # 运行时自动创建，已在 .gitignore 里（删掉即重置）
│   ├── profiles.json                    # 用户表（PBKDF2 密码摘要）
│   ├── dorms.json                       # 宿舍、成员、邀请码、宿舍长、学期
│   ├── expenses.json                    # 账单快照 + 版本链（全部 commit）
│   ├── idempotency.json                 # Idempotency-Key → 账单 id（24h）
│   └── secret.key                       # 令牌 HMAC 密钥（重启后旧 token 仍有效）
├── scripts/smoke.ps1                    # 冒烟脚本（66 项断言，见 §7）
└── src/main/kotlin/com/kernixdev/conest/server/
    ├── Main.kt                          # 读配置 → 装配 → 启动 HttpServer → 优雅退出
    ├── config/ServerConfig.kt           # application.properties / classpath 兜底 / -D 覆盖
    ├── auth/TokenService.kt             # 无状态 token：HMAC + 过期戳，服务端不存会话
    ├── http/
    │   ├── ApiCodes.kt                  # 错误码 + 业务码 → HTTP 状态码
    │   ├── ApiJson.kt                   # Json 配置、统一响应包、okBody/okElement/okNull
    │   ├── ApiException.kt              # 业务失败（抛它 = 失败响应）
    │   ├── Dtos.kt                      # 出参/入参 DTO（字段与客户端逐一对齐）
    │   ├── RequestContext.kt            # 路径/查询参数、请求体、当前登录用户
    │   ├── Router.kt                    # 路由匹配 + 异常翻译 + 请求日志
    │   └── Routes.kt                    # 31 条接口注册
    ├── store/                           # 内存 + JSON 原子落盘
    │   ├── StoreFiles.kt                # .tmp → 原子替换
    │   ├── UserIds.kt                   # 邮箱 → u_<sha256 前 16 位>
    │   ├── ProfileStore.kt              # 用户表 + 密码校验
    │   ├── DormStore.kt                 # 宿舍/成员/邀请码/学期
    │   ├── ExpenseStore.kt              # 账单 + commit 链（契约排序）
    │   └── IdempotencyStore.kt          # 24h 幂等表
    └── service/
        ├── AuthService.kt               # 验证码/注册/登录/刷新/登出
        ├── MeService.kt                 # 资料、头像预设（stub）、上传票据（stub）
        ├── DormService.kt               # 建房/加入/改名/移除成员/转让/学期
        ├── ExpenseService.kt            # 列表/新建/编辑/作废/恢复/历史/校验/统计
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
```

> `:server:run` 的工作目录是 `server/`，配置里的相对 `dataDir` 仍按**仓库根**解析，
> 所以数据照样落在 `<仓库根>\server\data`。

### 方式 B：打成可执行分发再启动（推荐给联调）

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
  数据目录  <仓库根>\server\data
  配置来源  文件 <仓库根>\server\config\application.properties
  令牌有效期 720 分钟（refreshToken 30 天）
  已注册接口 31 条；请求单线程串行处理
  按 Ctrl+C 停止
```

停止：`Ctrl+C` 触发 shutdown hook（`server.stop(1)` → 线程池关闭）。
强杀（`taskkill /F`）也不会写坏数据：所有落盘都是「先写 `.tmp` 再原子替换」。

---

## 3. 配置

`server/config/application.properties`：

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `port` | `8080` | 监听端口，可被 `-Dconest.port=` 覆盖 |
| `host` | `127.0.0.1` | 监听地址；真机联调改 `0.0.0.0` |
| `dataDir` | `server/data` | 数据目录；相对路径按**仓库根**解析 |
| `tokenTtlMinutes` | `720` | accessToken 有效期（分钟）；refreshToken 固定 30 天 |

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

`code != 0` 是业务失败，HTTP 状态码同时语义化。除 `GET /schools/*` 与 `POST /auth/*` 外都需要
`Authorization: Bearer <accessToken>`。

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

### 4.2 个人资料

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/me` | 用户资料（以服务端用户表为准） |
| PATCH | `/me` | `{nickname?,avatarUrl?,school?}`，`null`/缺省 = 不改 |
| GET | `/avatars/presets` | 4 条固定地址（**stub**） |
| POST | `/files/upload-ticket` | `{purpose,contentType,sizeBytes}`；`<=0` 或 `>5MB` → `4001`（**stub**） |

### 4.3 宿舍与学期

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/dorms` | `{name}` → `DormDto`，创建者 = 宿舍长；已在宿舍 → `2001` |
| POST | `/dorms/join` | `{inviteCode}`；码无效 `2002`，已在宿舍 `2001` |
| GET | `/dorms/current` | 没有宿舍 → `2003` |
| PATCH | `/dorms/current` | `{name}` 改名；只有宿舍长，否则 `3005`；空/超 20 字 `1001` |
| GET | `/dorms/current/members` | `{items:[{id,nickname,avatarUrl,joinedAt}]}`，`joinedAt` 升序、同时间按 `id` |
| DELETE | `/dorms/current/members/{memberId}` | 移除成员：只有宿舍长（`3005`）；移除自己 `1001`；不是成员 `3004`；返回更新后的 `DormDto` |
| POST | `/dorms/current/leader` | `{memberId}` 转让宿舍长；非现任宿舍长 `3005`；转给自己 `1001` |
| GET | `/dorms/current/term` | 未配置 → **空串字段的 TermDto**（不是 `data:null`） |
| PUT | `/dorms/current/term` | `startDate < endDate`、跨度 ≤ 400 天 |

被移除的人不再属于该宿舍（其 `GET /dorms/current` → `2003`），但历史账单与版本链完整保留。

### 4.4 账单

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
| GET | `/expenses/summary?period=day\|week\|month\|year\|term&tz` | 按币种汇总；作废不计入；`week` 周一为起点；`term` 未配置回落本月 + `fallback:true` |

`change.fields` 只记**实际变化**的字段（含 `category` / `splitMemberIds`），无变化不写 commit；
`version` / `hash` / `prevHash` / `authorId` / `createdAt` 由服务端生成，请求体里出现 → `1001`。

### 4.5 学校名单

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/schools/catalog` | `{version:2,middleCount:25862,universityCount:3308,updatedAt}` |
| GET | `/schools/middle` | 原始数组（25 862 条，`name/province/city/initial`） |
| GET | `/schools/university` | 原始数组（3 308 条） |

名单从 classpath 读（`server/build.gradle.kts` 把 `app/src/main/assets` 加进了 resources），
仓库里不存第二份。

### 4.6 实时通道

`GET /api/v1/realtime` → **HTTP 501**（WebSocket 不在本期范围，客户端仍走 `MockRealtimeClient`）。

### 4.7 错误码

| code | HTTP | 含义 |
| --- | --- | --- |
| 1001 | 400 | 参数不合法 |
| 1002 | 409 | 邮箱已注册 |
| 1003 | 400 | 验证码错误或过期 |
| 1004 | 401 | 邮箱或密码错误 |
| 1005 | 401 | accessToken 失效 |
| 1006 | 429 | 验证码发送过于频繁（`data.cooldownSeconds`） |
| 2001 | 409 | 已在宿舍 |
| 2002 | 404 | 邀请码无效 |
| 2003 | 404 | 没有宿舍 |
| 3001 | 404 | 账单不存在 |
| 3002 | 409 | 版本冲突（`data.latestVersion` / `data.latestHeadHash`） |
| 3003 | 400 | 金额不合法 |
| 3004 | 400 | 付款人/分摊成员不是本宿舍成员 |
| 3005 | 403 | 不是宿舍长 |
| 3006 | 409 | 账单已作废 |
| 4001 | 400 | 上传票据失效 |
| 5000 | 500 | 服务端内部错误 |

未知路径 → HTTP 404；未捕获异常 → 5000（堆栈打到 stderr，客户端只看到通用文案）。

---

## 5. 存储与实现要点

- **金额一律整数「分」**，时间一律 `OffsetDateTime.now().toString()`（ISO-8601 带时区）。
- **请求单线程串行处理**（`Executors.newSingleThreadExecutor`）+ `@Synchronized` 存储方法：
  写操作天然互斥，不会并发写坏 JSON。
- **落盘原子化**：写 `<file>.tmp` 再 `ATOMIC_MOVE` 替换，崩溃不会留半截 JSON。
- **版本链全部走 `:shared`**：`ExpenseChain.CREATE_FIELDS` / `GENESIS_PREV_HASH` / `hash()` / `verify()`，
  服务端只负责决定「这一版改了什么」，不自己拼 canonical。
- **幂等**：`Idempotency-Key` → 账单 id，落 `idempotency.json`，24h 内重放返回首次结果。
- **用户 id 确定性**：`u_` + `sha256(邮箱)` 前 16 位 hex，令牌/成员/账单三处天然一致。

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

## 6. 怎么切客户端（Mock → 本服务端）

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

## 7. 已验证

### 7.1 构建

```powershell
$env:JAVA_HOME = "$env:LOCALAPPDATA\android-toolchain\android-studio\jbr"
.\gradlew.bat :server:compileKotlin
```

```
> Task :server:compileKotlin
BUILD SUCCESSFUL in 17s
3 actionable tasks: 1 executed, 2 up-to-date
```

### 7.2 冒烟

```powershell
# 1) 启动服务（后台）
$env:JAVA_HOME = "$env:LOCALAPPDATA\android-toolchain\android-studio\jbr"
Start-Process -FilePath "cmd.exe" `
  -ArgumentList "/c","server\build\install\server\bin\server.bat > server\build\smoke-server.log 2>&1" `
  -WorkingDirectory "<仓库根>" -WindowStyle Hidden

# 2) 跑断言（66 项）
powershell -NoProfile -ExecutionPolicy Bypass -File .\server\scripts\smoke.ps1
```

> 脚本保存为 **UTF-8 with BOM**：Windows PowerShell 5.1 读不带 BOM 的文件会按 ANSI 解释中文，
> 直接语法报错。改脚本后请保留 BOM（`[System.IO.File]::WriteAllText($p, $text, (New-Object System.Text.UTF8Encoding($true)))`）。

结果：**66 项检查全部通过**。覆盖登录/注册/验证码冷却/刷新、建房/加入/成员/改名/转让/移除、
记账/幂等/改金额/作废/恢复/历史/链校验/统计/学期、学校名单、上传票据、`/realtime` 501、未知路径 404。

关键响应（真实输出）：

```json
login(user)   : {"id":"u_ff571d33a8ef02f6","email":"smoke-a-171932@conest.local","nickname":"smoke-a-171932","avatarUrl":null,"school":null}

dorm          : {"id":"dorm_3682cc3a37c64826","name":"冒烟宿舍171932","inviteCode":"E6X5NW","memberCount":1,"createdAt":"2026-11-28T17:19:32.661059100+08:00","role":"leader","leaderId":"u_ff571d33a8ef02f6","leaderName":"smoke-a-171932"}

expense.create: {"id":"exp_179585757277871868a","amountMinor":3200,"currency":"CNY","note":"外卖","version":1,"status":"active","lastOp":"create","category":"meal","historyCount":1,
                 "headHash":"sha256:6a226a3ffd3735de237ffa91e1179c21ba808ea42301391180ae6464c6ee9a0d",
                 "splits":[{"memberId":"u_ff571d33a8ef02f6","memberName":"smoke-a-171932","amountMinor":1600},
                           {"memberId":"u_fd4eaaeaf9ba69e0","memberName":"室友171932","amountMinor":1600}]}

expense.patch : {"id":"exp_179585757277871868a","amountMinor":3001,"version":2,"lastOp":"edit","historyCount":2,
                 "headHash":"sha256:b6164f696811e49148c8e2b8692c98a9c6df802ea1b8ae0c91a54fb9a600fb1e",
                 "splits":[{"amountMinor":1501},{"amountMinor":1500}]}          ← 余数从第一人起 +1 分

expense.revoke: {"version":3,"status":"revoked","lastOp":"revoke","historyCount":3}

expense.restore:{"version":4,"status":"active","lastOp":"restore","historyCount":4}

verify        : {"valid":true,"checkedVersions":5,"brokenAtVersion":null}

summary(month): {"period":"month","start":"2026-11-01","end":"2026-11-30",
                 "totals":[{"currency":"CNY","totalMinor":3001,"count":1}],"fallback":false}

summary(term) : {"period":"term","start":"2026-09-01","end":"2027-01-31",
                 "totals":[{"currency":"CNY","totalMinor":3001,"count":1}],"fallback":false}

schools.catalog:{"version":2,"middleCount":25862,"universityCount":3308,"updatedAt":"2026-11-28T17:18:45.552474900+08:00"}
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
| 非宿舍长改账 / 改名 | `3005` / HTTP 403 |
| 再次作废 / 作废后改账 | `3006` / HTTP 409 |
| 作废后统计 | `totals` 为空（不计入） |
| 被移除成员 `GET /dorms/current` | `2003` / HTTP 404 |
| 移除成员后 `historyCount` | 仍为 5（commit 不删） |
| `GET /realtime` | HTTP 501 |
| 未知路径 | HTTP 404 |

### 7.3 重启后数据仍在（强杀验证）

`taskkill /F` 杀掉进程后重启，用同一账号登录读回：

```json
dorm    : {"id":"dorm_13a66b334b8f46aa","name":"冒烟宿舍B座171441","memberCount":1,"role":"leader", ...}
expenses: {"items":[{"id":"exp_17958572817801a28bb","amountMinor":4000,"version":5,"historyCount":5,
                     "lastOp":"edit","status":"active"}],"nextCursor":null}
verify  : {"valid":true,"checkedVersions":5,"brokenAtVersion":null}
```

`server/data` 下无残留 `.tmp`，四份 JSON 全部可解析。
重新编译并重启后，用同一账号再读一次，结果与上面完全一致（`v5 / h5 / amt4000 / valid=true`）。

### 7.4 端口覆盖

```powershell
& "$env:JAVA_HOME\bin\java.exe" -Dconest.port=8081 -cp "server\build\install\server\lib\*" com.kernixdev.conest.server.MainKt
```

```
CoNest 服务端已启动
  接口前缀  http://127.0.0.1:8081/api/v1
```

`GET http://127.0.0.1:8081/api/v1/schools/catalog` →
`{"version":2,"middleCount":25862,"universityCount":3308,...}`。

### 7.5 统计窗口抽查（未配置学期的宿舍）

```json
summary(term, 未配置): {"period":"term","start":"2026-11-01","end":"2026-11-30","totals":[{"currency":"CNY","totalMinor":1234,"count":1}],"fallback":true}
summary(week)        : {"period":"week","start":"2026-11-23","end":"2026-11-29","totals":[{"currency":"CNY","totalMinor":1234,"count":1}],"fallback":false}
summary(day)         : {"period":"day","start":"2026-11-28","end":"2026-11-28", ...}
summary(year)        : {"period":"year","start":"2026-01-01","end":"2026-12-31", ...}
```

`2026-11-23` 是周一，说明 `week` 以周一为起点；`term` 没配置时回落本月并标 `fallback:true`。

---

## 8. 已知缺口 / 与契约的差异

| 项 | 现状 | 后续 |
| --- | --- | --- |
| WebSocket 实时通道 | `GET /realtime` 返回 501，客户端仍走 Mock | 按 `docs/api.md` §7 接 `wss` + 事件续传 |
| 头像预设 | 4 条固定 URL，服务端不提供静态图片（stub） | 接 CDN 或对象存储 |
| 上传票据 | 返回模拟 OpenList 的 `uploadUrl` / `headers` / `fileUrl`（stub） | 接真实 OpenList 直传 |
| 未注册邮箱登录 | 直接建号（沿用 Mock 联调行为，便于随时起号） | 真实后端应返回 `1004` |
| 登出 / 刷新轮换 | 无状态令牌没有会话表：`logout` 不吊销，旧 refresh 到期前仍可用 | 需要吊销表时加一张 `revoked` 表 |
| 传输安全 | 明文 HTTP，仅本机/内网联调 | 前置 Nginx + TLS |
| 并发模型 | 单线程串行处理（简单、绝不写坏 JSON） | 并发上来换线程池 + 按 dormId 分段锁 |
| 时间精度 | `OffsetDateTime.now().toString()` 带纳秒（契约要求 ISO-8601 带时区，未截断） | 如需 `+08:00` 秒级，改 `truncatedTo(SECONDS)` |
| 学校名单版本 | 固定 `version=2`，`updatedAt` = 首次加载时间 | 名单更新时需要版本自增与增量下发 |
| 学校名单鉴权 | 不需要 token（客户端可能在任何登录态之前拉） | 视网关策略调整 |
| 分页总数 | 只有 `nextCursor`，没有 `total`（契约未要求） | — |

> 已实现但契约里没有的：`POST /expenses/{id}/restore`（撤销作废）、`PATCH /dorms/current`（改名）、
> `DELETE /dorms/current/members/{memberId}`（移除成员）—— 这三条按本期任务书补齐，
> 语义与 `docs/api.md` 的「不删除、只追加 commit」一致。

---

## 9. 小抄

```powershell
# 发验证码（固定 123456）
curl.exe -s -X POST http://127.0.0.1:8080/api/v1/auth/email/code -H "Content-Type: application/json" -d '{\"email\":\"a@b.com\",\"purpose\":\"login\"}'

# 登录拿 token
curl.exe -s -X POST http://127.0.0.1:8080/api/v1/auth/login -H "Content-Type: application/json" -d '{\"email\":\"a@b.com\",\"password\":\"Passw0rd123\"}'

# 统计
curl.exe -s "http://127.0.0.1:8080/api/v1/expenses/summary?period=month&tz=Asia/Shanghai" -H "Authorization: Bearer <token>"
```
