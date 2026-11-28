# 发布到 GitHub：只留最纯净的代码

> 目标：仓库里**没有**你的宿舍名、邀请码、账号、内网 IP、本机绝对路径、运行数据。
> 现在这些都已经处理完了，这份文档是「以后怎么继续保持干净」的说明 + 操作手册。

---

## 1. 哪些东西永远不会进仓库（`.gitignore` 已经写好）

| 路径 / 文件 | 为什么 |
| --- | --- |
| `local.properties` | 本机 SDK 路径 + 你的 `conest.apiBaseUrl`（内网 IP 就在这里） |
| `server/.env` | **后台口令**（`CONEST_ADMIN_TOKEN`）——泄露就等于把后台交出去 |
| `server/data/`、`server/data-preview/` | 真实数据：用户、宿舍、账单、邮件日志、审计、`secret.key`、`files/`（头像/收款码/凭据） |
| `build/`、`.gradle/`、`.kotlin/`、`.idea/`、`.preview/` | 构建产物与本机 IDE 配置 |
| `*.keystore`、`*.jks`、`.env*`、`secrets.properties` | 签名与密钥 |
| `*.log`、`__pycache__/` | 临时文件 |

**验证方法**（一条命令，看会不会有大文件/数据被跟踪）：

```powershell
cd D:\Project\APP
git ls-files | Select-String "server/data|local.properties|\.keystore|\.env"
# 没有任何输出 = 干净
```

## 2. 已经清理掉的内容

| 原来 | 现在 |
| --- | --- |
| `PROJECT.md` 里的账号 `3891955863@qq.com`、`roomie`、`ame`、`docker` | 换成「自己注册的账号」这类描述 |
| 测试宿舍 `Docker－Do－rm512`、邀请码 `86BEWP` | 换成「测试宿舍A」/ 直接删掉 |
| 内网 IP `10.96.229.191` | 从 `gradle.properties` 移除，改放 `local.properties`（不入库） |
| `D:\Project\APP\server\data` 这类本机绝对路径 | 换成 `<仓库根>/server/data` |
| `HomeScreen` Preview 里的真名 `Kernix` / `3 号楼 512` | `preview@example.com` / 「同学」/ 「示例宿舍」 |

> 说明：`@conest.local`、`@example.com`、`127.0.0.1`、`10.0.2.2`、`192.168.1.20` 这类
> **示例/协议地址**是保留的 —— 它们是文档里的占位符，不是你的数据。

## 3. 每次 push 之前跑一次检查

```powershell
cd D:\Project\APP
.\tools\check-clean.ps1
```

- 输出 `clean: no personal/test data found in N tracked files` → 可以推；
- 输出 `found N suspicious line(s)` + 逐行位置 → 按提示换成占位符再跑。

它检查的规则（都写死在脚本里，可以自己加）：

| 规则 | 例子 |
| --- | --- |
| 具体内网 IP（白名单：`127.0.0.1` / `10.0.2.2` / `192.168.1.20` 等示例） | `10.96.229.191` |
| 个人邮箱域名 | `@qq.com`、`@gmail.com`、`@163.com` |
| 测试口令 / 邀请码 / 宿舍名 | `conest123`、`86BEWP`、`Docker－Do－rm512` |
| Windows 绝对路径 | `D:\Users\...`、`D:\Project\...` |
| 私钥与写死的凭证 | `BEGIN … PRIVATE KEY`、`password = "…"`、后台口令 `conest-…` |

## 4. 第一次推送到 GitHub 的完整顺序

```powershell
cd D:\Project\APP
.\tools\check-clean.ps1                    # 1. 必须先干净
git status --short                         # 2. 确认改动清单符合预期
git add -A
git commit -m "chore: 地址单一来源 + 远程作废同步 + 学校名单列表 + 视觉改版"
git remote -v                              # 3. 确认是 https://github.com/Linuxoid-cn/CoNest
git push origin main
```

如果这是**新仓库**：先在 GitHub 建空仓库（不要勾 README/.gitignore），再

```powershell
git remote add origin https://github.com/<你的账号>/<仓库>.git
git branch -M main
git push -u origin main
```

## 5. 历史里已经有脏数据怎么办

如果以前的 commit 里已经有账号/内网 IP，简单的删除文件是清不掉历史的（`git log -p` 还能看到）。
两条路：

1. **最省事**：如果这个仓库还没公开过，直接建一个新仓库推当前干净版本（历史不要了）；
2. **要保留历史**：用 `git filter-repo` 精确改写：

```powershell
# 先备份一份裸仓库，改坏了还能回来
git clone --mirror . ../CoNest-backup.git

pip install git-filter-repo
git filter-repo --replace-text replacements.txt
# replacements.txt 每行一条：旧内容==>新内容
#   3891955863@qq.com==>you@example.com
#   10.96.229.191==>192.168.1.20
#   Docker－Do－rm512==>测试宿舍A
git push --force --all
git push --force --tags
```

> 改写历史会改变所有 commit hash，协作者必须重新 clone；私有单仓库的话影响很小。

## 6. 想给别人的「最小可跑版本」

如果只是想让人看到能跑，不必给数据：

```powershell
# 1) 干净代码
git clone https://github.com/Linuxoid-cn/CoNest.git && cd CoNest
# 2) 建 local.properties（只写 SDK 路径和自己的服务器地址）
" sdk.dir=C\:\\path\\to\\sdk`nconest.apiBaseUrl=http://127.0.0.1:8080/api/v1/" | Set-Content local.properties
# 3) 起服务端（会自己生成空的 server/data）
.\gradlew.bat :server:run
# 4) 起客户端
.\gradlew.bat :app:assembleDebug
```

第一次启动 `server/data/` 是空的：注册一个账号 → 建宿舍 → 记一笔，就有数据了。
