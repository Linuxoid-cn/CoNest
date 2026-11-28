package com.kernixdev.conest.server.mail

import com.kernixdev.conest.server.store.StoredMailTemplate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/**
 * 邮件模板渲染：把 `{{占位符}}` 换成真实值。
 *
 * 设计约束（用户明确要求）：模板可在管理后台用**纯文本**改，验证码的位置用占位符表示，
 * 所以渲染必须是「无副作用、可预览、未知占位符原样保留」这三条：
 * 1. 只替换 `PLACEHOLDERS` 里登记的键，其它 `{{...}}` 原样留着（改错模板能一眼看出来）；
 * 2. 不解析表达式、不执行代码 —— 模板来自管理员，但不给它任何执行能力；
 * 3. 预览与真实发送走**同一个** [render]，避免「预览好看、发出去不一样」。
 */
object MailTemplateRenderer {

    /** 模板里可用的占位符（顺序即管理后台展示顺序）。 */
    val PLACEHOLDERS: List<Pair<String, String>> = listOf(
        "code" to "6 位验证码（核心占位符）",
        "email" to "收件邮箱",
        "purposeLabel" to "用途中文名（注册 / 登录 / 重置密码）",
        "purpose" to "用途代码（register / login / reset）",
        "ttlMinutes" to "有效期（分钟）",
        "ttlSeconds" to "有效期（秒）",
        "appName" to "应用名（CoNest）",
        "time" to "发送时间（yyyy-MM-dd HH:mm:ss）",
        "nickname" to "收件人昵称（没有则用邮箱前缀）",
        "ip" to "请求来源 IP",
    )

    private val PATTERN = Regex("\\{\\{\\s*([a-zA-Z0-9_]+)\\s*}}")

    private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /** 用途代码 → 中文名（未知用途原样返回）。 */
    fun purposeLabel(purpose: String): String = when (purpose.trim().lowercase()) {
        "" -> "邮箱验证"
        "register" -> "注册"
        "login" -> "登录"
        "reset" -> "重置密码"
        "manual" -> "管理员手动签发"
        else -> purpose.trim()
    }

    /** 用 [vars] 替换模板里的占位符；未知占位符原样保留。 */
    fun render(raw: String, vars: Map<String, String>): String =
        PATTERN.replace(raw) { match ->
            val key = match.groupValues[1]
            vars[key] ?: match.value
        }

    /** 渲染前检查模板里出现的未知占位符（管理后台保存时提示，不阻断）。 */
    fun unknownPlaceholders(raw: String): List<String> {
        val known = PLACEHOLDERS.map { it.first }.toSet()
        return PATTERN.findAll(raw).map { it.groupValues[1] }.filter { it !in known }.distinct().toList()
    }

    /** 渲染模板的三段，返回（subject, text, html）。 */
    fun renderAll(template: StoredMailTemplate, vars: Map<String, String>): Triple<String, String, String> =
        Triple(render(template.subject, vars), render(template.text, vars), render(template.html, vars))

    /** 预览 / 联调用的示例变量（不产生任何发送）。 */
    fun sampleVars(now: OffsetDateTime = OffsetDateTime.now()): Map<String, String> = mapOf(
        "code" to "123456",
        "email" to "roomie@conest.local",
        "purposeLabel" to "注册",
        "purpose" to "register",
        "ttlMinutes" to "10",
        "ttlSeconds" to "600",
        "appName" to "CoNest",
        "time" to now.format(TIME_FORMAT),
        "nickname" to "roomie",
        "ip" to "127.0.0.1",
    )

    /** 真实发送时的变量表。 */
    fun varsOf(
        code: String,
        email: String,
        purpose: String,
        ttlSeconds: Long,
        nickname: String,
        ip: String,
        appName: String = "CoNest",
        now: OffsetDateTime = OffsetDateTime.now(),
    ): Map<String, String> = mapOf(
        "code" to code,
        "email" to email,
        "purposeLabel" to purposeLabel(purpose),
        "purpose" to purpose,
        "ttlMinutes" to ((ttlSeconds + 59) / 60).toString(),
        "ttlSeconds" to ttlSeconds.toString(),
        "appName" to appName,
        "time" to now.format(TIME_FORMAT),
        "nickname" to nickname.ifBlank { email.substringBefore('@') },
        "ip" to ip.ifBlank { "-" },
    )

    /** 纯文本兜底：HTML 模板没配时用 text 生成一个极简 HTML。 */
    fun htmlFallback(text: String): String =
        "<pre style=\"font:14px/1.6 ui-monospace,Consolas,monospace;white-space:pre-wrap\">" +
            text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</pre>"
}
