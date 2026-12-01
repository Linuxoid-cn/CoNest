package com.kernixdev.conest.server.http

/**
 * 接口用途目录：给「接口实验室」用的一句话说明。
 *
 * 为什么要手写这张表：路由清单只能回答「有哪些接口」，回答不了「这个接口是干嘛的、
 * 谁在调、改了会影响谁」。所以每个注册路径都在这里登记一句中文用途 + 调用方，
 * 新增路由时忘了写会被 `AdminService.endpoints()` 的兜底标成「未登记说明」。
 */
object EndpointCatalog {

    data class Hint(val desc: String, val audience: String)

    private const val APP = "客户端"
    private const val ADMIN = "管理后台"
    private const val OPS = "运维"
    private const val BOTH = "客户端 + 后台"

    private val MAP: Map<String, Hint> = buildMap {
        // ---------------------------------------------------------------- 认证
        put("POST /api/v1/auth/email/code", Hint("发送邮箱验证码：真实 6 位码，带冷却 / 日限 / 尝试次数", APP))
        put("POST /api/v1/auth/register", Hint("注册：邮箱 + 验证码 + 密码，返回 accessToken / refreshToken", APP))
        put("POST /api/v1/auth/login", Hint("登录：带 code 时做邮箱二步校验；禁用账号返回 1004", APP))
        put("POST /api/v1/auth/refresh", Hint("用 refreshToken 换一对新令牌", APP))
        put("POST /api/v1/auth/logout", Hint("登出：无状态令牌，仅客户端清会话", APP))

        // ---------------------------------------------------------------- 个人资料
        put("GET /api/v1/me", Hint("当前用户资料（昵称 / 头像 / 学校）", APP))
        put("PATCH /api/v1/me", Hint("改昵称 / 头像 / 学校（null = 不改）", APP))
        put("GET /api/v1/me/removed", Hint("我最近被哪些宿舍移出：被移除提示页的数据源", APP))
        put("PUT /api/v1/me/pay-qr", Hint("设置 / 清除我的收款码（fileId 空 = 清除）", APP))
        put("GET /api/v1/avatars/presets", Hint("内置头像列表：8 张服务端渲染的 PNG（相对路径 + 中文名）", APP))
        put("GET /api/v1/avatars/preset/{n}.png", Hint("内置头像本体（PNG，公开，可缓存一天）", APP))
        put("POST /api/v1/files/upload-ticket", Hint("开文件直传票据：≤5 MB，返回 fileId / uploadUrl / 可显示的签名地址", APP))
        put("PUT /api/v1/files/{id}", Hint("上传文件原始字节（octet-stream，只能传自己开的票）", APP))
        put("GET /api/v1/files/{id}", Hint("读回文件：带 sig 签名（img/Coil）或有效登录令牌", APP))

        // ---------------------------------------------------------------- 宿舍
        put("POST /api/v1/dorms", Hint("创建宿舍：创建者成为宿舍长，返回 6 位邀请码", APP))
        put("POST /api/v1/dorms/join", Hint("用邀请码加入宿舍（过期 2004 / 无效 2002）", APP))
        put("GET /api/v1/dorms/current", Hint("当前宿舍信息（没宿舍返回 2003，客户端翻成空态）", APP))
        put("PATCH /api/v1/dorms/current", Hint("改宿舍名（仅宿舍长）", APP))
        put("GET /api/v1/dorms/current/members", Hint("成员列表：joinedAt 升序，先来的在前", APP))
        put("DELETE /api/v1/dorms/current/members/{memberId}", Hint("移除成员（仅宿舍长；历史账单保留）", APP))
        put("POST /api/v1/dorms/current/leader", Hint("转让宿舍长（仅现任宿舍长）", APP))
        put("PATCH /api/v1/dorms/current/invite", Hint("设邀请码有效期：null = 永久，>0 以当前时间重新签发", APP))
        put("GET /api/v1/dorms/current/term", Hint("旧单学期接口：返回「当前学期」= endDate 最晚的一份", APP))
        put("PUT /api/v1/dorms/current/term", Hint("旧单学期接口：更新当前学期，没有则创建", APP))
        put("GET /api/v1/dorms/current/terms", Hint("多学期列表（startDate 升序）", APP))
        put("POST /api/v1/dorms/current/terms", Hint("新增一份学期（仅宿舍长）", APP))
        put("PATCH /api/v1/dorms/current/terms/{id}", Hint("修改学期（名称 / 起止日期）", APP))
        put("DELETE /api/v1/dorms/current/terms/{id}", Hint("删除一份学期（仅宿舍长）", APP))
        put("GET /api/v1/dorms/current/audit", Hint("宿舍管理审计：改名 / 转让 / 移除 / 学期，客户端只读", APP))

        // ---------------------------------------------------------------- 账单
        put("GET /api/v1/expenses", Hint("账单列表：occurredAt 倒序，游标分页", APP))
        put("POST /api/v1/expenses", Hint("新增账单（Idempotency-Key 幂等，写 v1 创世 commit）", APP))
        put("GET /api/v1/expenses/summary", Hint("统计：日 / 周 / 月 / 年 / 学期，按币种合计（不做汇率）", APP))
        put("GET /api/v1/expenses/{id}", Hint("账单详情（当前快照 + 链头）", APP))
        put("PATCH /api/v1/expenses/{id}", Hint("编辑账单：expectedVersion 乐观锁，仅宿舍长", APP))
        put("POST /api/v1/expenses/{id}/revoke", Hint("作废：追加 revoke commit，不删除", APP))
        put("POST /api/v1/expenses/{id}/restore", Hint("撤销作废：追加 restore commit", APP))
        put("GET /api/v1/expenses/{id}/history", Hint("版本历史：全部 commit（order=asc 可升序）", BOTH))
        put("GET /api/v1/expenses/{id}/verify", Hint("链校验：服务端按 canonical 规则重算整条链", BOTH))
        // P15：凭据附件 + 已还 / 未还
        put("POST /api/v1/expenses/{id}/attachments", Hint("挂一个已上传的文件当凭据（图片或 ≤5 MB 文件，单笔最多 6 个）", APP))
        put("DELETE /api/v1/expenses/{id}/attachments/{attachmentId}", Hint("删除凭据（上传者或宿舍长）", APP))
        put("POST /api/v1/expenses/{id}/settle/request", Hint("欠款成员提交还款申请（可附凭据与留言），垫付人审核", APP))
        put("POST /api/v1/expenses/{id}/settle/confirm", Hint("垫付人审核通过还款申请：标记已还清", APP))
        put("POST /api/v1/expenses/{id}/settle/reject", Hint("垫付人驳回还款申请：回到未还并记原因", APP))
        put("GET /api/v1/settlements/mine", Hint("还款中心：我该还的 / 等我审核的 / 我提交的（含我欠合计）", APP))

        // ---------------------------------------------------------------- 学校 / 实时
        put("GET /api/v1/schools/catalog", Hint("学校名单版本号（客户端比对后决定是否下载）", APP))
        put("GET /api/v1/schools/middle", Hint("全量中学名单（约 2.5 万条）", APP))
        put("GET /api/v1/schools/university", Hint("全量高校名单", APP))
        put("GET /api/v1/realtime", Hint("WebSocket 实时通道：本期未实现（501），客户端靠轮询兜底", APP))

        // ---------------------------------------------------------------- 静态资源
        put("GET /", Hint("管理后台首页（原生 HTML，打进 jar）", ADMIN))
        put("GET /app.css", Hint("后台样式（设计 token + 组件）", ADMIN))
        put("GET /app.js", Hint("后台基础脚本：路由 / fetch / 概览 / 审计 / 接口 / 学校 / 系统", ADMIN))
        put("GET /admin-extras.js", Hint("后台扩展脚本：邮箱 / 宿舍与用户 / 账单审计 / 终端", ADMIN))
        put("GET /assets/{file}", Hint("后台静态资源（按文件名，防目录穿越）", ADMIN))
        put("GET /favicon.svg", Hint("站点图标", ADMIN))
        put("GET /favicon.ico", Hint("空响应，避免浏览器 404 刷日志", ADMIN))

        // ---------------------------------------------------------------- 后台只读
        put("GET /api/v1/admin/overview", Hint("概览：计数 / 近 14 天序列 / 最近审计 / 运行环境 / 数据文件", ADMIN))
        put("GET /api/v1/admin/dorms", Hint("宿舍列表：运营短编号 uid、邀请码、成员数、账单数、归档", ADMIN))
        put("GET /api/v1/admin/users", Hint("用户列表：昵称 / 邮箱 / 学校 / 所属宿舍 / 禁用", ADMIN))
        put("GET /api/v1/admin/expenses", Hint("全部账单（跨宿舍只读列表，按发生时间倒序）", ADMIN))
        put("GET /api/v1/admin/audit", Hint("全站宿舍审计时间线（可按 type 过滤）", ADMIN))
        put("GET /api/v1/admin/endpoints", Hint("接口清单 + 本表说明（接口实验室的数据源）", ADMIN))
        put("GET /api/v1/admin/schools", Hint("学校名单版本与数量（同 /schools/catalog）", ADMIN))
        put("GET /api/v1/admin/schools/items", Hint("学校名单逐条分页：type=middle|university，q 搜校名/省份/城市", ADMIN))

        // ---------------------------------------------------------------- 邮箱系统
        put("GET /api/v1/admin/mail", Hint("邮箱系统总览：SMTP 配置 + 模板 + 今日统计", ADMIN))
        put("PUT /api/v1/admin/mail/config", Hint("改 SMTP / 发件邮箱 / 测试收件人 / 限流参数", ADMIN))
        put("PUT /api/v1/admin/mail/template", Hint("改邮件模板（标题 / 文本 / HTML，必须含 {{code}}）", ADMIN))
        put("POST /api/v1/admin/mail/preview", Hint("用示例数据渲染模板（不发信、不写日志）", ADMIN))
        put("POST /api/v1/admin/mail/test", Hint("发一封测试邮件（走当前模板或自定义正文）", ADMIN))
        put("POST /api/v1/admin/mail/code", Hint("手动签发验证码：跳过冷却与日限流", ADMIN))
        put("GET /api/v1/admin/mail/logs", Hint("验证码生成 / 投递 / 核对 / 失败日志（倒序、可过滤）", ADMIN))
        put("GET /api/v1/admin/mail/codes", Hint("在途验证码（all=1 连历史一起给）", ADMIN))
        put("DELETE /api/v1/admin/mail/codes/{id}", Hint("手动作废一个验证码", ADMIN))
        put("DELETE /api/v1/admin/mail/logs", Hint("清空邮件日志（可按 kind 只清一类）", ADMIN))

        // ---------------------------------------------------------------- 宿舍写操作
        put("POST /api/v1/admin/dorms", Hint("后台建宿舍：可先不挂成员，也可指定已有账号当宿舍长", ADMIN))
        put("GET /api/v1/admin/dorms/{id}", Hint("宿舍详情：成员 / 学期 / 账单规模 / 链状态", ADMIN))
        put("PATCH /api/v1/admin/dorms/{id}", Hint("宿舍改名 / 归档（可恢复）/ 运营备注", ADMIN))
        put("POST /api/v1/admin/dorms/{id}/members", Hint("拉人进宿舍：move=true 时先从原宿舍移出", ADMIN))
        put("DELETE /api/v1/admin/dorms/{id}/members/{userId}", Hint("移出成员（宿舍长需先转让）", ADMIN))
        put("POST /api/v1/admin/dorms/{id}/leader", Hint("转让宿舍长", ADMIN))
        put("POST /api/v1/admin/dorms/{id}/invite", Hint("设邀请码有效期 / rotate=true 换新码", ADMIN))

        // ---------------------------------------------------------------- 用户写操作
        put("POST /api/v1/admin/users", Hint("后台建账号（可指定初始宿舍）", ADMIN))
        put("GET /api/v1/admin/users/{id}", Hint("账号详情：宿舍 / 账单规模 / 最近登录", ADMIN))
        put("PATCH /api/v1/admin/users/{id}", Hint("改昵称 / 学校 / 禁用（禁用后登录 1004）", ADMIN))
        put("POST /api/v1/admin/users/{id}/password", Hint("重置密码（PBKDF2 重新加盐）", ADMIN))
        put("POST /api/v1/admin/users/{id}/dorm", Hint("调整宿舍（dormId=null = 移出）", ADMIN))

        // ---------------------------------------------------------------- 账单审计
        put("GET /api/v1/admin/ledger", Hint("账单审计总览：按宿舍分组，含链校验与「改过」计数", ADMIN))
        put("GET /api/v1/admin/ledger/{dormId}", Hint("某宿舍的账单（commits=1 时带全部 commit）", ADMIN))
        put("GET /api/v1/admin/expenses/{id}", Hint("单笔账单 + 全部 commit + 链校验结果", ADMIN))
        put("PATCH /api/v1/admin/expenses/{id}", Hint("后台改账：追加 admin_edit commit，链保持自洽", ADMIN))
        put("POST /api/v1/admin/expenses/{id}/revoke", Hint("后台作废（admin_revoke）", ADMIN))
        put("POST /api/v1/admin/expenses/{id}/restore", Hint("后台撤销作废（admin_restore）", ADMIN))
        put("POST /api/v1/admin/expenses/{id}/rewrite", Hint("重写某一版快照并重算整链（必须填理由）", ADMIN))
        put("POST /api/v1/admin/expenses/{id}/tags", Hint("只改标签，不动版本链", ADMIN))
        put("GET /api/v1/admin/audit-ops", Hint("后台操作留痕：before/after、操作人、IP", ADMIN))

        // ---------------------------------------------------------------- 终端
        put("GET /api/v1/admin/terminal", Hint("终端信息：shell / 用户 / 当前目录 / 示例命令", OPS))
        put("POST /api/v1/admin/terminal/exec", Hint("在容器内执行一条 shell 命令（cwd 跨命令保留）", OPS))

        // ---------------------------------------------------------------- 客户端更新（P18）
        put("GET /api/v1/app/update", Hint("客户端检查更新（公开）：按通道给最新版本 + 说明 + 下载地址 + 强制下限", APP))
        put("GET /api/v1/app/download/{file}", Hint("下载后台上传的 APK（公开，浏览器/下载器直接取）", APP))
        put("GET /api/v1/admin/app", Hint("客户端更新总览：开关 / 下载入口 / 最低支持版本 / 版本列表 / GitHub 构建状态", ADMIN))
        put("PATCH /api/v1/admin/app/settings", Hint("改更新开关、下载入口前缀、最低支持 versionCode", ADMIN))
        put("POST /api/v1/admin/app/releases", Hint("登记一个客户端版本（版本名 / versionCode / 通道 / 中英说明 / 强制更新）", ADMIN))
        put("PATCH /api/v1/admin/app/releases/{id}", Hint("改一个版本（发布开关、强制更新、说明、外部下载链接）", ADMIN))
        put("DELETE /api/v1/admin/app/releases/{id}", Hint("删掉一个版本（连同上传的 APK 本体）", ADMIN))
        put("PUT /api/v1/admin/app/releases/{id}/apk", Hint("上传 APK 本体（原始字节，单包 ≤200 MB，自动算 sha256）", ADMIN))
        put("POST /api/v1/admin/app/build", Hint("触发 GitHub Actions 构建最新 APK（需要 githubRepo + githubToken）", ADMIN))
        put("GET /api/v1/admin/app/builds", Hint("最近几次 GitHub 构建运行（状态 / 结论 / 链接）", ADMIN))
        // P18.1：清空所有数据
        put("GET /api/v1/admin/reset/preview", Hint("清空前预览：将清掉多少账号 / 宿舍 / 账单 / 文件（只读）", OPS))
        put("POST /api/v1/admin/reset", Hint("清空所有业务数据（必须手打 RESET；保留后台账号与邮件配置）", OPS))
    }

    /** 查说明；没登记的路径给一句兜底（并在前端标成「未登记」）。 */
    fun of(method: String, path: String): Hint {
        MAP["${method.uppercase()} $path"]?.let { return it }
        val fallback = when {
            path.startsWith("/api/v1/admin") -> "后台接口（未登记说明）"
            path.startsWith("/api/v1") -> "客户端接口（未登记说明）"
            else -> "静态资源（未登记说明）"
        }
        return Hint(fallback, "未登记")
    }

    /** 已登记说明的条数（启动日志/自检用）。 */
    val size: Int get() = MAP.size
}
