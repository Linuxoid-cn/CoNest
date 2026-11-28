package com.kernixdev.conest.server.mail

import com.kernixdev.conest.server.store.StoredMailConfig
import java.io.BufferedReader
import java.io.Closeable
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import javax.net.ssl.SSLSocketFactory

/**
 * 极简 SMTP 客户端（零第三方依赖，JDK 的 `Socket` / `SSLSocket`）。
 *
 * 支持三种接入方式（[StoredMailConfig.security]）：
 * - `ssl`：隐式 TLS，通常 465 端口；
 * - `starttls`：明文连接后 `STARTTLS` 升级，通常 587 端口；
 * - `plain`：不加密（只建议内网/本机中继）。
 *
 * 认证：优先 `AUTH PLAIN`，服务器不支持时退回 `AUTH LOGIN`（两者都只有 base64，不是加密）。
 * 正文一律 UTF-8 + base64 + `multipart/alternative`（纯文本 + HTML），
 * 标题按 RFC 2047 编码 —— 中文标题/正文不会在邮件客户端里变乱码。
 *
 * 失败只返回 [Result.ok] = false，不抛异常给上层（发送失败要落日志，不能让注册接口 500）。
 */
class SmtpMailer(private val timeoutMillis: Int = 12_000) {

    data class Result(
        val ok: Boolean,
        val message: String,
        val durationMs: Long,
        val channel: String = "smtp",
    )

    fun send(
        config: StoredMailConfig,
        to: String,
        subject: String,
        textBody: String,
        htmlBody: String?,
    ): Result {
        val started = System.currentTimeMillis()
        if (config.host.isBlank()) return Result(false, "SMTP 主机未配置", 0)
        if (!to.contains('@')) return Result(false, "收件地址不合法：$to", 0)

        val port = if (config.port in 1..65535) config.port else defaultPort(config.security)
        val host = config.host.trim()
        var toClose: Session? = null
        return try {
            val socket = Socket()
            socket.connect(InetSocketAddress(host, port), timeoutMillis)
            socket.soTimeout = timeoutMillis

            var active = Session(socket)
            toClose = active
            if (config.security.equals("ssl", ignoreCase = true)) {
                active = Session.upgrade(socket, host, port, timeoutMillis)
                toClose = active
            }

            active.expect("220", "连接问候")
            var ehlo = active.command("EHLO conest.local")
            if (!ehlo.startsWith("250")) {
                // 老服务器只认 HELO
                active.expect("250", "HELO", "HELO conest.local")
                ehlo = ""
            }

            if (config.security.equals("starttls", ignoreCase = true)) {
                active.expect("220", "STARTTLS", "STARTTLS")
                active = Session.upgrade(active.socket, host, port, timeoutMillis)
                toClose = active
                ehlo = active.command("EHLO conest.local")
            }

            if (config.username.isNotBlank()) {
                authenticate(active, ehlo, config)
            }

            val from = config.fromAddress.trim().ifBlank { config.username.trim() }
            if (from.isBlank() || !from.contains('@')) error("发件邮箱未配置")

            active.expect("250", "MAIL FROM", "MAIL FROM:<$from>")
            active.expect("250", "RCPT TO", "RCPT TO:<${to.trim()}>")
            active.expect("354", "DATA", "DATA")

            val message = buildMessage(config, from, to.trim(), subject, textBody, htmlBody)
            active.writeRaw(dotStuff(message) + "\r\n.")
            active.expect("250", "投递")
            runCatching { active.command("QUIT") }

            val cost = System.currentTimeMillis() - started
            Result(true, "已投递给 SMTP 服务器：$to（${cost}ms）", cost)
        } catch (e: Exception) {
            val cost = System.currentTimeMillis() - started
            Result(false, "SMTP 失败：${e.message ?: e.javaClass.simpleName}", cost)
        } finally {
            runCatching { toClose?.close() }
        }
    }

    // ------------------------------------------------------------------ 会话

    private fun authenticate(session: Session, ehlo: String, config: StoredMailConfig) {
        val mechanisms = ehlo.lineSequence()
            .firstOrNull { it.contains("AUTH", ignoreCase = true) }
            ?.substringAfter("AUTH", "")
            ?.trim()
            ?.uppercase(Locale.ROOT)
            .orEmpty()

        val user = config.username.trim()
        val password = config.password
        if (mechanisms.contains("PLAIN") || mechanisms.isBlank()) {
            val token = Base64.getEncoder().encodeToString("\u0000$user\u0000$password".toByteArray(Charsets.UTF_8))
            val response = session.command("AUTH PLAIN $token")
            if (response.startsWith("235")) return
            if (mechanisms.isNotBlank() && !mechanisms.contains("LOGIN")) error("SMTP 认证失败：${response.trim()}")
        }
        // AUTH LOGIN 兜底
        session.expect("334", "AUTH LOGIN", "AUTH LOGIN")
        session.expect("334", "用户名", Base64.getEncoder().encodeToString(user.toByteArray(Charsets.UTF_8)))
        session.expect("235", "密码", Base64.getEncoder().encodeToString(password.toByteArray(Charsets.UTF_8)))
    }

    /** 组装 MIME 邮件（base64 编码，CRLF 行结束）。 */
    private fun buildMessage(
        config: StoredMailConfig,
        from: String,
        to: String,
        subject: String,
        textBody: String,
        htmlBody: String?,
    ): String {
        val boundary = "conest-" + java.util.UUID.randomUUID().toString().replace("-", "").take(16)
        val fromName = config.fromName.trim()
        val sender = if (fromName.isBlank()) "<$from>" else "${encodeHeader(fromName)} <$from>"
        val html = htmlBody?.takeIf { it.isNotBlank() }

        return buildString {
            append("From: ").append(sender).append("\r\n")
            append("To: <").append(to).append(">\r\n")
            if (config.replyTo.isNotBlank()) append("Reply-To: <").append(config.replyTo.trim()).append(">\r\n")
            append("Subject: ").append(encodeHeader(subject)).append("\r\n")
            append("Date: ").append(OffsetDateTime.now().format(DateTimeFormatter.RFC_1123_DATE_TIME)).append("\r\n")
            append("Message-ID: <").append(java.util.UUID.randomUUID()).append("@conest.local>\r\n")
            append("MIME-Version: 1.0\r\n")
            append("Content-Type: multipart/alternative; boundary=\"").append(boundary).append("\"\r\n")
            append("\r\n")
            append("--").append(boundary).append("\r\n")
            append("Content-Type: text/plain; charset=UTF-8\r\n")
            append("Content-Transfer-Encoding: base64\r\n\r\n")
            append(wrapBase64(textBody.toByteArray(Charsets.UTF_8))).append("\r\n")
            if (html != null) {
                append("--").append(boundary).append("\r\n")
                append("Content-Type: text/html; charset=UTF-8\r\n")
                append("Content-Transfer-Encoding: base64\r\n\r\n")
                append(wrapBase64(html.toByteArray(Charsets.UTF_8))).append("\r\n")
            }
            append("--").append(boundary).append("--\r\n")
        }
    }

    /** RFC 2047 编码：非 ASCII 用 `=?UTF-8?B?...?=`，纯 ASCII 原样。 */
    private fun encodeHeader(value: String): String {
        if (value.all { it.code in 32..126 }) return value
        val encoded = Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))
        return "=?UTF-8?B?$encoded?="
    }

    private fun wrapBase64(bytes: ByteArray): String {
        val encoded = Base64.getEncoder().encodeToString(bytes)
        return encoded.chunked(76).joinToString("\r\n")
    }

    /** SMTP DATA 的点填充：行首 `.` 变 `..`。 */
    private fun dotStuff(message: String): String =
        message.lineSequence().joinToString("\r\n") { if (it.startsWith(".")) "." + it else it }

    private fun defaultPort(security: String): Int = when (security.lowercase(Locale.ROOT)) {
        "starttls" -> 587
        "plain" -> 25
        else -> 465
    }

    private fun error(message: String): Nothing = throw IllegalStateException(message)

    /** 一条 SMTP 连接：读写 + 多行响应拼接。STARTTLS 后换成一个新的 Session。 */
    private class Session(val socket: Socket) : Closeable {

        private var reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
        private var writer = socket.getOutputStream()

        fun command(line: String): String {
            writeRaw(line)
            return readResponse()
        }

        fun writeRaw(line: String) {
            writer.write((line + "\r\n").toByteArray(Charsets.UTF_8))
            writer.flush()
        }

        fun readResponse(): String {
            val builder = StringBuilder()
            while (true) {
                val line = reader.readLine() ?: error("SMTP 连接已断开")
                builder.append(line).append('\n')
                // 三位状态码后跟空格 = 最后一行；跟 '-' = 还有后续行
                if (line.length < 4 || line[3] != '-') break
            }
            return builder.toString()
        }

        fun expect(code: String, stage: String, command: String? = null) {
            val response = if (command == null) readResponse() else command(command)
            if (!response.startsWith(code)) {
                error("SMTP $stage 失败（期望 $code）：${response.trim().take(200)}")
            }
        }

        override fun close() {
            runCatching { writer.close() }
            runCatching { reader.close() }
            runCatching { socket.close() }
        }

        companion object {
            /** 用 `SSLSocketFactory` 把已有明文连接升级成 TLS（STARTTLS）或直接包一层。 */
            fun upgrade(socket: Socket, host: String, port: Int, timeoutMillis: Int): Session {
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                val ssl = factory.createSocket(socket, host, port, true) as? javax.net.ssl.SSLSocket
                    ?: error("无法创建 TLS 连接")
                ssl.soTimeout = timeoutMillis
                ssl.startHandshake()
                return Session(ssl)
            }
        }
    }
}
