# CoNest 接口契约（v1）

> 状态：P0 冻结草案。P1 起按分期往 `ConestApi` 里加接口，**改契约必须同时改本文件**。
> 后端：自建 API + PostgreSQL；文件走 OpenList 直传。
> 前端实现：`app/src/main/java/com/kernixdev/conest/core/net/`（Retrofit + OkHttp + kotlinx.serialization）。

---

## 0. 总览

| 项 | 约定 |
| --- | --- |
| 传输 | HTTPS，JSON UTF-8 |
| 前缀 | `/api/v1` |
| 基地址 | 占位 `https://api.example.com/api/v1/`（`gradle.properties` 的 `conest.apiBaseUrl`） |
| 认证 | `Authorization: Bearer <accessToken>` + `refreshToken` |
| 实时 | WebSocket `wss://<host>/api/v1/realtime` |
| 金额 | **整数「分」** `amountMinor: long` + `currency`（`CNY` / `USD` / `HKD`），前端显示两位小数 |
| 时间 | ISO-8601 带时区，例 `2026-11-28T13:05:00+08:00`；查询可带 `tz=Asia/Shanghai`（默认设备时区） |
| 分页 | `cursor` + `limit`（默认 20，最大 100），响应带 `nextCursor`（无更多为 `null`） |
| 幂等 | 创建类请求带 `Idempotency-Key: <uuid>`，服务端 24h 内同 key 返回首次结果 |
| 版本控制 | 账单编辑用 `expectedVersion` 乐观锁；账单历史为服务端哈希链（见 `docs/expense-versions.md`） |

---

## 1. 统一响应包

```json
{
  "code": 0,
  "message": "ok",
  "data": {},
  "requestId": "req_01HXYZ..."
}
```

- `code == 0` 成功，`data` 为该接口的业务数据。
- `code != 0` 业务失败，`message` 是**可直接展示的中文**。
- `requestId` 用于排障，客户端日志必须打印。
- HTTP 状态码仍语义化（400 / 401 / 403 / 404 / 409 / 429 / 5xx）；
  **业务失败优先看 `code`**，只有网关级失败才没有响应包。

### 1.1 错误码

| code | HTTP | 含义 | 前端处理 |
| --- | --- | --- | --- |
| 0 | 200/201 | 成功 | — |
| 1001 | 400 | 参数不合法 | 行内提示 `message` |
| 1002 | 409 | 邮箱已注册 | 提示去登录 |
| 1003 | 400 | 邮箱验证码错误或已过期 | 清空验证码输入框 |
| 1004 | 401 | 邮箱或密码错误 | 提示 `message` |
| 1005 | 401 | accessToken 失效 | 触发一次 refresh，失败则回登录页 |
| 1006 | 429 | 验证码发送过于频繁 | 按 `data.cooldownSeconds` 起倒计时 |
| 2001 | 409 | 用户已在其他宿舍 | 提示 `message`（一个用户只能属于一个宿舍） |
| 2002 | 404 | 邀请码无效 | 提示 `message` |
| 2003 | 404 | 当前没有宿舍 | 跳创建/加入宿舍页 |
| 2004 | 410 | 邀请码已过期 | 提示 `message`，让宿舍长重设有效期 |
| 3001 | 404 | 账单不存在 | 返回列表并提示 |
| 3002 | 409 | 账单已被他人修改（版本冲突） | 拉取最新 detail + history，提示「已被 X 修改」 |
| 3003 | 400 | 金额不合法 | 金额输入框报错 |
| 3004 | 400 | 付款人/分摊成员不是本宿舍成员 | 对应选择器报错 |
| 3005 | 403 | 不是宿舍长，无权修改或作废账单 | 提示 `message`，收起编辑/作废入口 |
| 3006 | 409 | 账单已作废 | 刷新详情，只保留查看 |
| 4001 | 400 | 上传票据失效 | 重新申请票据 |
| 5000 | 500 | 服务端内部错误 | 通用错误 + 重试 |

---

## 2. 认证

### 2.1 发送邮箱验证码

```http
POST /auth/email/code
Content-Type: application/json

{ "email": "a@b.com", "purpose": "register" }
```

`purpose`: `register` | `login` | `reset`。

```json
{
  "cooldownSeconds": 60,
  "delivered": true,
  "channel": "capture",
  "expiresInSeconds": 600,
  "devCode": "244847"
}
```

- **P12 起验证码是真实生成并核对的**（不再是固定 `123456`）：6 位数字、默认 10 分钟有效、
  60s 冷却、单邮箱 24h 最多 10 次、最多尝试 5 次；每次生成 / 投递 / 核对 / 失败 / 过期 / 锁定
  都写进 `server/data/mail.json` 的日志，管理后台「邮箱系统」页可实时查看。
- `channel`：`smtp`（真实投递）/ `capture`（捕获模式：不连 SMTP，验证码只写日志）。
- `delivered=false` 表示签发成功但 SMTP 投递失败（错误原因在后台日志里）。
- `devCode` 只在后台配置 `exposeCodeInResponse = true`（默认开）时出现，**上公网前应关闭**；
  客户端 `kotlinx.serialization` 已开 `ignoreUnknownKeys`，不识别也不影响解析。
- 后台若打开 `acceptUniversalCode`，额外接受万能码 `123456`（仅本地联调，见 §11）。

### 2.2 注册

```http
POST /auth/register
Content-Type: application/json

{
  "email": "a@b.com",
  "password": "********",
  "code": "123456",
  "nickname": "Kernix"
}
```

`data`：

```json
{
  "accessToken": "eyJ...",
  "refreshToken": "rft_...",
  "expiresIn": 3600,
  "user": {
    "id": "u_01H...",
    "email": "a@b.com",
    "nickname": "Kernix",
    "avatarUrl": null
  }
}
```

- 密码规则（待后端最终确认，前端先按此校验）：8–64 字符，至少含 1 个字母 + 1 个数字。
- `nickname` 1–20 字符，缺省用邮箱前缀。
- `code` 必须是**该邮箱最近一次 `purpose=register` 签发且未被使用**的验证码；错误 / 过期 / 超次数 → `1003`。

### 2.3 登录

```http
POST /auth/login

{ "email": "a@b.com", "password": "********", "code": "123456" }
```

- `code` 可选：若服务端策略要求邮箱验证码二次校验，首次请求返回

  ```json
  { "code": 1010, "message": "请输入邮箱验证码", "data": { "needEmailCode": true } }
  ```

  客户端带上 `code` 重试即可。
- 成功返回结构同注册。

### 2.4 刷新 / 登出

```http
POST /auth/refresh   { "refreshToken": "rft_..." }
POST /auth/logout
```

- `refresh` 返回新的 `accessToken` / `refreshToken`（refresh 轮换，旧的立即失效）。
- `logout` 需要 Bearer；服务端吊销该设备的 refreshToken。

---

## 3. 个人资料

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/me` | 当前用户资料（P0 已实现；P15 增加 `payQrUrl`） |
| PATCH | `/me` | 改 `nickname` / `avatarUrl` / **`school`** |
| PUT | `/me/pay-qr` | **P15**：设置 / 清除我的收款码（`{ "fileId": "file_…" }`，空串 = 清除） |
| GET | `/avatars/presets` | **P15**：内置头像列表（8 张服务端渲染的 PNG，`url` 为相对路径） |
| GET | `/avatars/preset/{n}.png` | **P15**：头像本体（公开、可缓存一天，`<img src>` / Coil 直接取） |
| POST | `/files/upload-ticket` | **P15**：开文件直传票据（≤5 MB），返回 `fileId` / `uploadUrl` / `fileUrl` |
| PUT | `/files/{id}` | **P15**：上传原始字节（`application/octet-stream`，只能传自己开的票） |
| GET | `/files/{id}` | **P15**：读回文件（`?sig=` 签名 URL 或有效登录令牌） |
| GET | `/schools/catalog` | 学校名单版本信息（P3.6） |
| GET | `/schools/middle` | 全量中学名单（P3.6） |
| GET | `/schools/university` | 全量高校名单（P3.6） |

`GET /me` 响应：

```json
{
  "id": "u_01H...",
  "email": "a@b.com",
  "nickname": "Kernix",
  "avatarUrl": "/api/v1/avatars/preset/3.png",
  "school": "河北衡水中学",
  "payQrUrl": "/api/v1/files/file_ab12?sig=…"
}
```

- `school` 是**个人资料**字段（不是宿舍字段）：客户端从离线名单里选，写回即同步；`null` = 未选择。
- 服务端只当字符串存，不校验是否在名单里（名单会随版本变化，校名也可能手工修订）。
- `avatarUrl` / `payQrUrl` **可以是相对路径**（`/api/v1/...`）：客户端显示前用
  `AppConfig.absoluteUrl()` 拼自己的 baseUrl，这样换域名、换端口、换内网 IP 都不用改历史数据。
  老的 `https://` 绝对地址同样兼容。

`PATCH /me` 请求体只带需要改的字段：

```json
{ "nickname": "Kernix" }
```

补充约定（P2 实现时确认）：

- **没出现的字段、以及显式 `null`，一律表示「不修改」**（不是清空）。当前不支持清空昵称/头像。
- `nickname`：1–20 个字符，首尾空白由服务端 trim。
- `avatarUrl`：服务端只当作不透明字符串保存（不校验可访问性）。P15 起客户端先走
  `POST /files/upload-ticket` + `PUT /files/{id}` 直传，再把返回的**签名相对路径**写进 `avatarUrl`；
  内置头像则是 `/api/v1/avatars/preset/{n}.png`。
- `school`：P3.6 起由「我的」页写入，来自离线名单的校名；`null` 表示未选择。
- 成功返回**更新后的完整资料**（结构同 `GET /me`），客户端据此刷新本地会话，无需再拉一次。

`GET /avatars/presets`（P15 起是**真的图片**，服务端零依赖渲染 PNG）：

```json
{
  "items": [
    { "id": "preset_01", "url": "/api/v1/avatars/preset/1.png", "name": "海盐蓝" },
    { "id": "preset_02", "url": "/api/v1/avatars/preset/2.png", "name": "蜜桃粉" }
  ]
}
```

- 8 张 256×256 的抽象渐变图，由 `server/image/AvatarPresets.kt` 逐像素生成（手写 PNG 编码，
  不依赖 `java.desktop`/字体），随进程缓存；
- `GET /api/v1/avatars/preset/{n}.png` 是**公开**的（`<img>` / Coil 不带 token 也能取），
  带 `Cache-Control: public, max-age=86400`。

`POST /files/upload-ticket`（P15 起是本服务端自己的直传，不再是 OpenList 占位）：

```json
{ "purpose": "expense_attachment", "contentType": "image/jpeg", "sizeBytes": 284313, "name": "receipt.jpg" }
```

```json
{
  "fileId": "file_9f3ac1d2e0b47a55",
  "uploadUrl": "/api/v1/files/file_9f3ac1d2e0b47a55",
  "method": "PUT",
  "headers": { "Content-Type": "application/octet-stream" },
  "fileUrl": "/api/v1/files/file_9f3ac1d2e0b47a55?sig=…&name=receipt.jpg",
  "maxBytes": 5242880,
  "expiresAt": "2026-11-29T01:20:00+08:00"
}
```

- `sizeBytes` 必须 `0 < sizeBytes ≤ 5 MB`，否则 `4001`；`PUT` 时按实际字节再校验一次（`4002`）；
- `PUT` 只接受**开票本人**（`403`）；重复 `PUT` 覆盖同一 `fileId`；
- `GET /files/{id}` 两种放行方式：`?sig=` 签名（给 `<img>`/Coil）或 `Authorization: Bearer`（App 内下载），
  两者都没有 → `403`；
- 文件落在 `<dataDir>/files/<fileId>.bin`，元数据在 `files.json`；签名密钥复用 `secret.key`。

### 3.1 我最近被移出的宿舍（P10）

```http
GET /me/removed
```

```json
{
  "items": [
    {
      "dormId": "dorm_01H...",
      "dormName": "3 号楼 512",
      "removedAt": "2026-11-28T17:20:00+08:00",
      "removedBy": "Kernix"
    }
  ]
}
```

- 取该用户最近 5 条 `dorm.member_removed` 审计事件（`docs/api.md` §9），倒序；没有则空数组。
- 不要求用户当前有宿舍（被移出后 `GET /dorms/current` 返回 `2003`，客户端用这个接口显示「你已被移出 X」提示页）。

---

## 4. 宿舍

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/dorms` | 创建宿舍，返回 6 位邀请码 |
| POST | `/dorms/join` | 用邀请码加入 |
| GET | `/dorms/current` | 当前宿舍信息 |
| PATCH | `/dorms/current` | 改宿舍名（仅宿舍长） |
| GET | `/dorms/current/members` | 成员列表 |
| DELETE | `/dorms/current/members/{memberId}` | 移除成员（仅宿舍长） |
| POST | `/dorms/current/leader` | 转让宿舍长（仅现任宿舍长） |

创建：

```http
POST /dorms
Idempotency-Key: 5b1f... 

{ "name": "3 号楼 512" }
```

```json
{
  "id": "dorm_01H...",
  "name": "3 号楼 512",
  "inviteCode": "K7M2QP",
  "memberCount": 1,
  "createdAt": "2026-11-28T12:00:00+08:00",
  "role": "leader",
  "leaderId": "u_01H...",
  "leaderName": "Kernix"
}
```

- 邀请码：**6 位大写字母 + 数字，永久有效**。
- 一个用户只能属于一个宿舍；已有宿舍时创建/加入返回 `2001`。
- **宿舍长**：创建者默认是宿舍长；账单的修改与作废**只允许宿舍长**（服务端另有管理权限）。
- `role` 是**当前登录者**的角色：`leader` / `member`（早期版本恒为 `null`，客户端已改为读 `role`）。
- 成员数不设上限。

加入：

```http
POST /dorms/join

{ "inviteCode": "K7M2QP" }
```

`GET /dorms/current/members`：

```json
{
  "items": [
    {
      "id": "u_01H...",
      "nickname": "Kernix",
      "avatarUrl": null,
      "joinedAt": "2026-11-28T12:00:00+08:00"
    }
  ]
}
```

排序：`joinedAt` 升序（先来的在前），UI 顺序必须稳定。

转让宿舍长：

```http
POST /dorms/current/leader

{ "memberId": "u_02H..." }
```

- 只有**现任宿舍长**能调用（否则 `3005`）；目标必须是本宿舍成员（否则 `3004`）；转给自己 → `1001`。
- 成功返回更新后的宿舍结构：调用者的 `role` 会变成 `member`，`leaderId` / `leaderName` 换成新宿舍长。
- 转让不影响已有账单与版本链里的作者；之后只有新宿舍长能继续改账。

改宿舍名：

```http
PATCH /dorms/current

{ "name": "3 号楼 512（新）" }
```

- 只有宿舍长可改（否则 `3005`）；名字 1–20 字（空/超长 → `1001`）。
- 成功返回更新后的宿舍结构，客户端据此刷新首页/宿舍页的房名。

移除成员：

```http
DELETE /dorms/current/members/u_02H...
```

- 只有宿舍长可调（否则 `3005`）；不能移除自己（宿舍长要先转让）→ `1001`；不是本宿舍成员 → `3004`。
- 被移除者不再属于该宿舍（其 `GET /dorms/current` 返回 `2003`）；历史账单、付款人与全部 commit 保留。
- 成功返回更新后的宿舍结构（`memberCount` 已减一）。

邀请码有效期（宿舍长可设，P10）：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| PATCH | `/dorms/current/invite` | 设置邀请码有效期（`ttlSeconds: Long?`，`null` = 永久） |

```json
{
  "id": "dorm_01H...",
  "inviteCode": "K7M2QP",
  "inviteCodeIssuedAt": "2026-11-28T18:00:00+08:00",
  "inviteCodeTtlSeconds": 86400,
  "inviteCodeExpiresAt": "2026-11-29T18:00:00+08:00"
}
```

- 只有宿舍长可设（`3005`）；`null` = 永久；`>0` 且 ≤ 10 年（315 360 000 秒），否则 `1001`。
- 设置后以当前时间**重新签发**（`inviteCodeIssuedAt = now`），邀请码字符串不变。
- 加入时：码不存在 → `2002`；**已过期 → `2004`**（客户端提示「邀请码已过期，请向宿舍长要新码」）。

---

## 5. 学期配置（多学期，P10 起）

「学期」不由服务端写死：前端给模板，**起止日期由用户自选**，每个宿舍可以保存**多份**学期（用于统计查「上学期」）。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/dorms/current/terms` | 学期列表（`startDate` 升序） |
| POST | `/dorms/current/terms` | 新增学期 |
| PATCH | `/dorms/current/terms/{id}` | 修改学期（部分字段） |
| DELETE | `/dorms/current/terms/{id}` | 删除学期 |
| GET | `/dorms/current/term` | **旧接口（兼容）**：返回当前学期 |
| PUT | `/dorms/current/term` | **旧接口（兼容）**：更新最新一份，没有则创建 |

```json
{
  "id": "term_9f2c1a7b",
  "name": "第一学期",
  "startDate": "2026-09-01",
  "endDate": "2027-01-31",
  "updatedAt": "2026-11-28T12:00:00+08:00",
  "updatedBy": "u_01H..."
}
```

- 写入（POST/PATCH/DELETE）只允许宿舍长（`3005`）；校验：`startDate < endDate`、跨度 ≤ 400 天、`name` 1–20 字。
- 删除不存在的学期 → `1001`「学期不存在」。
- **当前学期** = `endDate` 最晚的那份；旧 `GET /dorms/current/term` 返回它；旧 `PUT` 更新它（没有则新建）。
- 从未配置时旧 `GET` 仍返回 `code = 0` + 全空串字段（**不要返回 `data: null`**）。
- 统计：`period=term` 时用 `termId` 指定的学期；不传则用当前学期；指定了不存在的学期 → `1001`；没有学期 → 回落本月并标 `fallback`。

前端默认模板（用户可改）：

| 学期 | 默认区间 |
| --- | --- |
| 第一学期 | 09-01 ~ 次年 01-31 |
| 第二学期 | 02-20 ~ 同年 07-10 |

---

## 6. 账单

### 6.1 列表

```http
GET /expenses?limit=20&cursor=<opaque>&tz=Asia/Shanghai&settle=unsettled
```

```json
{
  "items": [
    {
      "id": "exp_01H...",
      "amountMinor": 3200,
      "currency": "CNY",
      "note": "外卖",
      "payerId": "u_01H...",
      "payerName": "Kernix",
      "occurredAt": "2026-11-28T12:30:00+08:00",
      "createdAt": "2026-11-28T12:31:00+08:00",
      "updatedAt": "2026-11-28T12:31:00+08:00",
      "version": 2,
      "headHash": "sha256:9f2c...",
      "historyCount": 2,
      "status": "active",
      "lastOp": "edit",
      "category": "water_electricity",
      "splits": [
        { "memberId": "u_01H...", "memberName": "Kernix", "amountMinor": 1600 },
        { "memberId": "u_02H...", "memberName": "室友", "amountMinor": 1600 }
      ],
      "settlement": {
        "status": "unsettled",
        "settledAt": null,
        "settledByEmail": "",
        "settledByName": "",
        "requestedAt": null,
        "requestedByEmail": "",
        "requestedByName": "",
        "requestNote": "",
        "proofUrl": null,
        "proofName": "",
        "rejectReason": "",
        "rejectedAt": null
      },
      "attachments": [
        {
          "id": "att_5b0c1d2e3f",
          "name": "receipt.jpg",
          "mime": "image/jpeg",
          "sizeBytes": 284313,
          "url": "/api/v1/files/file_9f3a?sig=…",
          "uploadedByEmail": "a@b.com",
          "uploadedByName": "Kernix",
          "createdAt": "2026-11-28T12:35:00+08:00",
          "isImage": true
        }
      ]
    }
  ],
  "nextCursor": null
}
```

- 固定按 `occurredAt` **倒序**（同时间按 `createdAt` 倒序、再按 `id` 兜底，保证稳定）。
- `version` / `headHash` 是该账单当前版本链的头，详情页用它做校验与并发控制。
- `historyCount` 是版本数（列表也要填）：客户端据此在列表右侧决定显示「改」徽标。
- `status`：`active` / `revoked`。**作废不删除**，作废的账仍在列表里（置灰 + 「作废」徽标），只是不计入统计。
- `lastOp`：最后一版动作 `create` / `edit` / `revoke`（后台动作是 `admin_*`，客户端按后缀归类）。
- `category`：`water_electricity` / `rent` / `daily` / `meal` / `other`，空串 = 未分类。
- `splits`：分摊明细（谁、应付多少分）；空数组 = 不分摊。服务端按人数均分，余数从 `splitMemberIds` 的第一位起各 +1 分。
- `settle`（P15 查询参数）：`unsettled` / `pending` / `settled`，不传 = 全部；过滤在服务端做，**翻页与统计口径一致**。
- `settlement` / `attachments`（P15）：**不参与版本链哈希**（和 `category` 同级），只在库里追加，
  每次变更写一条宿舍审计事件（`expense.settle_*` / `expense.attachment_*`）。

### 6.2 新增

```http
POST /expenses
Idempotency-Key: 3c9a...

{
  "amountMinor": 3200,
  "currency": "CNY",
  "note": "水电费",
  "payerId": "u_01H...",
  "occurredAt": "2026-11-28T12:30:00+08:00",
  "category": "water_electricity",
  "splitMemberIds": ["u_01H...", "u_02H..."]
}
```

- `amountMinor > 0`；`currency ∈ {CNY, USD, HKD}`；`note` ≤ 200 字符（可为空）。
- `category` 缺省/空串 = 未分类；其他值必须是 §6.1 列出的五个之一。
- `payerId` 必须是本宿舍成员，否则 `3004`；`splitMemberIds` 里任何一个不是成员同样 `3004`。
- `splitMemberIds` 缺省/空数组 = 不分摊（整笔由付款人承担）；重复项由服务端去重，顺序保留。
- `occurredAt` 缺省为服务端当前时间。
- 成功后服务端写入 `version = 1` 的创世 commit（见 `docs/expense-versions.md`）。

### 6.3 详情

```http
GET /expenses/{id}
```

返回 6.1 的单项结构 + `historyCount`。

### 6.4 编辑（每次编辑 = 一个 commit）

```http
PATCH /expenses/{id}
Content-Type: application/json

{
  "expectedVersion": 2,
  "amountMinor": 3500,
  "note": "外卖（加饮料）",
  "category": "meal",
  "splitMemberIds": ["u_01H...", "u_02H...", "u_03H..."]
}
```

- **只传要改的字段**，未出现的字段保持不变；`null` 表示显式清空（目前只有 `note` 允许清空）。
- **权限**：只有宿舍长能改（否则 `3005`）；已作废的账不能再改（`3006`）。
- 清空分摊传空数组 `[]`（与「缺省 = 不改」区分）；`category` 传空串 = 取消分类。
- 客户端约定（P6 起）：`kotlinx.serialization` 无法在同一 DTO 里区分「字段缺省」与「显式 null」，
  所以**清空 `note` 提交空字符串 `""`**（服务端 trim 后等价于空说明）；字段不出现 = 不修改。
- `expectedVersion` 为客户端看到的当前版本号；不匹配返回 `3002`，响应带最新版本：

  ```json
  { "code": 3002, "message": "账单已被修改，请刷新后重试", "data": { "latestVersion": 3, "latestHeadHash": "sha256:..." } }
  ```

- **客户端不得提交 `version` / `hash` / `prevHash` / `authorId` / `createdAt`**，这些字段一律由服务端生成；
  请求体里出现这些字段直接 `1001`。这是「只有服务器能写版本数据」的硬约束。
- 编辑成功后返回最新的账单结构（同 6.1 单项）。

### 6.5 版本历史（只读）

```http
GET /expenses/{id}/history?limit=50&cursor=<opaque>
```

```json
{
  "items": [
    {
      "version": 3,
      "hash": "sha256:b71e...",
      "prevHash": "sha256:9f2c...",
      "authorId": "u_01H...",
      "authorName": "Kernix",
      "createdAt": "2026-11-28T15:02:00+08:00",
      "origin": "user",
      "reason": "",
      "change": { "op": "edit", "fields": ["amountMinor", "note"] },
      "snapshot": {
        "amountMinor": 3500,
        "currency": "CNY",
        "note": "外卖（加饮料）",
        "payerId": "u_01H...",
        "occurredAt": "2026-11-28T12:30:00+08:00"
      }
    }
  ],
  "nextCursor": null
}
```

- 默认按 `version` **倒序**（最新在前）；校验链时需要升序，客户端自行反转或传 `order=asc`。
- 历史不可编辑、不可删除。
- `change.op` 取值：`create` / `edit` / `revoke` / `restore`，**以及后台动作**
  `admin_edit` / `admin_revoke` / `admin_restore`；`change.fields` 里除五个快照字段外，
  还可能出现 `category`（类别）与 `splitMemberIds`（分摊）—— 这两项**不参与链哈希**。
- `origin`：`user`（宿舍长在 App 里操作）/ `admin`（管理后台远程操作）；
  后台写的那一版 `authorId = u_<sha256(admin@conest.local)>`、`authorName = "系统管理员"`，
  `reason` 是后台填的原因（用户操作留空）。
- **客户端注意**：判断动作语义请按后缀匹配（`endsWith("revoke")`），不要只认字面量 `revoke`，
  否则后台作废会被渲染成「改」。参考实现：`ui/bills/ExpenseVisuals.kt` 的 `ExpenseOpKind`。

### 6.6 链校验

```http
GET /expenses/{id}/verify
```

```json
{ "valid": true, "checkedVersions": 3, "brokenAtVersion": null }
```

服务端按 6.5 的规则重算整条链。注意：**服务器管理员仍可以直接改库并重算整链**，
这个接口证明的是「库里现在的数据自洽」，不是「管理员没动过」——
要提升强度见 `docs/expense-versions.md` §6（外部锚定）。

### 6.7 统计

```http
GET /expenses/summary?period=day|week|month|year|term&termId=<id>&tz=Asia/Shanghai
```

```json
{
  "period": "month",
  "start": "2026-11-01",
  "end": "2026-11-30",
  "totals": [
    { "currency": "CNY", "totalMinor": 128600, "count": 14 },
    { "currency": "USD", "totalMinor": 2500, "count": 2 }
  ]
}
```

- **不做跨币种汇率换算**（未经确认，不擅自加）。UI 分币种展示；如果只关心一种币种，取对应项。
- `term` 使用 §5 的学期区间；不传 `termId` 时用「当前学期」（`endDate` 最晚的一份），没有学期时回落到「本月」并在 `data.fallback: true` 里标记；`termId` 指向不存在的学期 → `1001`。
- `week` 以周一为起点（ISO-8601）。
- **已作废（`status = revoked`）的账不计入任何周期的合计与笔数**，但记录本身保留、历史可查。

### 6.8 作废（不删除）

```http
POST /expenses/{id}/revoke

{ "expectedVersion": 3 }
```

```json
{
  "id": "exp_01H...",
  "version": 4,
  "status": "revoked",
  "lastOp": "revoke",
  "historyCount": 4,
  "amountMinor": 3500,
  "currency": "CNY"
}
```

- 账单**没有物理删除接口**：作废 = 追加一版 `op = "revoke"` 的 commit（`change.fields = []`），
  金额/说明/付款人等快照原样保留，版本链继续可校验（`docs/expense-versions.md` §2.3）。
- 只有宿舍长能作废（否则 `3005`）；已作废再作废 → `3006`；`expectedVersion` 不匹配 → `3002`。
- 作废后：不计入统计；列表与详情正常显示（界面置灰 + 「作废」徽标）；不能再编辑（`3006`）。
- 作废可以撤销（§6.9）；撤销同样是追加 commit，不删任何历史。

### 6.9 撤销作废（`restore`）

```http
POST /expenses/{id}/restore

{ "expectedVersion": 4 }
```

```json
{
  "id": "exp_01H...",
  "version": 5,
  "status": "active",
  "lastOp": "restore",
  "historyCount": 5
}
```

- 追加一版 `op = "restore"`、`change.fields = []` 的 commit，`status` 回到 `active`、`lastOp = restore`；**不删任何 commit**。
- 只有宿舍长能调（否则 `3005`）；当前不是作废状态 → `1001`（「这笔账没有作废，不需要恢复」）；`expectedVersion` 不匹配 → `3002`。
- 恢复后重新计入统计；列表徽标因为「改过」显示「改」，详情「变更记录」里能看到 `作废 → 恢复` 两条相邻记录（各自带时间与操作人）。

### 6.10 凭据附件（P15）

```http
POST /expenses/{id}/attachments
{ "fileId": "file_9f3a…", "name": "receipt.jpg", "mime": "image/jpeg", "sizeBytes": 284313 }

DELETE /expenses/{id}/attachments/{attachmentId}
```

- 先按 §3 的「直传两步」把文件传上来（单文件 ≤5 MB），再挂到账单上；**单笔最多 6 个**（超了 `3008`）；
- 任何宿舍成员都能挂（自己的转账截图），删除只有**上传者本人或宿舍长**（否则 `1007`）；
- 作废的账不能再挂（`3006`）；附件不写 commit，但会写宿舍审计（`expense.attachment_added` / `_removed`）；
- 两个接口都返回**更新后的完整账单**（同 §6.1 单项），客户端不用再拉一次。

### 6.11 还款状态（P15：已还 / 未还 / 待确认；P17：**成员提交 → 垫付人审核**）

```http
POST /expenses/{id}/settle/request   { "proofFileId": "file_9f3a…", "note": "微信转了 66" }
POST /expenses/{id}/settle/confirm   {}
POST /expenses/{id}/settle/reject    { "reason": "没收到" }
```

| 动作 | 谁能做 | 前置状态 | 结果 |
| --- | --- | --- | --- |
| `request`（提交还款申请） | **分摊到这笔账、且不是垫付人的成员** | `unsettled`，或本人已提交的 `pending` | `pending`（记 `requestedAt/By`、留言、凭据） |
| `confirm`（审核通过） | **只有垫付人**（`payerEmail`） | `pending` | `settled`（记 `settledAt/By`） |
| `reject`（驳回申请） | **只有垫付人** | `pending` | 回到 `unsettled`，记 `rejectReason` |

- **宿舍长不能代替垫付人审核**：钱是垫付人自己掏的，`confirm` / `reject` 只认这笔账的付款人（否则 `1007`）；
- 垫付人不能给自己提交申请（`1007`）；同一笔账同时只挂一份申请，别人已提交且待审核时再提交 → `3007`；
- 作废的账三种动作都拒绝（`3006`）；`confirm` 在没有待审核申请时直接调 → `3007`；
- 默认 **未还**，`payerId` 就是这个「垫付人」；`POST /expenses` 不传 `payerId` 时服务端直接取**宿舍长**
  （客户端也会把默认付款人选成宿舍长，两端一致）；
- `GET /expenses/summary` 多三个字段：`unsettledTotals`（同区间未还合计，按币种）、
  `pendingCount`、`settledCount` —— 账单页顶部「还没还 ¥x」就是它。

### 6.11.1 还款中心（P17）

```http
GET /settlements/mine
→ {
    items: [ RepaymentItemDto ],
    owesTotals: [ { currency, totalMinor, count } ],   // 我还欠多少（按币种）
    toPayCount, toReviewCount, waitingCount
  }
```

`RepaymentItemDto`：

```
{
  expenseId, note, currency, amountMinor, myShareMinor,
  payerId, payerName, payerPayQrUrl,
  status,            // unsettled / pending
  direction,         // pay（我该还的）/ review（等我审核）/ waiting（我提交的）
  occurredAt, requestedAt, requestedByName, requestNote, proofUrl, rejectReason
}
```

- 一次把主页「还款」卡与还款页要的东西都算好：`myShareMinor` 是我这一份（分摊人头均分，垫付人自己那份不算），
  `owesTotals` 只累加 `direction = pay` 的份额；
- `review` 只出现在**我是垫付人**、且有人提交了申请时；`waiting` 是我提交、等对方审核；
- 排序：待审核的排最前，其余按 `occurredAt` 倒序；未加入宿舍 → `2003`（客户端当空概览处理）。


### 6.12 谁欠谁 / 催收（P16）

```http
GET  /expenses/debts        → { items: [ { fromMemberId, fromName, toMemberId, toName, currency, amountMinor, count } ] }
POST /expenses/{id}/remind  → 最新账单
``` 

- `debts`：只统计**未还（`unsettled` + `pending`）且未作废**的账单，按「分摊人头 → 付款人」聚合；
  有分摊就按 `splits`，没有就按「宿舍其余成员」人均分（与账单页口径一致）；付款人自己那份不算欠款。
- `remind`：一键催收。服务端没有推送通道，所以它写一条宿舍审计 `expense.reminded`（对方下次打开能看到）并返回最新账单；
  自己垫付的账不能催自己（`400`），已还清 / 已作废也会被拒。

---

## 7. 实时通道（WebSocket）

```http
GET /realtime  （升级为 WebSocket）
Authorization: Bearer <accessToken>
```

```
wss://api.example.com/api/v1/realtime?since=<lastSeq>
```

### 7.1 帧格式

```json
{ "type": "expense.created", "seq": 1024, "ts": "2026-11-28T12:31:00+08:00", "data": { } }
```

- `seq` 单调递增，按宿舍维度计数；客户端记录 `lastSeq`，重连时带 `since` 续传。
- 心跳：客户端每 30s 发 `{"type":"ping"}`，服务端回 `{"type":"pong","ts":"..."}`；60s 无 pong 视为断线。
- 重连退避：1s → 2s → 4s → 8s → 16s → 30s（封顶），恢复后先拉一次全量再续传。

### 7.2 事件

| type | 触发 | data |
| --- | --- | --- |
| `member.joined` | 新成员加入宿舍 | `{ "member": { id, nickname, avatarUrl, joinedAt } }` |
| `member.updated` | 成员改昵称/头像 | `{ "member": { id, nickname, avatarUrl } }` |
| `dorm.updated` | 宿舍名/学期配置变化 | `{ "dorm": { id, name }, "term": { ... } }` |
| `expense.created` | 新账单 | `{ "expense": { ...同 6.1 单项 } }` |
| `expense.edited` | 账单被编辑 | `{ "expense": { ...同 6.1 单项 } }` |

- 事件只做「通知 + 最小载荷」，客户端收到后按需拉详情，避免推送体过大。
- 断线补偿（P4 视情况实现）：`GET /realtime/events?sinceSeq=1024&limit=100` 返回遗漏事件。

---

## 8. Mock 约定（P0–P6 联调期）

| 项 | 值 |
| --- | --- |
| 开关 | `gradle.properties` → `conest.mockApi=true`（默认） |
| 邮箱验证码 | 固定 `123456` |
| 接口基地址 | 占位 `https://api.example.com/api/v1/` |
| 延迟 | 每个 Mock 方法 250–400ms，保证加载态真实可见 |
| 数据 | 内存态，杀进程重置；不落盘（令牌除外，由 App 的 DataStore 保存） |
| 实时推送 | P4 用定时器模拟 `member.*` 事件 |

### 8.1 认证相关的 Mock 行为（P1）
| 场景 | 行为 |
| --- | --- |
| 验证码 | 任意 `purpose` 都返回成功，实际校验值固定 `123456` |
| 注册 | 邮箱/昵称/密码按 §2 规则校验；验证码错 → `1003`；同邮箱二次注册 → `1002` |
| 登录 | 任意合法邮箱 + 合法密码即可登录（未注册邮箱也能进，便于联调）；`error@conest.local` → `1004` |
| 令牌 | `mock.<base64(用户 JSON)>.<过期时间戳>`，`GET /me` 直接从令牌还原用户，因此杀进程重开仍是登录态 |
| 刷新 | `POST /auth/refresh` 用令牌里的用户重新签发；令牌过期/被改 → `1005` |
| 登出 | 返回 `code = 0`、`data = null` |

### 8.2 个人资料相关的 Mock 行为（P2）

| 场景 | 行为 |
| --- | --- |
| `PATCH /me` | 写入 `filesDir/mock_profiles.json`（键 = 邮箱），返回更新后的完整资料；`null` 字段表示不改 |
| `GET /me` | 有落盘资料就返回它，否则从令牌还原（所以改完昵称重启仍在） |
| 头像地址 | Mock 阶段客户端回填的是本地 `file://.../files/avatars/avatar_*.jpg`，**不是网络图片**；接 OpenList 后换成 https 地址 |
| `GET /avatars/presets` | 返回 `preset_01..04` 四条占位地址，P2 只打通链路、界面不展示 |
| `POST /files/upload-ticket` | `sizeBytes <= 0` 或 `> 5 MB` → `4001`；否则返回模拟的 OpenList 票据与 `fileUrl` |

### 8.3 宿舍相关的 Mock 行为（P3）

| 场景 | 行为 |
| --- | --- |
| `POST /dorms` | 宿舍名 1–20 字；已在宿舍 → `2001`；成功生成 6 位邀请码（大写字母 + 数字，排除 I/O/0/1） |
| `POST /dorms/join` | 邀请码必须 6 位；无效 → `2002`；已在宿舍 → `2001`；成功把邮箱加入成员列表 |
| `GET /dorms/current` | 未加入 → `2003`（客户端翻译成空态）；已加入 → 宿舍信息（`memberCount` = 成员数） |
| 存储 | `filesDir/mock_dorms.json`：`dorms[]` + `assignments{email → dormId}`，所以重启后宿舍与成员关系仍在 |
| 成员列表 | P4 才有 `GET /dorms/current/members`；P3 只返回 `memberCount` |

### 8.4 学校名单（P3.6）

客户端内置两份名单（`assets/`，版本 1），启动选校时先比对版本，服务端更新才下载：

| 接口 | 返回 | 说明 |
| --- | --- | --- |
| `GET /schools/catalog` | `{ version, middleCount, universityCount, updatedAt }` | `version` 单调递增；与客户端缓存版本比较 |
| `GET /schools/middle` | `School[]` | 全量中学，字段 `name/province/city/initial`（与 assets 同结构） |
| `GET /schools/university` | `School[]` | 全量高校，同上 |

客户端流程：`catalog.version > 本地版本` → 下载两份 → 落盘 `filesDir/schools/` + `meta.json`（存版本）
→ 内存缓存作废 → 下次读文件。下载失败或离线 → 继续用内置名单，不阻塞选校。

Mock 行为：`catalog.version = 2`（比内置 1 新），两份名单直接回吐 assets 内容，
因此首次进选校页会真实走一遍「下载 → 落盘 → 读缓存」；之后版本相同即 `UpToDate`。

### 8.5 成员与实时通道的 Mock 行为（P4）

| 场景 | 行为 |
| --- | --- |
| `GET /dorms/current/members` | 由 `mock_dorms.json` 的 `memberEmails` + 加入时间生成；昵称/头像取 `mock_profiles.json`，没有则用邮箱前缀 |
| 排序 | `joinedAt` 升序，同时间按 `id`（与真实后端一致，保证列表稳定） |
| 实时推送 | `MockRealtimeClient` 每 15s 给当前宿舍**真的**加一个 `roommateN@conest.local` 并发 `member.joined`（总数上限 4，超过即停止） |
| 连接生命周期 | `MainScreen` 的 `DisposableEffect` 控制：进主界面连接、登出/销毁断开 |
| 客户端反应 | `member.joined` → 同时刷新宿舍（成员数）与成员列表；`member.updated` → 只刷成员列表；`dorm.updated` → 刷宿舍 |

### 8.6 账单相关的 Mock 行为（P5）

| 场景 | 行为 |
| --- | --- |
| 存储 | `filesDir/mock_expenses.json`（`expenses[]`，含 `dormId` / `payerEmail`），重启后账单仍在 |
| `GET /expenses` | 只返回**当前宿舍**的账，按 `occurredAt` 倒序 → `createdAt` 倒序 → `id` 倒序（时间按 Instant 比较，不同偏移也能排对） |
| 分页 | `limit` 收在 1–100（客户端首屏传 20）；`cursor` 为 `idx:<offset>`（真实后端是不透明串），没有更多时 `nextCursor = null` |
| `tz` | 列表出参是带偏移量的 ISO-8601（Mock 用设备时区生成），不按 `tz` 换算；`tz` 只影响统计（P6）的日期切分 |
| `POST /expenses` | 校验：金额 ≤ 0 → `3003`、币种/说明非法 → `1001`、付款人不在本宿舍 → `3004`、`occurredAt` 解析失败 → `1001` |
| 幂等 | `Idempotency-Key` → 账单 id 的内存映射（进程内有效；真实后端保留 24h），同 key 重放返回首次结果 |
| 版本链 | 成功写入 `version = 1` 的创世 commit，`headHash` 按 `docs/expense-versions.md` §3 计算（canonical JSON + SHA-256），与文档测试向量逐字节一致 |
| 没有宿舍 | 返回 `2003`，客户端翻译成「先去建宿舍」的引导（不是错误态） |

### 8.7 账单编辑 / 历史 / 校验 / 统计 / 学期的 Mock 行为（P6）

| 场景 | 行为 |
| --- | --- |
| 存储 | 每条账单在 `mock_expenses.json` 里带 `commits[]`（version / hash / prevHash / op / fields / snapshot）；P5 的旧数据加载时按当前快照补一条 v1 创世 commit 并重算链头 |
| `GET /expenses/{id}` | 当前宿舍的账单才可见，否则 `3001`；`historyCount = commits.size` |
| `PATCH /expenses/{id}` | `expectedVersion != version` → `3002`；只比较实际变化的字段生成 `change.fields`；无变化不写 commit；否则追加一版并更新链头 |
| `GET /expenses/{id}/history` | 默认 version 倒序，`order=asc` 升序；`limit` 1–100，`cursor` 同列表用 `idx:<offset>` |
| `GET /expenses/{id}/verify` | 按 `docs/expense-versions.md` §3 重算整链，返回 `valid / checkedVersions / brokenAtVersion` |
| `GET /expenses/summary` | `day` / `week`（周一为起点）/ `month` / `year` / `term`；`tz` 决定按哪个时区切日；`term` 未配置 → 回落本月并 `fallback: true`；按币种分组，不换算汇率 |
| `GET /dorms/current/term` | 未配置返回空串字段（见 §5）；`PUT` 校验 `startDate < endDate`、跨度 ≤ 400 天 |
| 客户端本地校验 | 详情页用 `order=asc` 拉全量历史（单页 100），按同一套 canonical 规则重算；不一致只在界面提示「第 X 版校验失败」，不阻断查看 |

### 8.8 作废 / 分摊 / 类别的 Mock 行为（P9）

| 场景 | 行为 |
| --- | --- |
| 存储 | `mock_expenses.json` 每条记录新增 `category` / `splitEmails` / `status` / `lastOp`；`mock_dorms.json` 新增 `leaderEmail` |
| 老数据迁移 | 账单缺 `lastOp` → 取 `commits.last().op`；宿舍缺 `leaderEmail` → 取 `memberEmails.first()`（P9 之前没有创建者记录） |
| 宿舍长 | 创建者默认 `leaderEmail = 自己`；`POST /dorms/current/leader` 只有现任宿舍长能调，目标必须是本宿舍成员 |
| 权限 | `PATCH` / `revoke` 先校验调用者是宿舍长，否则 `3005`；已作废再改/再作废 → `3006` |
| `POST /expenses/{id}/revoke` | 追加 `op = revoke` 的 commit（`fields = []`），`status = revoked`、`lastOp = revoke`、`version += 1`，不删任何历史 |
| `POST /expenses/{id}/restore` | 追加 `op = restore` 的 commit（`fields = []`），`status = active`、`lastOp = restore`、`version += 1`；非作废状态 → `1001` |
| 分摊 | `splitMemberIds` 去重后映射成邮箱集合；出参 `splits[]` 用 `ExpenseValidation.splitShares` 均分（余数从前往后各 +1 分） |
| 统计 | 已作废的账一律不进 `GET /expenses/summary` |
| 幂等 | 同 8.6（仅进程内） |

切换真实后端：`conest.mockApi=false` + `conest.apiBaseUrl=http://10.0.2.2:8080/api/v1/`（模拟器访问宿主机），业务代码零改动。

---

## 9. 宿舍管理审计日志（P10）

宿舍的所有管理动作都由**服务端**追加一条只读事件，客户端只能读、没有任何写接口。

```http
GET /dorms/current/audit?limit=50&cursor=<idx:0>&type=dorm.renamed
```

```json
{
  "items": [
    {
      "id": "evt_01H...",
      "type": "dorm.renamed",
      "actorId": "u_01H...",
      "actorName": "Kernix",
      "targetId": "dorm_01H...",
      "targetName": "3 号楼 512",
      "detail": "\"3 号楼 512\" -> \"3 号楼 512B\"",
      "createdAt": "2026-11-28T17:20:00+08:00"
    }
  ],
  "nextCursor": null
}
```

| type | 触发时机 |
| --- | --- |
| `dorm.created` | 创建宿舍 |
| `dorm.renamed` | 改宿舍名 |
| `dorm.leader_transferred` | 转让宿舍长 |
| `dorm.member_removed` | 移除成员 |
| `dorm.invite_ttl_changed` | 设置邀请码有效期 |
| `term.created` / `term.updated` / `term.deleted` | 学期增 / 改 / 删 |

- 仅本宿舍成员可读（否则 `2003`）；`createdAt` 倒序；`limit` 1–100，`cursor` 用 `idx:<offset>`。
- 服务端存储为 append-only（`server/data/dorm_events.json`），**不提供修改或删除接口**；客户端界面只做展示。
- P15 新增类型：`expense.attachment_added` / `expense.attachment_removed` /
  `expense.settle_requested` / `expense.settle_confirmed` / `expense.settle_rejected`
  （凭据与还款状态都不进版本链，但都必须留痕）。

---

## 10. 管理仪表盘（P10 / P11，P15 加鉴权）

```http
GET /            → text/html（原生 HTML/CSS/JS，零 CDN；`web/` 打进 jar）
GET /app.css /app.js /favicon.svg → 静态资源
GET /login       → text/html（后台口令登录页，服务端渲染、无 JS）
POST /api/v1/admin/session      → 表单 token=… → 302 + Set-Cookie
DELETE /api/v1/admin/session    → 清 cookie
GET /api/v1/admin/overview → JSON
```

`/` 是给运维看的管理后台（Apple HIG + Linear 视觉：浅/深色、侧边栏、表格、时间线、骨架屏、Web 终端）。
P11 时这里全是**只读**接口；P12 起增加了写接口（邮箱配置 / 宿舍与用户管理 / 改账 / 重写历史），
P13 又加了**容器内命令执行**——也就是说后台现在等于「数据管理员 + 容器 shell」，**只能在本机 / 可信内网暴露**。

### 10.1 后台账号登录（P16：账号密码，与客户端账号完全隔离）

| 项 | 值 |
| --- | --- |
| 账号表 | `server/data/admin_accounts.json`（**与 `profiles.json` 两套**：App 宿舍账号 ≠ 后台管理员账号） |
| 初始超级管理员 | 账号 **`CoNest`**，密码 **16 位随机**；只在**首次启动日志**里打印一次，库里只存 PBKDF2 摘要 |
| 权限模型 | `super` 超级管理员（能管账号、清空运营审计）/ `admin` 普通管理员（其余都能用） |
| 登录 | `POST /api/v1/admin/session`（表单或 JSON：`username` / `password`）→ `Set-Cookie: conest_admin_session=<sessionId>; HttpOnly; SameSite=Lax; Max-Age=28800` |
| 会话 | 内存会话 8 小时，重启失效；改密码 / 禁用 / 删账号会立刻踢掉该账号的所有会话 |
| 脚本 / curl | 登录响应里的 `X-Admin-Session` 头，或 `X-Admin-Token: <adminToken>`（运维旁路，等同超管） |
| 保护范围 | 后台页面 `/` 与 `/api/v1/admin` 下的全部接口（含 Web 终端） |
| 放行 | `/login`、`POST /api/v1/admin/session`、静态资源、`GET /api/v1/health`、公开头像 `/api/v1/avatars/...`、`GET /api/v1/files/...`（自己校验签名） |
| 失败响应 | 页面类 → `302 /login`；接口类 → `401` + `{"code":1005}`；`web/app.js` 收到 401 自动跳登录页 |

账号管理（仅超管）：

```http
GET    /api/v1/admin/accounts
POST   /api/v1/admin/accounts        { "username": "ops", "displayName": "值班", "role": "admin", "password": "" }
PATCH  /api/v1/admin/accounts/{id}   { "role": "admin", "disabled": false, "password": "…" }
DELETE /api/v1/admin/accounts/{id}
GET    /api/v1/admin/me
```

- `password` 留空 = 服务端生成 16 位，并在**这一次响应**里用 `initialPassword` 回一次（之后永远不再返回）；
- 不能删除 / 降级 / 禁用自己；不能把最后一个可用的超级管理员降级或禁用（`403`）；
- 账号与客户端用户互不影响：删掉后台管理员不会动任何宿舍数据。

默认头像库（P16）：

```http
GET    /api/v1/admin/avatars            → { version, items[] }
POST   /api/v1/admin/avatars            { "name": "…", "mime": "image/png", "dataBase64": "data:image/png;base64,…" }  # ≤2 MB
PATCH  /api/v1/admin/avatars/{id}       { "enabled": false, "name": "…", "order": 3 }
DELETE /api/v1/admin/avatars/{id}
POST   /api/v1/admin/avatars/publish    → { version }
```

- 上传后默认启用；`publish` 只把版本号 +1（客户端每次打开「预设头像」都会重新拉 `GET /avatars/presets`）；
- 客户端看到的顺序：内置 8 张 → 后台上传且启用的（按 `order`）。

审计与版本链的可编辑 / 可清空（P16）：

```http
GET    /api/v1/admin/dorm-events?type&q&limit&cursor
PATCH  /api/v1/admin/dorm-events/{id}      { "detail": "…" }
DELETE /api/v1/admin/dorm-events/{id}
DELETE /api/v1/admin/dorm-events?type=…    → { removed }

PATCH  /api/v1/admin/audit-ops/{id}        （仅超管）
DELETE /api/v1/admin/audit-ops/{id}        （仅超管）
DELETE /api/v1/admin/audit-ops?action=&targetType=   （仅超管）→ { removed }

DELETE /api/v1/admin/expenses/{id}/commits/{version}
DELETE /api/v1/admin/expenses/{id}/commits
```

- 宿舍审计：客户端永远只读，后台可改说明 / 删单条 / 按类型清空；
- 运营审计：只有超管能改 / 删 / 清空；**清空动作本身还写一条 `audit.clear`**（谁清的、清了多少）；
- commit：删一版或清空历史都会**重算整条链**（`reseal`），`GET /expenses/{id}/verify` 仍然通过；
  清空 = 只保留最后一版并重编号成 v1（至少留 1 版，全删会被拒）。

`GET /api/v1/health`（**公开**，不查库、不鉴权）给 Docker healthcheck 用：

```json
{ "status": "ok", "time": "2026-11-29T01:04:49+08:00" }
```

> 为什么单独加：后台加了口令后 `/admin/overview` 会 401，如果健康检查还打它，容器会被一直判成 unhealthy。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/admin/overview` | 计数、近 14 天序列、最近审计、路由表、存储文件 |
| GET | `/api/v1/admin/dorms?limit&cursor&q` | 宿舍列表（邀请码 / 宿舍长 / 成员数 / 学期数 / 邀请码过期时间） |
| GET | `/api/v1/admin/users?limit&cursor&q` | 用户列表（昵称 / 邮箱 / 学校 / 所属宿舍） |
| GET | `/api/v1/admin/expenses?limit&cursor&q&status` | 跨宿舍账单（类别 / 状态 / 版本 / 付款人） |
| GET | `/api/v1/admin/audit?limit&cursor&type` | 全站审计（倒序，可按 type 过滤） |
| GET | `/api/v1/admin/endpoints` | 路由清单 + 归属 + **用途说明 / 调用方**（`desc` / `audience`，来自 `EndpointCatalog`） |
| GET | `/api/v1/admin/schools` | 名单版本与数量（同 `/schools/catalog`） |
| GET | `/api/v1/admin/schools/items?type&q&limit&cursor` | 学校名单**逐条分页**：`type=middle\|university`，`q` 搜校名/省份/城市 |
| GET | `/api/v1/admin/terminal` | 终端信息：shell / 用户 / 当前目录 / 示例命令 |
| POST | `/api/v1/admin/terminal/exec` | 在服务端容器内执行一条命令（见 §14） |

```json
// GET /api/v1/admin/overview（节选）
{
  "version": "0.13.0",
  "uptime": "1 小时 2 分 3 秒",
  "counts": { "users": 3, "dorms": 3, "expenses": 9, "commits": 10, "auditEvents": 5,
              "mailCodes": 4, "mailLogs": 12, "adminAuditEvents": 16 },
  "series": [ { "date": "2026-11-28", "count": 3, "amountMinor": 12345 } ],
  "recentEvents": [ { "type": "dorm.renamed", "actorName": "Alice", "createdAt": "..." } ],
  "routes": [ { "method": "GET", "path": "/api/v1/me" } ],
  "stores": [ { "name": "dorms.json", "sizeBytes": 1600, "exists": true } ],
  "system": {
    "hostname": "conest", "osPretty": "Ubuntu 22.04.4 LTS", "kernel": "Linux 6.6.0 x86_64",
    "shell": "/bin/bash", "shellVersion": "GNU bash, version 5.1.16(1)-release",
    "terminal": "web(sh)", "containerized": true,
    "serverUptime": "3 分 12 秒", "osUptime": "2 天 4 小时 9 分 1 秒",
    "dataDir": "/data", "dataDirWritable": true, "javaVersion": "17.0.17", "processors": 8
  },
  "dataFiles": [
    { "name": "profiles.json", "group": "账号", "purpose": "用户账号：昵称 / 头像 / 学校 / 密码摘要 / 禁用状态",
      "path": "/data/profiles.json", "sizeBytes": 1200, "exists": true, "kind": "json" }
  ]
}
```

- 分页统一 `cursor = idx:<offset>`，`limit` 1–100，`nextCursor == null` 表示没有更多。
- **无鉴权**：只用于本机 / 内网排查；同源同值，页面与 JSON 计数一致。
- `system` / `dataFiles` 是 P13 新增：概览页拿它渲染「系统」卡与数据文件 chips，系统状态页拿它渲染全量环境。
- 「接口实验室」页会列出**客户端预留但尚未使用**的接口（`GET /avatars/presets`、`POST /files/upload-ticket` 标 `stub`，`GET /realtime` 标 `not_implemented`），点击 GET 行可直接看响应/错误信封。

---

## 11. 邮箱系统（P12，后台）

客户端只消费 `POST /auth/email/code`（§2.1）与注册/登录；下面这些都属于**运营后台**
（`http://<host>:8080/` 的「邮箱系统」页），无鉴权，仅本机 / 内网使用。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/admin/mail` | 配置 + 模板 + 今日计数 + 事件类型白名单 |
| PUT | `/api/v1/admin/mail/config` | 改 SMTP / 发送邮箱 / 测试收件人 / 限流策略 |
| PUT | `/api/v1/admin/mail/template` | 改模板（标题 / 纯文本 / HTML，占位符见下） |
| POST | `/api/v1/admin/mail/preview` | 用示例数据渲染模板（不发信、不写日志） |
| POST | `/api/v1/admin/mail/test` | 发一封测试信（可走当前模板或自定义正文） |
| POST | `/api/v1/admin/mail/code` | 管理员替某个邮箱手动签发验证码（跳过冷却与日限流） |
| GET | `/api/v1/admin/mail/logs` | 全部生成 / 投递 / 核对日志（`at` 倒序，`idx:` 游标） |
| GET | `/api/v1/admin/mail/codes` | 在途验证码（`all=1` 连历史一起给） |
| DELETE | `/api/v1/admin/mail/codes/{id}` | 手动作废一个验证码 |
| DELETE | `/api/v1/admin/mail/logs` | 清空日志（可按 `kind` 只清一类） |

### 11.1 配置字段与两种模式

| 字段 | 说明 |
| --- | --- |
| `enabled` | `false` = **捕获模式**（默认）：不连 SMTP，验证码只写日志；`true` = 真实发送 |
| `host` / `port` / `security` | `ssl`（465）/ `starttls`（587）/ `plain`（25） |
| `username` / `password` | SMTP 认证；`PUT` 时 `password` 传空串 = **保持原密码** |
| `fromAddress` / `fromName` / `replyTo` | 发件人信息（`fromAddress` 空则退回 `username`） |
| `testMode` / `testTarget` | 测试模式：所有验证码邮件**改投** `testTarget`，真实收件人仍记在日志里 |
| `codeLength` | 4–8 位，默认 6 |
| `codeTtlSeconds` | 60–3600 秒，默认 600 |
| `cooldownSeconds` | 0–3600 秒，默认 60 |
| `dailyLimitPerEmail` | 单邮箱 24h 上限，默认 10 |
| `maxAttempts` | 单条验证码最多错几次，默认 5（超过即 `locked`） |
| `acceptUniversalCode` | 额外接受 `123456`（仅本地联调，默认关） |
| `exposeCodeInResponse` | `POST /auth/email/code` 回带 `devCode`（仅本地联调，默认开） |

`GET /admin/mail` 额外返回 `mode`（`smtp` / `capture`）、`smtpReady` 与 `warnings`（配置提醒，不阻断保存）。

### 11.2 模板与占位符

模板三段：`subject` / `text` / `html`，保存时**必须**至少在一段里出现 `{{code}}`，否则 `1001`。

| 占位符 | 含义 |
| --- | --- |
| `{{code}}` | 验证码（核心） |
| `{{email}}` | 收件邮箱 |
| `{{purpose}}` / `{{purposeLabel}}` | 用途代码 / 中文名 |
| `{{ttlMinutes}}` / `{{ttlSeconds}}` | 有效期 |
| `{{appName}}` | 应用名（CoNest） |
| `{{time}}` | 发送时间（`yyyy-MM-dd HH:mm:ss`） |
| `{{nickname}}` | 收件人昵称（没有则邮箱前缀） |
| `{{ip}}` | 请求来源 IP |

- 未登记的占位符**原样保留**（不报错），`GET /admin/mail` 会在 `unknownPlaceholders` 里列出来。
- 纯文本模板也用于 HTML 缺失时的兜底正文。

### 11.3 日志事件

`code.issued`（生成）/ `mail.sent` / `mail.failed` / `code.verified`（核对通过）/
`code.rejected`（输错）/ `code.expired` / `code.locked` / `code.invalidated` /
`mail.test` / `config.updated` / `template.updated`。

一条日志的字段：`id / at / kind / level / email / deliveredTo / purpose / code / channel / result /
message / ip / requestId / durationMs / attempt`（`code` 只在后台可见）。

### 11.4 存储（`server/data/mail.json`）

```json
{
  "config": { "...": "见 11.1" },
  "template": { "subject": "…", "text": "…", "html": "…", "updatedAt": "…" },
  "codes": [
    { "id": "mc_…", "email": "a@b.com", "purpose": "register", "code": "244847",
      "issuedAt": "…", "expiresAt": "…", "attempts": 0, "maxAttempts": 5,
      "status": "active", "deliveredTo": "a@b.com", "channel": "capture",
      "consumedAt": null, "lastAttemptAt": null }
  ],
  "logs": [ { "id": "ml_…", "at": "…", "kind": "code.issued", "…": "…" } ]
}
```

- 验证码状态：`active` / `used` / `expired` / `locked` / `invalidated`；
- 只保留最近 500 条验证码（终态且超过 24h 的清掉）、最近 3000 条日志；
- 同邮箱同用途重新发送时，旧码立刻 `invalidated`（不会两个码同时可用）。

---

## 12. 宿舍与用户管理（P12，后台写接口）

后台可以**新建宿舍 / 改名 / 归档 / 拉人 / 移出 / 转让宿舍长 / 换邀请码**，以及
**建账号 / 改昵称学校 / 禁用 / 重置密码 / 调整宿舍**。客户端接口不变。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/v1/admin/dorms` | 建宿舍（`name`、可选 `leaderEmail`、`note`） |
| GET | `/api/v1/admin/dorms/{id}` | 宿舍详情（成员 / 学期 / 账单规模 / 链状态） |
| PATCH | `/api/v1/admin/dorms/{id}` | 改名 / 归档（`archived`）/ 备注 |
| POST | `/api/v1/admin/dorms/{id}/members` | 拉人（`email`，`move=true` 时从原宿舍移出） |
| DELETE | `/api/v1/admin/dorms/{id}/members/{userId}` | 移出成员（宿舍长需先转让） |
| POST | `/api/v1/admin/dorms/{id}/leader` | 转让宿舍长 |
| POST | `/api/v1/admin/dorms/{id}/invite` | 设有效期 `ttlSeconds`（`null` = 永久）/ `rotate=true` 换新码 |
| POST | `/api/v1/admin/users` | 后台建账号（可指定初始 `dormId`） |
| GET | `/api/v1/admin/users/{id}` | 账号详情（宿舍 / 账单规模 / 最近登录） |
| PATCH | `/api/v1/admin/users/{id}` | 昵称 / 学校 / `disabled` |
| POST | `/api/v1/admin/users/{id}/password` | 重置密码（PBKDF2 重新加盐） |
| POST | `/api/v1/admin/users/{id}/dorm` | 调整宿舍（`dormId=null` = 移出） |

规则：

- **宿舍 UID**：每间宿舍有一个给运营看的短编号 `uid`（`D` + 6 位大写字母数字，如 `DXBHHHP`），
  老数据在加载时自动补、库内唯一；列表 / 详情 / 搜索都支持。
- **归档不删除**：`archived=true` 后宿舍不再出现在客户端（`GET /dorms/current` 仍按成员关系解析，
  客户端侧不感知），账单 / commit / 审计全部保留，可 `archived=false` 恢复。
- **一人一宿舍**：拉人 / 调整宿舍默认强制迁移（先从原宿舍摘掉）。
- **宿舍长被移出时**自动把最早加入的成员提为新宿舍长，不会出现「有成员但没有宿舍长」。
- **禁用账号**：`disabled=true` 后 `POST /auth/login` 返回 `1004`（不暴露「已禁用」）；
  令牌是无状态的，已签发的 accessToken 到期前仍可用（与既有设计一致）。
- 所有写操作都会往 `admin_audit.json` 追加一条带 `before` / `after` 的记录（见 §13.4）。

---

## 13. 账单审计（P12，后台）

客户端账单接口（§6）完全不变；后台多了「按宿舍分组的账单 + commits」视图，
以及两个写入口（改账 / 重写历史）。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/admin/ledger` | 全部宿舍的账单汇总（笔数 / commit 数 / 金额 / 改过多少 / 链状态） |
| GET | `/api/v1/admin/ledger/{dormId}?limit&cursor&q&status&commits=1` | 某宿舍的账单（`commits=1` 时带 commit） |
| GET | `/api/v1/admin/expenses/{id}` | 单笔账单 + 全部 commit + 链校验结果 |
| PATCH | `/api/v1/admin/expenses/{id}` | 后台改账（追加 `admin_edit` commit） |
| POST | `/api/v1/admin/expenses/{id}/revoke` | 后台作废（`admin_revoke`） |
| POST | `/api/v1/admin/expenses/{id}/restore` | 后台撤销作废（`admin_restore`） |
| POST | `/api/v1/admin/expenses/{id}/tags` | 只改标签（不动版本链） |
| POST | `/api/v1/admin/expenses/{id}/rewrite` | **重写某一版快照并重算整链**（必须填理由） |
| GET | `/api/v1/admin/audit-ops` | 后台操作留痕（可按 `action` / `targetType` / `q` 过滤） |

`PATCH` 请求体（只带要改的字段，`expectedVersion` 必填）：

```json
{
  "expectedVersion": 2,
  "amountMinor": 3500,
  "currency": "CNY",
  "note": "外卖（后台改）",
  "occurredAt": "2026-11-28T19:30:00+08:00",
  "payerId": "u_…",
  "category": "meal",
  "status": "active",
  "tags": ["待复核"],
  "reason": "对账差异"
}
```

语义：

- 追加一版 `op = admin_edit` 的 commit，`authorId = u_<sha256(admin@conest.local)>`、`origin = admin`、
  `reason` 原样写进 commit；哈希由服务端重算，所以 `GET /expenses/{id}/verify` 仍然 `valid`。
- 账单打上 `admin-patched` 标签、`adminPatchCount += 1`、`adminEditedAt/By` 更新；
  出参 `modified = version > 1 || adminPatchCount > 0` —— 后台列表上的「改过 / 原始」就是它。
- `expectedVersion` 不匹配 → `3002`（带 `latestVersion` / `latestHeadHash`）。
- 作废 / 恢复同样只追加 commit，不删任何历史。

### 13.1 重写历史（`rewrite`）

```json
{ "version": 1, "amountMinor": 3100, "note": "补齐真实金额", "reason": "对账差异" }
```

- 只改**指定版本**的五项快照（金额 / 币种 / 说明 / 时间 / 付款人）；
- 从该版起按顺序重算 `hash`，并把后续版本的 `prevHash` 全部改成新链（整链仍然自洽）；
- 目标 commit 标 `rewritten = true`，账单加 `chain-rewritten` 标签；
- `reason` 必填 → 否则 `1001`；
- 与 `PATCH` 的区别：`PATCH` 是**向前追加**，`rewrite` 是**改历史**。审计能查到最后一次重写的前后值。

### 13.2 出参

```json
{
  "id": "exp_…", "dormUid": "DXBHHHP", "dormName": "3 号楼 512",
  "amountMinor": 3500, "currency": "CNY", "note": "外卖（后台改）",
  "version": 2, "headHash": "sha256:…", "status": "active", "lastOp": "admin_edit",
  "category": "meal", "tags": ["待复核", "admin-patched"],
  "historyCount": 2, "adminPatchCount": 1, "modified": true,
  "verifyValid": true, "verifyBrokenAt": null,
  "commits": [
    { "version": 1, "op": "create", "origin": "client", "rewritten": true, "reason": "补齐真实金额",
      "authorName": "Kernix", "hash": "sha256:…", "prevHash": "sha256:…",
      "createdAt": "…", "fields": ["amountMinor"],
      "snapshot": { "amountMinor": 3100, "currency": "CNY", "note": "外卖", "occurredAt": "…", "payerId": "u_…" } }
  ]
}
```

### 13.3 存储（只新增字段，向后兼容）

`expenses.json` 每条账单新增：

| 字段 | 说明 |
| --- | --- |
| `tags` | 自由标签（`admin-patched` / `chain-rewritten` 由服务端自动加） |
| `adminPatchCount` | 后台改过几次 |
| `adminEditedAt` / `adminEditedBy` | 最近一次后台改动 |
| `commits[].origin` | `client` / `admin` |
| `commits[].reason` | 后台操作理由 |
| `commits[].rewritten` | 该版快照是否被重写 |

`dorms.json` 新增 `uid` / `archived` / `archivedAt` / `note`；
`profiles.json` 新增 `disabled` / `disabledAt` / `lastLoginAt`。

### 13.4 运营审计（`server/data/admin_audit.json`）

```json
{
  "entries": [
    {
      "id": "aa_…", "at": "…", "action": "bill.patch",
      "targetType": "bill", "targetId": "exp_…", "targetName": "exp_…（CNY 35.0）",
      "summary": "后台改账（v1 → v2）：对账差异",
      "before": "{\"amountMinor\":3200,…}", "after": "{\"amountMinor\":3500,…}",
      "actor": "系统管理员", "ip": "127.0.0.1", "requestId": "req_…"
    }
  ]
}
```

- **append-only**：没有修改 / 删除接口；
- `action` 取值：`dorm.*` / `user.*` / `bill.*` / `mail.*`（见 `AdminAuditActions`）；
- 分页 `idx:<offset>`，可按 `action` / `targetType` / 关键词过滤。

---

## 14. Web 终端（P13，后台）

给运营/排障用的**容器内 shell**：直接读 `/data` 里的 JSON、跑 `grep` / `du` / `ps`，不用再 `docker exec`。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/admin/terminal` | 终端信息：shell / shellPath / cwd / user / home / hostname / 容器标记 / 示例命令 |
| POST | `/api/v1/admin/terminal/exec` | 执行一条命令 |

```json
// POST /api/v1/admin/terminal/exec
{ "cmd": "ls -la /data", "cwd": "/data", "timeoutMs": 10000 }
```

```json
{
  "stdout": "total 48\ndrwxr-xr-x 2 conest conest 4096 ...\n",
  "stderr": "",
  "exitCode": 0,
  "durationMs": 37,
  "cwd": "/data",
  "truncated": false
}
```

语义：

- 每条命令起一个 `sh -c`（Windows 上是 `cmd /c`）子进程；**`cwd` 跨命令保留**，环境变量与后台进程**不保留**
  （不维护长驻 PTY，避免一条卡住的命令把整个终端拖死）。
- `cd <path>` 由服务端自己解析（不启子进程），路径不存在 → `1001`；`cd` 不带参数去 `$HOME`。
- 输出：`stdout` / `stderr` 分开，各上限 **200 000 字符**，超过置 `truncated = true`；
  超时默认 **10s**（可传 `timeoutMs`，上限 30s），超时强杀并返回 `exitCode = 124` + 提示。
- stdin 立即关闭：`cat` / `read` 这类命令拿到 EOF 直接退出，不会把终端挂住。
- **每条命令都进 `admin_audit.json`**（`action = terminal.exec`，`summary` 是命令原文 + exit code，输出不入库）。
- 它连的是**容器里的** shell（非 root 用户 `conest`），不是宿主机 Docker CLI；容器里没有 `docker` 命令。

安全边界：后台面板本身**没有鉴权**（`docs/api.md` §10），终端又等于容器内的任意命令执行，
所以只能在本机 / 可信内网暴露；上公网前必须先加后台登录（见 `PROJECT.md` 下一步候选）。

---

## 15. 客户端更新（P18）

客户端 ↔ 后台共用的「更新通道」。客户端检查是**公开接口**（登录前也要能查到），
后台部分在 `/api/v1/admin/app` 下，需要后台登录。

### 15.1 客户端：检查更新（公开）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/app/update?channel=stable&versionCode=1` | 该通道里最新的已发布版本（没有则 `latest = null`） |
| GET | `/api/v1/app/download/{id}.apk` | 后台上传的 APK 本体（公开、可缓存 300s） |

```json
{
  "enabled": true,
  "channel": "stable",
  "latest": {
    "id": "rel_7bd85669",
    "versionName": "1.1.0",
    "versionCode": 2,
    "channel": "stable",
    "notesZh": "· 新增多语言\n· 新增设置页",
    "notesEn": "- i18n\n- settings screen",
    "downloadUrl": "http://192.168.1.20:8080/api/v1/app/download/rel_7bd85669.apk",
    "sizeBytes": 22240299,
    "sha256": "7f5ca220…",
    "forceUpdate": false,
    "publishedAt": "2026-12-01T18:14:00+08:00"
  },
  "minSupportedVersionCode": 0,
  "checkedAt": "2026-12-01T18:14:00+08:00"
}
```

语义：

- **谁是最新**：同通道里 `published = true` 且 `versionCode` 最大的一条；
  「是不是新版本」由客户端自己比 `latest.versionCode > BuildConfig.VERSION_CODE`。
- **强制更新**：`latest.forceUpdate = true`，或当前 `versionCode < minSupportedVersionCode`（更硬）。
- **下载地址**：填了外部链接就原样给（`/` 开头会补本机 origin），否则拼
  `<endpointUrl 或 本机 origin>/api/v1/app/download/<id>.apk`；两个都没有时给空串。
- **说明双语**：一次给 `notesZh` + `notesEn`，客户端按当前语言挑，缺英文回落中文。
- **总开关**：`enabled = false` 时客户端静默跳过（不弹窗、不报错）。

### 15.2 后台：版本管理（需要后台登录）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/admin/app` | 总览：开关 / 下载入口 / 最低支持版本 / 版本列表 / GitHub 构建能力 |
| PATCH | `/api/v1/admin/app/settings` | 改 `enabled` / `endpointUrl` / `minSupportedVersionCode` |
| POST | `/api/v1/admin/app/releases` | 登记版本（`versionName` / `versionCode` / `channel` / 双语说明 / 外链 / 强制 / 发布） |
| PATCH | `/api/v1/admin/app/releases/{id}` | 改任意字段（同名校验：`versionCode` 不能重复） |
| DELETE | `/api/v1/admin/app/releases/{id}` | 删版本（连同 `data/apks/<id>.apk`） |
| PUT | `/api/v1/admin/app/releases/{id}/apk` | **原始字节**上传 APK（≤200 MB，自动算 `sha256` / `apkBytes`） |
| POST | `/api/v1/admin/app/build` | 触发 GitHub Actions（`ref` / `versionName` / `versionCode` / `applicationId` / `appName` / `iconUrl` / `channel` / `publishRelease`） |
| GET | `/api/v1/admin/app/builds` | 最近构建运行（`configured=false` 表示没配 token） |
| GET | `/api/v1/admin/reset/preview` | 清空前的规模预览（只读）：账号 / 宿舍 / 账单 / 审计 / 文件 / 版本数 |
| POST | `/api/v1/admin/reset` | 清空所有业务数据（**只有超管**；`confirm` 必须手打 `RESET`） |

**构建参数**（P18.1）：`AppBuildBody` 里除 `ref` / `channel` 外都能留空，
留空 = 用仓库里的值；填了就在这次构建里覆盖 `versionName` / `versionCode` /
`applicationId` / `app_name`（三套语言资源）/ 桌面图标（`iconUrl` 支持 http(s) 直链
或 `data:image/png;base64,…`）。`publishRelease=true` 时构建完顺手建 GitHub Release。

```json
// POST /api/v1/admin/app/build
{
  "versionName": "1.1.1",
  "versionCode": 3,
  "applicationId": "com.kernixdev.conest.beta",
  "appName": "CoNest Beta",
  "iconUrl": "https://example.com/icon.png",
  "publishRelease": false
}
```

**清空数据**（P18.1）：清用户 / 宿舍 / 账单与版本链 / 幂等键 / 宿舍审计 / 上传文件 /
后台上传的默认头像 / 邮箱验证码与日志；`includeAdminAudit`（默认 true）决定是否连运营审计一起清，
`includeAppReleases`（默认 false）决定是否连客户端更新的版本与 APK 一起清。
**始终保留**：后台管理员账号、SMTP 配置与邮件模板、`secret.key`。每个 store 都有
`reset()`（内存 + 文件），所以**不需要重启服务端**。

```json
// POST /api/v1/admin/reset
{ "confirm": "RESET", "includeAppReleases": false, "includeAdminAudit": true }
```

存储：`server/data/app_releases.json`（元数据）+ `server/data/apks/<id>.apk`（本体）。

### 15.3 GitHub 构建（可选）

服务端读 `githubRepo` / `githubToken` / `githubWorkflow` / `githubRef`
（`-Dconest.githubRepo=…`、配置文件项，或环境变量 `CONEST_GITHUB_REPO` / `CONEST_GITHUB_TOKEN` /
`CONEST_GITHUB_WORKFLOW` / `CONEST_GITHUB_REF`）。触发的是
`.github/workflows/android-release.yml` 的 `workflow_dispatch`，输入 `version_name` / `channel`。
没配时 `POST /admin/app/build` 返回 `ok = false` + 一段配置说明（不是 500）。

---

## 16. 变更记录

| 日期 | 变更 |
| --- | --- |
| 2026-11-28 | P0 冻结：响应包、错误码、认证、资料、宿舍、学期配置、账单（含编辑 + 版本链 + 校验）、WebSocket 事件、Mock 约定 |
| 2026-11-28 | P5 落地：`GET /expenses`（limit/cursor/tz）、`POST /expenses`（`Idempotency-Key`）已实现；Mock 行为补 §8.6 |
| 2026-11-28 | P6 落地：`GET /expenses/{id}`、`PATCH /expenses/{id}`（`expectedVersion`）、`history` / `verify`、`GET /expenses/summary`、`GET/PUT /dorms/current/term` 已实现；补 §5 空配置约定、§6.4 清空说明约定、§8.7 Mock 行为 |
| 2026-11-28 | P9 落地：账单**只作废不删除**（`POST /expenses/{id}/revoke`，`status` / `lastOp` / `historyCount`）、类别 `category`、分摊 `splitMemberIds` / `splits[]`；宿舍长 `leaderId` / `leaderName` / `role` 与 `POST /dorms/current/leader`；新增错误码 `3005` / `3006`；补 §8.8 Mock 行为 |
| 2026-11-28 | P9.1：作废可撤销（`POST /expenses/{id}/restore`，`op = restore`）；宿舍管理补齐 `PATCH /dorms/current`（改名）与 `DELETE /dorms/current/members/{memberId}`（移除成员） |
| 2026-11-28 | P10：多学期 CRUD（`/dorms/current/terms`，旧 `/term` 兼容）+ 统计 `termId`；邀请码有效期（`PATCH /dorms/current/invite`，新错误码 `2004`）；宿舍审计日志（`GET /dorms/current/audit`，只读）；`GET /me/removed`；管理仪表盘（`GET /` 与 `/api/v1/admin/overview`） |
| 2026-11-28 | P11：管理后台重构（原生 `web/` 资源 + 浅/深色 + 8 个页面）；新增只读管理接口 `admin/dorms`、`admin/users`、`admin/expenses`、`admin/audit`、`admin/endpoints`、`admin/schools`；`overview` 增加 `series`（近 14 天）；客户端启用预留接口 `GET /avatars/presets`（预设头像） |
| 2026-11-28 | P12：**邮箱系统**（真实 SMTP / 捕获模式、6 位验证码、模板占位符、生成与核对日志大框）；`POST /auth/email/code` 出参扩展 `delivered` / `channel` / `expiresInSeconds` / `devCode`；**宿舍与用户管理**（宿舍 UID、归档、拉人 / 移出 / 转让 / 建号 / 禁用 / 重置密码）；**账单审计**（按宿舍分组、`admin_edit` commit、标签、`rewrite` 重写历史、`admin_audit.json`）。新增 §11–§13 |
| 2026-11-28 | P13：信息架构收敛（侧栏只保留「宿舍与用户 / 账单审计」，旧 `#/dorms`、`#/users`、`#/expenses` 自动跳到新页；概览 KPI 可点；数据文件带用途）；`overview` 新增 `system` / `dataFiles`；`endpoints` 新增 `desc` / `audience`（`EndpointCatalog`，85 条全登记）；新增 **Web 终端** `GET/POST /admin/terminal`（§14） |
| 2026-12-01 | P18：**客户端更新通道**——公开 `GET /app/update` + `GET /app/download/{id}.apk`；后台 `GET/PATCH /admin/app`、`/admin/app/settings`、`/admin/app/releases`（增删改）、`PUT …/apk`（≤200 MB 原始字节）、`POST /admin/app/build`、`GET /admin/app/builds`。新增 §15 |
