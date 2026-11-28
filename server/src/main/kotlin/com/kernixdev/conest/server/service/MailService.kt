package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.http.AdminMailCodeListDto
import com.kernixdev.conest.server.http.AdminMailConfigBody
import com.kernixdev.conest.server.http.AdminMailConfigDto
import com.kernixdev.conest.server.http.AdminMailIssueBody
import com.kernixdev.conest.server.http.AdminMailLogListDto
import com.kernixdev.conest.server.http.AdminMailOverviewDto
import com.kernixdev.conest.server.http.AdminMailPlaceholderDto
import com.kernixdev.conest.server.http.AdminMailPreviewBody
import com.kernixdev.conest.server.http.AdminMailPreviewDto
import com.kernixdev.conest.server.http.AdminMailSendResultDto
import com.kernixdev.conest.server.http.AdminMailStatsDto
import com.kernixdev.conest.server.http.AdminMailTemplateBody
import com.kernixdev.conest.server.http.AdminMailTemplateDto
import com.kernixdev.conest.server.http.AdminMailTestBody
import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.EmailCodeDto
import com.kernixdev.conest.server.mail.MailTemplateRenderer
import com.kernixdev.conest.server.mail.SmtpMailer
import com.kernixdev.conest.server.store.AdminAuditActions
import com.kernixdev.conest.server.store.AdminAuditStore
import com.kernixdev.conest.server.store.MailCodeStatus
import com.kernixdev.conest.server.store.MailLogKinds
import com.kernixdev.conest.server.store.MailStore
import com.kernixdev.conest.server.store.ProfileStore
import com.kernixdev.conest.server.store.StoredMailCode
import com.kernixdev.conest.server.store.StoredMailConfig
import com.kernixdev.conest.server.store.StoredMailLog
import com.kernixdev.conest.server.store.StoredMailTemplate
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * 邮箱验证码 + SMTP 发送 + 全量日志。
 *
 * 一条验证码的完整生命周期（每一步都落一条日志，后台「邮箱系统」页的大框直接读）：
 * ```
 * code.issued → mail.sent / mail.failed
 *        ↓
 * code.verified | code.rejected → code.locked（尝试次数用尽）
 *                code.expired（超过 TTL）
 *                code.invalidated（重新发送 / 管理员作废）
 * ```
 *
 * 两条运行模式：
 * - **捕获模式**（`config.enabled = false`，默认）：不连 SMTP，验证码只写日志，
 *   本地联调不用配邮箱也能走通注册；
 * - **真实发送**（`config.enabled = true`）：走 [SmtpMailer]；
 *   若 `testMode` 打开，实际收件人统一改投 `testTarget`（真实收件人仍记在日志里）。
 */
class MailService(
    private val store: MailStore,
    private val profiles: ProfileStore,
    private val audit: AdminAuditStore,
    private val mailer: SmtpMailer = SmtpMailer(),
) {

    /** 验证结果：`ok = false` 时 [message] 是可直接展示的中文原因。 */
    data class VerifyOutcome(val ok: Boolean, val message: String = "")

    private val random = SecureRandom()

    // ------------------------------------------------------------------ 客户端侧：发码 / 校验

    /**
     * `POST /auth/email/code`：冷却 + 日限流 → 生成 → 渲染模板 → 发送（或捕获）→ 落日志。
     *
     * [force] = true 时跳过冷却与日限流（管理员手动签发用）。
     */
    @Synchronized
    fun requestCode(
        rawEmail: String,
        rawPurpose: String,
        ip: String,
        requestId: String,
        force: Boolean = false,
    ): EmailCodeDto {
        val email = normalizeEmail(rawEmail)
        AuthRules.emailError(email)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        val purpose = normalizePurpose(rawPurpose, allowManual = force)
        val config = store.config()
        val now = OffsetDateTime.now()

        if (!force) {
            enforceCooldown(email, purpose, config, now)
            enforceDailyLimit(email, config, now)
        }

        val code = generateCode(config.codeLength)
        val ttl = config.codeTtlSeconds.coerceIn(MIN_TTL_SECONDS, MAX_TTL_SECONDS)
        val deliveredTo = if (config.testMode && config.testTarget.isNotBlank()) {
            config.testTarget.trim()
        } else {
            email
        }

        // 同邮箱同用途只保留最新一条：旧码直接作废（否则「点了两次发送」会留下两个可用码）
        store.activeCode(email, purpose)?.let { previous ->
            store.replaceCode(previous.copy(status = MailCodeStatus.INVALIDATED))
            writeLog(
                kind = MailLogKinds.CODE_INVALIDATED, level = "warn", email = email, deliveredTo = previous.deliveredTo,
                purpose = previous.purpose, code = previous.code, channel = previous.channel, result = "replaced",
                message = "重新发送，旧验证码作废", ip = ip, requestId = requestId,
            )
        }

        val nickname = profiles.displayName(email)
        val vars = MailTemplateRenderer.varsOf(
            code = code,
            email = email,
            purpose = purpose,
            ttlSeconds = ttl,
            nickname = nickname,
            ip = ip,
        )
        val template = store.template()
        val (subject, textBody, htmlBody) = MailTemplateRenderer.renderAll(template, vars)

        val channel: String
        val delivered: Boolean
        var message: String
        var durationMs = 0L

        if (config.enabled && config.smtpReady()) {
            channel = "smtp"
            val result = mailer.send(config, deliveredTo, subject, textBody, htmlBody.takeIf { it.isNotBlank() })
            delivered = result.ok
            message = result.message
            durationMs = result.durationMs
        } else {
            channel = "capture"
            delivered = true
            message = "捕获模式：验证码只写入后台日志，没有真实投递（配好 SMTP 并打开 enabled 才会发信）"
        }

        store.addCode(
            StoredMailCode(
                id = MailStore.newId("mc_"),
                email = email,
                purpose = purpose,
                code = code,
                issuedAt = now.toString(),
                expiresAt = now.plusSeconds(ttl).toString(),
                maxAttempts = config.maxAttempts.coerceIn(1, 20),
                status = MailCodeStatus.ACTIVE,
                deliveredTo = deliveredTo,
                channel = channel,
            ),
        )

        writeLog(
            kind = MailLogKinds.CODE_ISSUED, level = "info", email = email, deliveredTo = deliveredTo,
            purpose = purpose, code = code, channel = channel, result = "ok",
            message = "生成 ${code.length} 位验证码，${ttl / 60} 分钟内有效（用途：${MailTemplateRenderer.purposeLabel(purpose)}）",
            ip = ip, requestId = requestId,
        )
        writeLog(
            kind = if (delivered) MailLogKinds.MAIL_SENT else MailLogKinds.MAIL_FAILED,
            level = if (delivered) "success" else "error",
            email = email, deliveredTo = deliveredTo, purpose = purpose, code = code, channel = channel,
            result = if (delivered) "ok" else "fail", message = message, ip = ip, requestId = requestId,
            durationMs = durationMs,
        )

        return EmailCodeDto(
            cooldownSeconds = config.cooldownSeconds.coerceIn(0, 3600),
            delivered = delivered,
            channel = channel,
            expiresInSeconds = ttl,
            devCode = code.takeIf { config.exposeCodeInResponse },
        )
    }

    /**
     * 校验验证码（注册 / 登录二步验证共用）。
     *
     * 失败原因写日志后返回 [VerifyOutcome.ok] = false；**不抛异常**，
     * 让调用方决定错误码（注册与登录对同一条错误文案的处理不同）。
     */
    @Synchronized
    fun verify(
        rawEmail: String,
        rawPurpose: String,
        rawCode: String,
        ip: String,
        requestId: String,
    ): VerifyOutcome {
        val email = normalizeEmail(rawEmail)
        val purpose = rawPurpose.trim().lowercase()
        val code = rawCode.trim()
        val config = store.config()

        if (code.isBlank()) return VerifyOutcome(false, "请输入邮箱验证码")

        if (config.acceptUniversalCode && code == UNIVERSAL_CODE) {
            writeLog(
                kind = MailLogKinds.CODE_VERIFIED, level = "warn", email = email, deliveredTo = email,
                purpose = purpose, code = code, channel = "universal", result = "ok",
                message = "万能码通过（acceptUniversalCode = true，仅限本地联调）",
                ip = ip, requestId = requestId,
            )
            return VerifyOutcome(true)
        }

        val active = store.activeCode(email, purpose)
        if (active == null) {
            val latest = store.latestCode(email, purpose)
            val reason = when {
                latest == null -> "该邮箱没有可用的验证码，请先获取"
                latest.status == MailCodeStatus.USED -> "验证码已使用，请重新获取"
                latest.status == MailCodeStatus.LOCKED -> "尝试次数过多，请重新获取验证码"
                latest.status == MailCodeStatus.INVALIDATED -> "验证码已失效，请重新获取"
                else -> "邮箱验证码错误或已过期"
            }
            writeLog(
                kind = MailLogKinds.CODE_REJECTED, level = "warn", email = email, deliveredTo = email,
                purpose = purpose, code = code, channel = latest?.channel.orEmpty(), result = "fail",
                message = reason, ip = ip, requestId = requestId,
                attempt = latest?.attempts ?: 0,
            )
            return VerifyOutcome(false, reason)
        }

        if (isExpired(active)) {
            store.replaceCode(active.copy(status = MailCodeStatus.EXPIRED))
            writeLog(
                kind = MailLogKinds.CODE_EXPIRED, level = "warn", email = email, deliveredTo = active.deliveredTo,
                purpose = purpose, code = active.code, channel = active.channel, result = "fail",
                message = "验证码已过期（${active.expiresAt}），请重新获取", ip = ip, requestId = requestId,
                attempt = active.attempts,
            )
            return VerifyOutcome(false, "邮箱验证码错误或已过期")
        }

        if (active.attempts >= active.maxAttempts) {
            store.replaceCode(active.copy(status = MailCodeStatus.LOCKED))
            writeLog(
                kind = MailLogKinds.CODE_LOCKED, level = "error", email = email, deliveredTo = active.deliveredTo,
                purpose = purpose, code = active.code, channel = active.channel, result = "fail",
                message = "尝试次数已达上限 ${active.maxAttempts} 次，验证码作废", ip = ip, requestId = requestId,
                attempt = active.attempts,
            )
            return VerifyOutcome(false, "尝试次数过多，请重新获取验证码")
        }

        if (!constantTimeEquals(active.code, code)) {
            val attempts = active.attempts + 1
            val locked = attempts >= active.maxAttempts
            store.replaceCode(
                active.copy(
                    attempts = attempts,
                    status = if (locked) MailCodeStatus.LOCKED else active.status,
                    lastAttemptAt = OffsetDateTime.now().toString(),
                ),
            )
            val remaining = (active.maxAttempts - attempts).coerceAtLeast(0)
            writeLog(
                kind = if (locked) MailLogKinds.CODE_LOCKED else MailLogKinds.CODE_REJECTED,
                level = if (locked) "error" else "warn",
                email = email, deliveredTo = active.deliveredTo, purpose = purpose, code = code,
                channel = active.channel, result = "fail",
                message = if (locked) {
                    "输入错误，已达 ${active.maxAttempts} 次上限，验证码作废"
                } else {
                    "验证码不匹配（剩 $remaining 次机会）"
                },
                ip = ip, requestId = requestId, attempt = attempts,
            )
            return VerifyOutcome(
                false,
                if (locked) "尝试次数过多，请重新获取验证码" else "邮箱验证码错误或已过期（剩 $remaining 次）",
            )
        }

        store.replaceCode(
            active.copy(
                status = MailCodeStatus.USED,
                consumedAt = OffsetDateTime.now().toString(),
                attempts = active.attempts + 1,
            ),
        )
        writeLog(
            kind = MailLogKinds.CODE_VERIFIED, level = "success", email = email, deliveredTo = active.deliveredTo,
            purpose = purpose, code = active.code, channel = active.channel, result = "ok",
            message = "验证码核对通过（用途：${MailTemplateRenderer.purposeLabel(purpose)}）",
            ip = ip, requestId = requestId, attempt = active.attempts + 1,
        )
        return VerifyOutcome(true)
    }

    // ------------------------------------------------------------------ 后台：配置 / 模板

    fun overview(): AdminMailOverviewDto = AdminMailOverviewDto(
        config = configDto(store.config()),
        template = templateDto(store.template()),
        stats = stats(),
        kinds = MailLogKinds.ALL,
    )

    fun configDto(config: StoredMailConfig): AdminMailConfigDto {
        val warnings = buildList {
            if (config.enabled && config.host.isBlank()) add("已打开真实发送，但没有填 SMTP 主机；会退化为捕获模式")
            if (config.enabled && config.fromAddress.isBlank() && config.username.isBlank()) {
                add("已打开真实发送，但发件邮箱与用户名都为空")
            }
            if (config.testMode && config.testTarget.isBlank()) add("测试模式已开但没填测试收件人，邮件会发给真实收件人")
            if (config.acceptUniversalCode) add("万能码 123456 已启用：任何人都能用它通过邮箱校验，仅限本机联调")
            if (config.exposeCodeInResponse) add("接口响应里会回带验证码（devCode），上公网前请关掉")
            if (config.security == "plain") add("SMTP 使用明文连接（security = plain），只建议内网中继")
        }
        return AdminMailConfigDto(
            enabled = config.enabled,
            host = config.host,
            port = config.port,
            security = config.security,
            username = config.username,
            passwordSet = config.password.isNotBlank(),
            fromAddress = config.fromAddress,
            fromName = config.fromName,
            replyTo = config.replyTo,
            testMode = config.testMode,
            testTarget = config.testTarget,
            codeLength = config.codeLength,
            codeTtlSeconds = config.codeTtlSeconds,
            cooldownSeconds = config.cooldownSeconds,
            dailyLimitPerEmail = config.dailyLimitPerEmail,
            maxAttempts = config.maxAttempts,
            acceptUniversalCode = config.acceptUniversalCode,
            exposeCodeInResponse = config.exposeCodeInResponse,
            updatedAt = config.updatedAt,
            mode = if (config.enabled && config.smtpReady()) "smtp" else "capture",
            smtpReady = config.smtpReady(),
            warnings = warnings,
        )
    }

    fun templateDto(template: StoredMailTemplate): AdminMailTemplateDto = AdminMailTemplateDto(
        subject = template.subject,
        text = template.text,
        html = template.html,
        updatedAt = template.updatedAt,
        placeholders = MailTemplateRenderer.PLACEHOLDERS.map { (key, desc) -> AdminMailPlaceholderDto(key, desc) },
        unknownPlaceholders = MailTemplateRenderer.unknownPlaceholders(
            template.subject + "\n" + template.text + "\n" + template.html,
        ),
    )

    /** `PUT /api/v1/admin/mail/config`：只改带了的字段；`password` 空串 = 保持原密码。 */
    @Synchronized
    fun updateConfig(body: AdminMailConfigBody, ip: String, requestId: String): AdminMailConfigDto {
        val before = store.config()
        val security = body.security?.trim()?.lowercase()
        if (security != null && security !in setOf("ssl", "starttls", "plain")) {
            throw ApiException(ApiCodes.BAD_PARAM, "security 只能是 ssl / starttls / plain")
        }
        if (body.port != null && body.port !in 1..65535) throw ApiException(ApiCodes.BAD_PARAM, "端口不合法")
        body.codeLength?.let {
            if (it !in 4..8) throw ApiException(ApiCodes.BAD_PARAM, "验证码长度只能是 4–8 位")
        }
        body.codeTtlSeconds?.let {
            if (it !in MIN_TTL_SECONDS..MAX_TTL_SECONDS) {
                throw ApiException(ApiCodes.BAD_PARAM, "有效期只能是 ${MIN_TTL_SECONDS}–${MAX_TTL_SECONDS} 秒")
            }
        }
        body.cooldownSeconds?.let {
            if (it !in 0..3600) throw ApiException(ApiCodes.BAD_PARAM, "冷却时间只能是 0–3600 秒")
        }
        body.testTarget?.takeIf { it.isNotBlank() }?.let {
            AuthRules.emailError(it.trim())?.let { message -> throw ApiException(ApiCodes.BAD_PARAM, "测试收件人：$message") }
        }
        body.fromAddress?.takeIf { it.isNotBlank() }?.let {
            AuthRules.emailError(it.trim())?.let { message -> throw ApiException(ApiCodes.BAD_PARAM, "发件邮箱：$message") }
        }

        val updated = store.updateConfig { current ->
            current.copy(
                enabled = body.enabled ?: current.enabled,
                host = body.host?.trim() ?: current.host,
                port = body.port ?: current.port,
                security = security ?: current.security,
                username = body.username?.trim() ?: current.username,
                // 空串 = 不改密码（前端不回传明文，避免「保存一次设置就把密码清空」）
                password = body.password?.takeIf { it.isNotBlank() } ?: current.password,
                fromAddress = body.fromAddress?.trim() ?: current.fromAddress,
                fromName = body.fromName?.trim() ?: current.fromName,
                replyTo = body.replyTo?.trim() ?: current.replyTo,
                testMode = body.testMode ?: current.testMode,
                testTarget = body.testTarget?.trim() ?: current.testTarget,
                codeLength = body.codeLength ?: current.codeLength,
                codeTtlSeconds = body.codeTtlSeconds ?: current.codeTtlSeconds,
                cooldownSeconds = body.cooldownSeconds ?: current.cooldownSeconds,
                dailyLimitPerEmail = body.dailyLimitPerEmail?.coerceIn(1, 1000) ?: current.dailyLimitPerEmail,
                maxAttempts = body.maxAttempts?.coerceIn(1, 20) ?: current.maxAttempts,
                acceptUniversalCode = body.acceptUniversalCode ?: current.acceptUniversalCode,
                exposeCodeInResponse = body.exposeCodeInResponse ?: current.exposeCodeInResponse,
            )
        }
        writeLog(
            kind = MailLogKinds.CONFIG_UPDATED, level = "warn", channel = "system", result = "ok",
            message = "邮件配置已更新：" + describeConfigChange(before, updated), ip = ip, requestId = requestId,
        )
        audit.append(
            action = AdminAuditActions.MAIL_CONFIG,
            targetType = "mail",
            targetId = "mail.config",
            targetName = "SMTP 配置",
            summary = describeConfigChange(before, updated),
            before = describeConfig(before),
            after = describeConfig(updated),
            ip = ip,
            requestId = requestId,
        )
        return configDto(updated)
    }

    /** `PUT /api/v1/admin/mail/template`：三段模板整体替换（只带哪段就改哪段）。 */
    @Synchronized
    fun updateTemplate(body: AdminMailTemplateBody, ip: String, requestId: String): AdminMailTemplateDto {
        val before = store.template()
        val subject = body.subject ?: before.subject
        val text = body.text ?: before.text
        val html = body.html ?: before.html
        if (subject.isBlank()) throw ApiException(ApiCodes.BAD_PARAM, "邮件标题不能为空")
        if (text.isBlank() && html.isBlank()) throw ApiException(ApiCodes.BAD_PARAM, "正文不能为空")
        if (!subject.contains("{{code}}") && !text.contains("{{code}}") && !html.contains("{{code}}")) {
            throw ApiException(ApiCodes.BAD_PARAM, "模板里必须有 {{code}} 占位符，否则用户收不到验证码")
        }
        val updated = store.updateTemplate { it.copy(subject = subject, text = text, html = html) }
        writeLog(
            kind = MailLogKinds.TEMPLATE_UPDATED, level = "warn", channel = "system", result = "ok",
            message = "邮件模板已更新（标题：$subject）", ip = ip, requestId = requestId,
        )
        audit.append(
            action = AdminAuditActions.MAIL_TEMPLATE,
            targetType = "mail",
            targetId = "mail.template",
            targetName = "邮件模板",
            summary = "更新邮件模板",
            before = before.subject,
            after = updated.subject,
            ip = ip,
            requestId = requestId,
        )
        return templateDto(updated)
    }

    /** `POST /api/v1/admin/mail/preview`：纯渲染，不发信、不写日志、不改配置。 */
    fun preview(body: AdminMailPreviewBody): AdminMailPreviewDto {
        val current = store.template()
        val template = StoredMailTemplate(
            subject = body.subject ?: current.subject,
            text = body.text ?: current.text,
            html = body.html ?: current.html,
        )
        val vars = MailTemplateRenderer.sampleVars()
        val (subject, text, html) = MailTemplateRenderer.renderAll(template, vars)
        return AdminMailPreviewDto(
            subject = subject,
            text = text,
            html = html,
            unknownPlaceholders = MailTemplateRenderer.unknownPlaceholders(
                template.subject + "\n" + template.text + "\n" + template.html,
            ),
        )
    }

    /** `POST /api/v1/admin/mail/test`：发一封测试信（默认走当前模板）。 */
    @Synchronized
    fun testSend(body: AdminMailTestBody, ip: String, requestId: String): AdminMailSendResultDto {
        val config = store.config()
        val target = body.target.trim().ifBlank { config.testTarget.trim() }
        if (target.isBlank()) throw ApiException(ApiCodes.BAD_PARAM, "请填写测试收件人")
        AuthRules.emailError(target)?.let { throw ApiException(ApiCodes.BAD_PARAM, "收件人：$it") }

        val ttl = config.codeTtlSeconds
        val vars = MailTemplateRenderer.varsOf(
            code = "888888",
            email = target,
            purpose = body.purpose.ifBlank { "manual" },
            ttlSeconds = ttl,
            nickname = profiles.displayName(target),
            ip = ip,
        )
        val (subject, text, html) = if (body.useTemplate) {
            MailTemplateRenderer.renderAll(store.template(), vars)
        } else {
            Triple(
                MailTemplateRenderer.render(body.subject ?: "【CoNest】测试邮件", vars),
                MailTemplateRenderer.render(body.text ?: "这是一封测试邮件：{{code}}", vars),
                MailTemplateRenderer.render(body.html ?: "", vars),
            )
        }

        val result = if (config.enabled && config.smtpReady()) {
            mailer.send(config, target, subject, text, html.takeIf { it.isNotBlank() })
        } else {
            SmtpMailer.Result(
                ok = true,
                message = "捕获模式：测试邮件内容只写入日志，没有真实投递",
                durationMs = 0,
                channel = "capture",
            )
        }
        writeLog(
            kind = MailLogKinds.MAIL_TEST,
            level = if (result.ok) "success" else "error",
            email = target,
            deliveredTo = target,
            purpose = body.purpose.ifBlank { "manual" },
            code = "888888",
            channel = result.channel,
            result = if (result.ok) "ok" else "fail",
            message = "测试发送：${result.message}",
            ip = ip,
            requestId = requestId,
            durationMs = result.durationMs,
        )
        audit.append(
            action = AdminAuditActions.MAIL_TEST,
            targetType = "mail",
            targetId = "mail.test",
            targetName = target,
            summary = "测试发送邮件（${result.channel}，${if (result.ok) "成功" else "失败"}）",
            after = result.message,
            ip = ip,
            requestId = requestId,
        )
        return AdminMailSendResultDto(
            ok = result.ok,
            channel = result.channel,
            deliveredTo = target,
            message = result.message,
            durationMs = result.durationMs,
            code = "888888",
        )
    }

    /** `POST /api/v1/admin/mail/code`：管理员替某人手动签发（可选发送）。 */
    @Synchronized
    fun issueManually(body: AdminMailIssueBody, ip: String, requestId: String): AdminMailSendResultDto {
        val email = normalizeEmail(body.email)
        AuthRules.emailError(email)?.let { throw ApiException(ApiCodes.BAD_PARAM, it) }
        val dto = requestCode(
            rawEmail = email,
            rawPurpose = body.purpose.ifBlank { "manual" },
            ip = ip,
            requestId = requestId,
            force = true,
        )
        audit.append(
            action = AdminAuditActions.MAIL_CODE,
            targetType = "mail",
            targetId = "mail.code",
            targetName = email,
            summary = "手动签发验证码（${MailTemplateRenderer.purposeLabel(body.purpose)}）",
            ip = ip,
            requestId = requestId,
        )
        return AdminMailSendResultDto(
            ok = dto.delivered,
            channel = dto.channel,
            deliveredTo = email,
            message = if (dto.delivered) "已签发" else "已签发，但投递失败（看日志）",
            durationMs = 0,
            code = dto.devCode,
        )
    }

    // ------------------------------------------------------------------ 后台：日志 / 验证码

    fun logs(limit: Int, cursor: String?, kind: String?, email: String?, query: String?): AdminMailLogListDto {
        val (page, next) = store.logs(limit, cursor, kind, email, query)
        return AdminMailLogListDto(items = page, nextCursor = next, total = store.logCount())
    }

    fun codes(includeInactive: Boolean, limit: Int): AdminMailCodeListDto =
        AdminMailCodeListDto(items = store.codes(includeInactive, limit), total = store.countCodes(activeOnly = false))

    @Synchronized
    fun invalidate(codeId: String, ip: String, requestId: String) {
        val code = store.codeById(codeId) ?: throw ApiException(ApiCodes.NOT_FOUND, "验证码不存在", status = 404)
        store.replaceCode(code.copy(status = MailCodeStatus.INVALIDATED))
        writeLog(
            kind = MailLogKinds.CODE_INVALIDATED, level = "warn", email = code.email, deliveredTo = code.deliveredTo,
            purpose = code.purpose, code = code.code, channel = code.channel, result = "ok",
            message = "管理员手动作废该验证码", ip = ip, requestId = requestId,
        )
        audit.append(
            action = AdminAuditActions.MAIL_INVALIDATE,
            targetType = "mail", targetId = code.id, targetName = code.email,
            summary = "作废验证码 ${code.code}", before = code.status, after = MailCodeStatus.INVALIDATED,
            ip = ip, requestId = requestId,
        )
    }

    @Synchronized
    fun clearLogs(kind: String?, ip: String, requestId: String): Int {
        val removed = store.clearLogs(kind)
        audit.append(
            action = AdminAuditActions.MAIL_CLEAR_LOGS,
            targetType = "mail", targetId = "mail.logs",
            targetName = kind?.takeIf { it.isNotBlank() } ?: "全部",
            summary = "清空邮件日志 $removed 条", ip = ip, requestId = requestId,
        )
        return removed
    }

    fun stats(): AdminMailStatsDto {
        val startOfDay = LocalDate.now(ZoneId.systemDefault()).atStartOfDay().atZone(ZoneId.systemDefault()).toOffsetDateTime()
        val since = startOfDay.toInstant().toEpochMilli()
        return AdminMailStatsDto(
            activeCodes = store.countCodes(activeOnly = true),
            totalCodes = store.countCodes(activeOnly = false),
            issuedToday = store.countLogsSince(MailLogKinds.CODE_ISSUED, since),
            sentToday = store.countLogsSince(MailLogKinds.MAIL_SENT, since),
            failedToday = store.countLogsSince(MailLogKinds.MAIL_FAILED, since),
            verifiedToday = store.countLogsSince(MailLogKinds.CODE_VERIFIED, since),
            rejectedToday = store.countLogsSince(MailLogKinds.CODE_REJECTED, since),
            logCount = store.logCount(),
            lastIssuedAt = store.lastLogAt(MailLogKinds.CODE_ISSUED),
            lastVerifiedAt = store.lastLogAt(MailLogKinds.CODE_VERIFIED),
            lastFailureAt = store.lastLogAt(MailLogKinds.MAIL_FAILED),
        )
    }

    // ------------------------------------------------------------------ 内部

    private fun enforceCooldown(email: String, purpose: String, config: StoredMailConfig, now: OffsetDateTime) {
        val cooldown = config.cooldownSeconds.coerceIn(0, 3600)
        if (cooldown <= 0) return
        val latest = store.latestCode(email, purpose) ?: return
        val elapsed = runCatching {
            Duration.between(OffsetDateTime.parse(latest.issuedAt), now).seconds
        }.getOrDefault(cooldown.toLong())
        if (elapsed < cooldown) {
            val seconds = (cooldown - elapsed).coerceAtLeast(1)
            throw ApiException(
                code = ApiCodes.TOO_FREQUENT,
                message = "验证码发送过于频繁，请 $seconds 秒后再试",
                data = kotlinx.serialization.json.buildJsonObject { put("cooldownSeconds", seconds) },
            )
        }
    }

    private fun enforceDailyLimit(email: String, config: StoredMailConfig, now: OffsetDateTime) {
        val limit = config.dailyLimitPerEmail.coerceIn(1, 1000)
        val since = now.minusHours(24).toInstant().toEpochMilli()
        val issued = store.countIssuedSince(email, since)
        if (issued >= limit) {
            throw ApiException(
                code = ApiCodes.TOO_FREQUENT,
                message = "该邮箱 24 小时内最多发送 $limit 次验证码，请稍后再试",
                data = kotlinx.serialization.json.buildJsonObject { put("cooldownSeconds", 600) },
            )
        }
    }

    private fun generateCode(length: Int): String {
        val digits = length.coerceIn(4, 8)
        val bound = (1..digits).fold(1L) { acc, _ -> acc * 10 }
        val value = (random.nextDouble() * bound).toLong().coerceIn(0, bound - 1)
        return value.toString().padStart(digits, '0')
    }

    private fun normalizePurpose(raw: String, allowManual: Boolean): String {
        val purpose = raw.trim().lowercase()
        if (purpose.isEmpty()) return "register"
        val allowed = if (allowManual) setOf("register", "login", "reset", "manual") else setOf("register", "login", "reset")
        if (purpose !in allowed) throw ApiException(ApiCodes.BAD_PARAM, "purpose 只能是 " + allowed.joinToString(" / "))
        return purpose
    }

    private fun normalizeEmail(raw: String): String = raw.trim().lowercase()

    private fun isExpired(code: StoredMailCode): Boolean =
        runCatching { OffsetDateTime.parse(code.expiresAt).toInstant().isBefore(java.time.Instant.now()) }
            .getOrDefault(true)

    private fun isAfter(iso: String, reference: OffsetDateTime): Boolean =
        runCatching { OffsetDateTime.parse(iso).isAfter(reference) }.getOrDefault(false)

    private fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    private fun writeLog(
        kind: String,
        level: String,
        email: String = "",
        deliveredTo: String = "",
        purpose: String = "",
        code: String = "",
        channel: String = "",
        result: String = "",
        message: String = "",
        ip: String = "",
        requestId: String = "",
        durationMs: Long = 0,
        attempt: Int = 0,
    ) {
        store.addLog(
            StoredMailLog(
                id = MailStore.newId("ml_"),
                at = OffsetDateTime.now().toString(),
                kind = kind,
                level = level,
                email = email,
                deliveredTo = deliveredTo,
                purpose = purpose,
                code = code,
                channel = channel,
                result = result,
                message = message,
                ip = ip,
                requestId = requestId,
                durationMs = durationMs,
                attempt = attempt,
            ),
        )
    }

    private fun describeConfig(config: StoredMailConfig): String = buildString {
        append("mode=").append(if (config.enabled) "smtp" else "capture")
        append(", host=").append(config.host.ifBlank { "-" }).append(':').append(config.port)
        append(", security=").append(config.security)
        append(", from=").append(config.fromAddress.ifBlank { "-" })
        append(", testMode=").append(config.testMode)
        append(", testTarget=").append(config.testTarget.ifBlank { "-" })
        append(", ttl=").append(config.codeTtlSeconds).append('s')
        append(", cooldown=").append(config.cooldownSeconds).append('s')
        append(", maxAttempts=").append(config.maxAttempts)
    }

    private fun describeConfigChange(before: StoredMailConfig, after: StoredMailConfig): String {
        val changes = buildList {
            if (before.enabled != after.enabled) add("发送模式 ${if (after.enabled) "捕获 → SMTP" else "SMTP → 捕获"}")
            if (before.host != after.host) add("主机 ${before.host.ifBlank { "-" }} → ${after.host.ifBlank { "-" }}")
            if (before.port != after.port) add("端口 ${before.port} → ${after.port}")
            if (before.security != after.security) add("加密 ${before.security} → ${after.security}")
            if (before.username != after.username) add("用户名 ${before.username.ifBlank { "-" }} → ${after.username.ifBlank { "-" }}")
            if (before.password != after.password) add("密码已更新")
            if (before.fromAddress != after.fromAddress) add("发件邮箱 ${before.fromAddress.ifBlank { "-" }} → ${after.fromAddress.ifBlank { "-" }}")
            if (before.testMode != after.testMode) add("测试模式 ${before.testMode} → ${after.testMode}")
            if (before.testTarget != after.testTarget) add("测试收件人 ${before.testTarget.ifBlank { "-" }} → ${after.testTarget.ifBlank { "-" }}")
            if (before.codeTtlSeconds != after.codeTtlSeconds) add("有效期 ${before.codeTtlSeconds}s → ${after.codeTtlSeconds}s")
            if (before.cooldownSeconds != after.cooldownSeconds) add("冷却 ${before.cooldownSeconds}s → ${after.cooldownSeconds}s")
            if (before.maxAttempts != after.maxAttempts) add("尝试上限 ${before.maxAttempts} → ${after.maxAttempts}")
            if (before.acceptUniversalCode != after.acceptUniversalCode) add("万能码 ${after.acceptUniversalCode}")
            if (before.exposeCodeInResponse != after.exposeCodeInResponse) add("回带验证码 ${after.exposeCodeInResponse}")
        }
        return if (changes.isEmpty()) "无实际变化（仅刷新时间）" else changes.joinToString("；")
    }

    private companion object {
        const val MIN_TTL_SECONDS = 60L
        const val MAX_TTL_SECONDS = 3600L
        const val UNIVERSAL_CODE = "123456"
    }
}

/** SMTP 配置是否足够发起一次真实发送（enabled + 主机 + 发件人）。 */
fun StoredMailConfig.smtpReady(): Boolean =
    enabled && host.isNotBlank() && (fromAddress.isNotBlank() || username.isNotBlank())
