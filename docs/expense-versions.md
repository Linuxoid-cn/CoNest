# 账单版本链（expense commits + hash chain）

> 决策来源：用户 2026-11-28 确认——**前端账单可编辑**，但每次编辑必须生成一个
> commit 并固化在服务端；只有服务器能写版本数据；用 JSON 存版本，借鉴 git + 哈希链，
> 篡改任意一版都会让后续版本验签失败。
> 参考实现（可执行规范）：[`tools/expense_chain_ref.py`](../tools/expense_chain_ref.py)

---

## 1. 目标 / 非目标

**目标**

1. 每张账单的每一次变更都是一条不可变 commit，可回溯「谁、什么时候、改了哪几个字段、改成什么」。
2. 任何一条历史被改动（金额、说明、作者、时间）、或被插入/删除，后续 commit 的 `prevHash` 校验就会断，**能定位到第一个断点**。
3. 普通宿舍成员（只能通过 API 操作）没有任何写历史的入口：编辑请求只带「改成什么」，**hash 与版本号由服务端生成**。

**非目标（必须说清楚，避免过度承诺）**

- **不阻止服务器管理员改库**。管理员有数据库权限，可以把改动做完再重算整条链，`GET /verify` 依然返回 `valid: true`。
  哈希链的正确定位是**「篡改取证 + 防普通成员抵赖 + 防局部/单点篡改」**，不是「防管理员」。
- 要真正防管理员，需要链头离开这台服务器（§6），这属于后续可选项，不在 P0–P6 范围内。

---

## 2. 数据模型

一张账单的版本链：`expenses` 表存「当前快照 + 链头」，`expense_commits` 表存不可变追加日志。

```json
{
  "expenseId": "exp_001",
  "version": 2,
  "authorId": "u_mock_001",
  "createdAt": "2026-11-28T15:02:00+08:00",
  "change": { "op": "edit", "fields": ["amountMinor", "note"] },
  "snapshot": {
    "amountMinor": 3500,
    "currency": "CNY",
    "note": "外卖（加饮料）",
    "occurredAt": "2026-11-28T12:30:00+08:00",
    "payerId": "u_mock_001"
  },
  "prevHash": "sha256:e64d612b...",
  "hash": "sha256:44d22080..."
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `expenseId` | string | 账单 id，链内恒定 |
| `version` | int | 从 1 开始连号，不允许跳号/复用 |
| `authorId` | string | 服务端从 token 取，**不接受客户端传入** |
| `createdAt` | string | 服务端时间，ISO-8601 带时区 |
| `change.op` | string | `create` / `edit` / `revoke` / `restore`（P9 起作废与撤销作废都走新 commit，不删历史） |
| `change.fields` | string[] | 本次实际变化的字段名，按字段名升序；`revoke` 为空数组 |
| `snapshot` | object | **本次提交后的完整快照**（不是 diff），字段固定为 §2.1 五项 |
| `prevHash` | string | 上一版 `hash`；`version == 1` 时为创世值 `sha256:` + 64 个 0 |
| `hash` | string | 本条 commit 的哈希，算法见 §3 |

### 2.1 snapshot 字段（固定集合）

`amountMinor`(long) / `currency`(CNY\|USD\|HKD) / `note`(string, ≤200) / `occurredAt`(ISO-8601) / `payerId`(string)

- 用快照而不是 diff：读历史不需要重放，校验与展示都简单；单条体积可控（≤ 1 KB）。
- 字段集合变了要发版本迁移（§5.3），不能悄悄加减字段，否则旧 commit 的 canonical 变了、整链校验全断。

### 2.2 账单的展示元数据（**不进哈希**）

P9 加了两个字段，只用于展示与筛选，**不写进 snapshot**，因此不影响 canonical 与已有 hash：

| 字段 | 位置 | 说明 |
| --- | --- | --- |
| `category` | 账单记录 + `change.fields` | `water_electricity` / `rent` / `daily` / `meal` / `other`，空串 = 未分类 |
| `splitMemberIds` / `splits[]` | 账单记录 + `change.fields` | 参与分摊的成员；每人应付由 `splitShares` 均分 |

- 变更是**可追溯的**：改类别/分摊会写一版 `edit` commit，`change.fields` 里出现 `category` / `splitMemberIds`，
  所以「谁在什么时候改了分摊」仍然能看到操作人与时间。
- 代价：这两个字段的**取值本身不被哈希覆盖**（理论上可以绕过链改分摊数字而不破坏校验）。
  真要防这一点，需要把它们并入 snapshot 并做一次链版本迁移（§5.3 的做法），当前先记在这里，不擅自扩大契约。
- 因此「金额相关的四要素 + 付款人」有强完整性，类别/分摊只有弱完整性（审计日志级）。

### 2.3 作废（`revoke`）

- 作废 = 追加 `version = 上一版 + 1`、`op = "revoke"`、`change.fields = []` 的 commit，
  `snapshot` 取作废时的现有快照（原样，不改金额/说明/付款人）。
- 账单记录上同时置 `status = revoked`、`lastOp = revoke`；**不删除任何 commit**。
- 链仍然连续可校验：`prevHash` 指向上一条 hash，canonical 里 `fields` 为空数组是合法写法
  （`app/src/test/.../ExpenseChainTest.kt` 有 `revoke commit keeps the chain valid` 用例）。
- 已作废的账不能再编辑（服务端 `3006`）、不计入统计；可以撤销作废（§2.4），但**不会删除任何 commit**。

### 2.4 撤销作废（`restore`）

- 撤销作废 = 追加 `version = 上一版 + 1`、`op = "restore"`、`change.fields = []` 的 commit，
  `snapshot` 与作废时一致（金额/说明/付款人不动），账单记录上置 `status = active`、`lastOp = restore`。
- 链仍然连续：`prevHash` 指向作废那一版的 hash；`canonical` 里 `fields` 是空数组，写法合法。
- 效果：作废与恢复两条记录在「变更记录」里各占一行（时间 + 操作人），列表徽标从「作废」变回「改」
  （因为 `historyCount > 1`）；统计重新包含这笔账。
- 语义上不允许「恢复 → 恢复」：当前不是 `revoked` 时服务端返回 `1001`。

---

## 3. 哈希算法（规范）

```
canonicalJson(commit) = JSON 规范化序列化（规则见下）
hash = "sha256:" + hex(sha256(UTF8(canonicalJson(commit 去掉 hash 字段))))
```

规范化规则（与 `tools/expense_chain_ref.py` 的 `canonical()` 等价，即 Python
`json.dumps(obj, ensure_ascii=False, separators=(",", ":"), sort_keys=True)`）：

1. **键按 Unicode 码点升序**递归排序。
2. 分隔符只有 `,` 和 `:`，**没有空格或换行**。
3. 非 ASCII 字符**原样保留**（UTF-8 字节），不做 `\uXXXX` 转义。
4. 字符串只转义 `"`、`\` 和 U+0000–U+001F 控制字符。
5. 数字为整数（金额单位「分」），布尔 `true`/`false`，`null` 显式输出。
6. 数组保序。

> 前端（Kotlin）如果要在本地校验，需要**自己实现**同样的 canonical（kotlinx.serialization 默认输出顺序是声明顺序，不是键序）。
> 建议先用 §4 的测试向量跑通，再写校验逻辑。

### 3.1 创世值

```
prevHash(version 1) = "sha256:" + "0".repeat(64)
```

### 3.2 测试向量（必须逐字节匹配）

`v1` 的 hash 输入（就是规范化后的 commit，去掉 `hash`）：

```
{"authorId":"u_mock_001","change":{"fields":["amountMinor","currency","note","occurredAt","payerId"],"op":"create"},"createdAt":"2026-11-28T12:31:00+08:00","expenseId":"exp_001","prevHash":"sha256:0000000000000000000000000000000000000000000000000000000000000000","snapshot":{"amountMinor":3200,"currency":"CNY","note":"外卖","occurredAt":"2026-11-28T12:30:00+08:00","payerId":"u_mock_001"},"version":1}
```

| version | prevHash（前 20 位） | hash |
| --- | --- | --- |
| 1 | `sha256:0000000000000000` | `sha256:e64d612b9ee742c1ac78942cf61598c830d8ac0ab181208b8fdbb023cfdf2341` |
| 2 | `sha256:e64d612b9ee742c1` | `sha256:44d22080ac9627bbbad50bc1bd9a280ef7e33edd9dde693c3cac045ac02b9b75` |
| 3 | `sha256:44d22080ac9627bb` | `sha256:46b7af9013e7734fd27f1d942c99f8c498effc44d71784fcabd849978ff01280` |

v2 的字段：`amountMinor 3200 → 3500`，`note "外卖" → "外卖（加饮料）"`，`fields = ["amountMinor","note"]`。
v3 的字段：只改 `note`，作者换成 `u_mock_002`。

---

## 4. 服务端写入流程

新增账单（`POST /expenses`）：

```sql
BEGIN;
-- 1) 幂等检查（Idempotency-Key 24h 内重复 → 直接返回上次结果）
-- 2) 校验 payerId 属于本宿舍、amountMinor > 0
INSERT INTO expenses (id, dorm_id, amount_minor, currency, note, payer_id, occurred_at, created_at, updated_at, version)
VALUES (..., 1, ...);
INSERT INTO expense_commits (expense_id, version, author_id, created_at, op, fields, snapshot, prev_hash, hash)
VALUES (:id, 1, :authorId, now(), 'create', :fields, :snapshot, :genesisPrev, :hash);
COMMIT;
```

编辑（`PATCH /expenses/{id}`）：

```sql
BEGIN;
-- SELECT ... FOR UPDATE 锁住该账单行（同一账单的编辑串行化）
SELECT version, head_hash FROM expenses WHERE id = :id AND dorm_id = :dormId FOR UPDATE;
-- expectedVersion != version → ROLLBACK，返回 3002 + 最新 version/headHash
-- 合并 patch → 新 snapshot；与旧 snapshot 比较得到 fields（空数组 = 无变化，直接返回当前状态，不写 commit）
INSERT INTO expense_commits (...);
UPDATE expenses SET snapshot..., version = version + 1, head_hash = :newHash, updated_at = now() WHERE id = :id;
COMMIT;
```

约束：

- **同一账单编辑必须串行**（行锁或 `expectedVersion` 乐观锁，二者取其一都行；两者叠加最稳）。
- `expense_commits` **只允许 INSERT**：数据库层面收回 `UPDATE/DELETE` 权限（管理员的运维账号除外，见 §1）。
- commit 与 `expenses` 当前快照的更新**必须在同一事务**，否则会出现「快照新、链头旧」。
- 编辑请求体里若出现 `version` / `hash` / `prevHash` / `authorId` / `createdAt`，服务端直接 `1001` 拒绝（`docs/api.md` §6.4）。

---

## 5. 客户端职责

### 5.1 前端能做/不能做

| 能做 | 不能做 |
| --- | --- |
| 提交 `expectedVersion` + 被改字段 | 提交任何 hash / 版本号 |
| 展示历史（`GET /history`） | 删除、改写历史 |
| 本地校验历史链（可选，见 5.2） | 把本地算的 hash 当成权威 |

### 5.2 本地校验（建议 P6 做「只读校验」展示）

1. 拉 `GET /expenses/{id}/history?order=asc` 全量（或分页拉完再拼）。
2. 用 §3 的 canonical + sha256 从 version 1 重算，逐条比对 `prevHash` 与 `hash`。
3. 第一个不一致的位置 → 在详情页标「该版本校验失败」，并提示「数据可能被修改过」。
4. 校验结果只作为**提示**，不阻断查看（避免用户因为一次客户端实现 bug 看不到账单）。

Kotlin 侧实现要点：

```kotlin
// 键序与分隔符必须与规范一致：不能用默认序列化器
fun canonical(commit: ExpenseCommitDto): String   // 自己拼，键名字典序，无空格，UTF-8 原文
fun sha256Hex(input: String): String              // MessageDigest("SHA-256")，小写 hex
fun hashOf(commit: ExpenseCommitDto) = "sha256:" + sha256Hex(canonical(commit.withoutHash()))
```

### 5.3 迁移 / 兼容

- `snapshot` 字段集合变更（例如以后加 `splitMode`）：必须写迁移脚本，**把整条链按新字段集合重算并保留旧链为 `_v1` 备份**，同时升级 `chainVersion` 字段；
  前端遇到不认识的 `chainVersion` 只展示历史、不做本地校验。
- 时间格式统一 `+08:00` 形式；不要混用 `Z`（会导致 canonical 字符串不同、hash 不同）。

---

## 6. 强化手段（可选，本期不做）

| 手段 | 防谁 | 成本 |
| --- | --- | --- |
| 客户端本地缓存「上次看到的 headHash」 | 管理员悄悄改历史 | 低（一个字段） |
| 服务端把每张账单的 headHash 定期写入只追加的外部存储（对象存储 WORM、Git 仓库、透明日志） | 管理员 + 库被换 | 中 |
| 第三方可信时间戳 / 公链锚定 | 上述全部 | 高，暂不考虑 |

结论：**「管理员能不能改」= 制度问题；「改了能不能被发现」= 哈希链；「发现后能不能证明」= 外部锚定。**
当前实现只保证第二项，第三项留给以后。

---

## 7. 已实现的交付物

| 文件 | 说明 |
| --- | --- |
| `docs/api.md` §6.4 / §6.5 / §6.6 | 编辑、历史、校验三个接口 |
| `core/validation/ExpenseChain.kt` | canonical + hash + 整链校验（Mock 写入、`/verify`、客户端本地校验共用） |
| `data/mock/MockExpenseStore.kt` | Mock 的 commit 链存储与 v1 迁移 |
| `tools/expense_chain_ref.py` | canonical + hash + verify 参考实现与测试向量生成器 |
| `docs/expense-versions.md` | 本文件（字段、算法、写入流程、前端职责） |

账单列表/新增在 **P5** 实现，详情、编辑、历史、链校验在 **P6** 实现；
`ExpenseChain` 已用本文 §3.2 的三条测试向量逐字节核对，并验证过「改一版快照 → 第 X 版校验失败」。
