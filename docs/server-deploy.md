# 服务端 Docker 部署（CoNest）

> 读者：要把 `:server` 放到一台 Linux 服务器（或本机 Docker Desktop）上长期跑的人。
> 相关文件：[`server/docker-compose.yml`](../server/docker-compose.yml)、[`server/Dockerfile`](../server/Dockerfile)、
> [`docs/server-address.md`](server-address.md)（客户端怎么连）、[`docs/api.md`](api.md)（接口契约）。

## 0. 一句话

在**仓库根**执行：

```bash
docker compose -f server/docker-compose.yml up -d --build
```

然后控制台开 `http://<服务器IP>:8080/`，初始超管账号 `CoNest`，密码**每次启动重新生成、只打印在容器日志里**。

## 1. 前置条件

| 项 | 要求 |
| --- | --- |
| Docker | 24+，`docker compose version` 能输出 v2 |
| 端口 | 8080 空闲（可改成 `8081:8080`） |
| 磁盘 | 镜像约 470 MB；数据卷从几 MB 起（JSON 全量重写，账单多了会变大） |
| JDK | **不需要**：镜像多阶段构建，JDK 只存在于构建阶段 |
| 网络 | 首次构建要在容器里跑 gradle 拉依赖，需要外网 |

## 2. 获取代码

```bash
git clone <你的仓库地址> conest
cd conest
```

构建上下文**必须是仓库根**（Dockerfile 要 `settings.gradle.kts`、`gradle/`、`shared/`、`server/`、
`app/src/main/assets/` 里的学校名单）。

## 3. 构建镜像（两种等价做法）

```bash
# A. 用 compose（推荐：会自动读 server/.env 里的 CONEST_ADMIN_TOKEN）
cd server
docker compose build

# B. 手工构建（在仓库根，末尾的 "." 不能省）
docker build -f server/Dockerfile -t conest-server .
```

- 首次约 3–5 分钟（容器内 `:server:installDist` + 下载依赖），之后改业务代码重建一般 20–60 秒（依赖层有缓存）。
- 仓库根的 `.dockerignore` 已排除 `.preview/`、`*/build/`、`.gradle/`、`local.properties`、`server/data/`、`server/.env`，
  构建上下文不会把这些本地文件塞进镜像（`local.properties` 里的内网地址也不会被打包）。

## 4. 启动与确认

```bash
cd server
docker compose up -d
docker compose ps          # STATUS 里要有 (healthy)
docker compose logs -f     # Ctrl+C 只是退出日志，不会停容器
```

compose 会创建：

| 对象 | 说明 |
| --- | --- |
| 容器 `conest-server` | `--restart unless-stopped`（宿主重启后自动拉起） |
| 命名卷 `conest-data` | 挂到容器 `/data`：全部 JSON + 上传文件 |
| 端口 | `8080:8080`（对外 `0.0.0.0`） |
| 健康检查 | 每 30s 打 `GET /api/v1/health`（公开接口，不需要登录） |

手工确认：

```bash
curl -fsS http://127.0.0.1:8080/api/v1/health      # {"code":0,...,"status":"ok"}
```

## 5. 第一次登录后台（超管密码怎么拿）

账号固定 `CoNest`，密码在**启动日志**里：

```bash
docker logs conest-server 2>&1 | grep -A5 初始超级管理员
# 或
docker compose -f server/docker-compose.yml logs conest-server 2>&1 | grep -A5 初始超级管理员
```

输出形如：

```
┃ 初始超级管理员密码（每次启动重新生成 · 只打印在这里 · 不存任何文件）
┃   账号：CoNest
┃   密码：xxxxxxxxxxxxxxxx
```

规则（P17 起）：

- 密码**每次启动重新生成**，只存在进程内存里；`/data` 下**没有**任何超管凭据
  （`admin_accounts.json` 只存普通管理员，超管那条即使被旧版本落盘过，启动时也会被清掉）；
- 所以初始超管**删不掉 / 改不了密码 / 禁不掉 / 降不了级**（接口返回 403，账号表上那一行只显示说明）；
- **忘了密码**：`docker restart conest-server`，日志会再打一行新的；
- 想要密码稳定的常驻账号：登录后在后台「账号管理」新建一个（角色可选「超级管理员」），
  这类账号的密码是落盘的 PBKDF2 摘要，重启照旧可用；
- 不要试图 `docker exec ... cat /data/admin_accounts.json` 找密码 —— 那里没有明文，也没有超管记录。

后台会话是内存里的 8 小时 HttpOnly cookie（`conest_admin_session`），**容器重启 = 所有后台会话失效**，需要重新登录。

## 6. 端口、网络与安全

- 只给内网用：把 compose 的 `ports` 改成 `"127.0.0.1:8080:8080"`，前面用 Nginx/Caddy 反代；
- 上公网必须加 HTTPS（客户端写 `conest.apiBaseUrl=https://api.example.com/api/v1/`），不要直接暴露 8080；
- 后台 `/` 与 `/api/v1/admin/**` 需要登录会话；脚本可用请求头 `X-Admin-Session: <sessionId>`；
- `server/.env` 的 `CONEST_ADMIN_TOKEN` 是**运维旁路**：带 `X-Admin-Token` 等同超级管理员，
  适合部署/巡检脚本，建议只在服务器本地保留（该文件已被 `.gitignore` 忽略）；
- 文件下载 `GET /api/v1/files/{id}?sig=…` 自带 HMAC 签名校验，可以公开；`GET /api/v1/avatars/preset/{n}.png` 也是公开可缓存。

## 7. 数据、备份与恢复

数据全在卷 `conest-data`（容器内 `/data`）：

```
profiles.json    用户（PBKDF2 摘要）
dorms.json       宿舍 / 成员 / 学期 / 邀请码 TTL
expenses.json    账单 + commit 链 + 还款状态 + 附件元数据
files/           上传本体（头像 / 收款码 / 凭据）
secret.key       令牌签名 + 文件签名密钥（丢了旧 token 与旧文件链接全失效）
mail.json        SMTP 配置 / 模板 / 验证码 / 日志
admin_audit.json 运营审计（append-only）
dorm_events.json 宿舍审计（append-only）
admin_accounts.json 普通管理员（**不含**初始超管）
avatars.json     默认头像库
```

备份（不停机）：

```bash
docker run --rm -v conest-data:/data -v "$PWD":/backup alpine \
  tar czf /backup/conest-data-$(date +%F).tgz -C /data .
```

恢复 / 迁移到新机器：

```bash
docker compose -f server/docker-compose.yml down
docker run --rm -v conest-data:/data -v "$PWD":/backup alpine \
  sh -c "rm -rf /data/* && tar xzf /backup/conest-data-YYYY-MM-DD.tgz -C /data"
docker compose -f server/docker-compose.yml up -d
```

- `secret.key` 一定要一起备份：换了密钥等于所有人重新登录、所有历史文件链接失效；
- 想在宿主机目录里直接看数据：把 compose 的 `volumes` 换成 `./data:/data`，再 `chown -R 10001:10001 ./data`
  （容器内以 uid 10001 的 `conest` 用户运行）。

## 8. 更新版本

```bash
git pull
docker compose -f server/docker-compose.yml up -d --build   # 重建并滚动替换
docker compose ps                                          # 等 (healthy)
docker logs conest-server 2>&1 | grep -A5 初始超级管理员      # 新密码
```

- 数据卷不受影响；容器重建 = 后台会话清空、超管换密码（普通管理员密码不变）；
- 只改了客户端或文档：不必重建服务端镜像；
- 回滚：升级前给旧镜像打标签（`docker tag conest-server:0.13.0 conest-server:prev`），
  回滚时把 compose 的 `image:` 指向 `conest-server:prev` 再 `up -d`（数据卷格式向后兼容；跨大版本前先备份）。

## 9. 常见问题

| 现象 | 原因 / 处理 |
| --- | --- |
| `port is already allocated` | 8080 被占（本机可能还有别的容器）：`docker ps` 查一下，或把 compose 改成 `"8081:8080"` |
| 状态一直是 `(unhealthy)` | `docker logs conest-server`；容器内自测 `docker exec conest-server curl -fsS http://127.0.0.1:8080/api/v1/health` |
| 后台能开但接口全 401 | 没登录或会话过期（8 小时）；重新打开 `/login` |
| 日志里没有「初始超级管理员」 | 只有 P17 及以后的镜像每次启动都打印；旧镜像只在首次启动打印。`docker logs --since 10m conest-server` 看这次启动的那一段 |
| 客户端提示「网络不可用」 | 先在**同一网络**的机器上 `curl http://<IP>:8080/api/v1/health`；模拟器/真机都建议用局域网 IP，改完 `local.properties` 要重新 `assembleDebug` |
| 新建的普通管理员登录不了 | 账号被禁用，或密码被重置过（重置会踢掉会话）；用超管在「账号管理」里启用 |
| 中文日志乱码 | 容器内 `LANG=C.UTF-8` 已设；Windows 上 `docker logs` 可能按 GBK 显示，重定向到文件后按 UTF-8 打开即可 |

## 10. 附：等价的手工 `docker run`

不用 compose 时：

```bash
docker run -d --name conest-server --restart unless-stopped \
  -p 8080:8080 \
  -v conest-data:/data \
  -e TZ=Asia/Shanghai \
  conest-server:0.13.0

docker logs conest-server 2>&1 | grep -A5 初始超级管理员
```

健康检查要自己加：`--health-cmd "curl -fsS http://127.0.0.1:8080/api/v1/health" --health-interval 30s`。
