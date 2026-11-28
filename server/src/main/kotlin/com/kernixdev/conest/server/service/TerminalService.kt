package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.config.ServerConfig
import com.kernixdev.conest.server.http.AdminTerminalExecBody
import com.kernixdev.conest.server.http.AdminTerminalInfoDto
import com.kernixdev.conest.server.http.AdminTerminalResultDto
import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.store.AdminAuditActions
import com.kernixdev.conest.server.store.AdminAuditStore
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * 后台 Web 终端：在**服务端进程所在的容器/主机**里执行 shell 命令。
 *
 * 形态（有意做成这样）：
 * - 每条命令起一个 `sh -c`（Windows 是 `cmd /c`）子进程，**当前目录跨命令保留**；
 * - 只保留 cwd，不保留环境变量与后台进程（`export` / `nohup` 不跨命令）——
 *   这样不需要维护长驻 PTY，也不会出现「上个命令卡住整个终端」的问题；
 * - `cd` 由服务端自己解析（不启子进程），所以路径错了会直接报错而不是静默失败；
 * - 输出与错误分流，单条上限 200 000 字符，超时（默认 10s / 上限 30s）强杀；
 * - 每条命令都写进 `admin_audit.json`（`terminal.exec`），命令本身不进日志正文。
 *
 * 它连的是**容器里的** shell，不是宿主机的 Docker CLI；容器里没有 docker 命令，
 * 需要宿主机能力时请用 `docker exec`（在宿主机上）。
 */
class TerminalService(
    private val config: ServerConfig,
    private val systemInfo: SystemInfoService,
    private val audit: AdminAuditStore,
) {

    /**
     * 每个管理员**各自**的当前目录（P16：服务端改成多线程后，不能再全进程共享一个 cwd，
     * 否则两个人会互相改对方的工作目录）。
     */
    private val cwds = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun cwdOf(key: String): String = cwds.getOrPut(key) { pickInitialCwd() }

    private fun setCwd(key: String, path: String) {
        cwds[key] = path
    }

    fun info(key: String = DEFAULT_KEY): AdminTerminalInfoDto =
        synchronized(this) { systemInfo.terminalInfo(cwdOf(key)) }

    @Synchronized
    fun exec(key: String = DEFAULT_KEY, body: AdminTerminalExecBody, ip: String, requestId: String): AdminTerminalResultDto {
        val raw = body.cmd.trim()
        if (raw.isEmpty()) throw ApiException(ApiCodes.BAD_PARAM, "请输入命令")
        if (raw.length > 2000) throw ApiException(ApiCodes.BAD_PARAM, "单条命令最多 2000 个字符")

        body.cwd.trim().takeIf { it.isNotEmpty() }?.let { requested ->
            setCwd(key, resolveDirectory(key, requested).absolutePath)
        }

        val started = System.currentTimeMillis()

        // `cd` 自己处理：不启子进程，路径错误直接报 1001
        val cdTarget = parseCd(raw)
        if (cdTarget != null) {
            val previous = cwdOf(key)
            setCwd(key, resolveDirectory(key, cdTarget).absolutePath)
            audit.append(
                action = AdminAuditActions.TERMINAL_EXEC,
                targetType = "system",
                targetId = "terminal",
                targetName = "Web 终端",
                summary = "cd ${cwdOf(key)}",
                before = previous,
                after = cwdOf(key),
                ip = ip,
                requestId = requestId,
            )
            return AdminTerminalResultDto(
                stdout = "",
                stderr = "",
                exitCode = 0,
                durationMs = System.currentTimeMillis() - started,
                cwd = cwdOf(key),
            )
        }

        val timeoutMs = when {
            body.timeoutMs <= 0 -> DEFAULT_TIMEOUT_MS
            body.timeoutMs > MAX_TIMEOUT_MS -> MAX_TIMEOUT_MS
            else -> body.timeoutMs
        }

        var stdout = ""
        var stderr = ""
        var exitCode = -1
        var truncated = false
        var timedOut = false

        try {
            val process = ProcessBuilder(systemInfo.shellPrefix() + raw)
                .directory(File(cwdOf(key)))
                .apply {
                    environment()["TERM"] = "xterm-256color"
                    environment()["LANG"] = environment()["LANG"] ?: "C.UTF-8"
                    environment()["CONEST_ADMIN"] = "1"
                }
                .start()
            // 立刻关掉 stdin：`cat` / `read` 这类命令会拿到 EOF，不会把终端挂死
            runCatching { process.outputStream.close() }

            val out = StringBuilder()
            val err = StringBuilder()
            var outTruncated = false
            var errTruncated = false
            val readerOut = thread(isDaemon = true, name = "conest-term-out") {
                outTruncated = drain(process.inputStream, out)
            }
            val readerErr = thread(isDaemon = true, name = "conest-term-err") {
                errTruncated = drain(process.errorStream, err)
            }

            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                timedOut = true
                process.destroyForcibly()
                process.waitFor(2, TimeUnit.SECONDS)
            } else {
                exitCode = process.exitValue()
            }
            readerOut.join(1000)
            readerErr.join(1000)

            stdout = out.toString()
            stderr = err.toString()
            truncated = outTruncated || errTruncated
            if (timedOut) {
                stderr = (stderr + (if (stderr.isBlank()) "" else "\n") + "[命令超过 ${timeoutMs}ms，已强制结束]").trim()
                exitCode = 124
            }
        } catch (e: Exception) {
            stderr = "执行失败：${e.message ?: e.javaClass.simpleName}"
            exitCode = 127
        }

        val cost = System.currentTimeMillis() - started
        audit.append(
            action = AdminAuditActions.TERMINAL_EXEC,
            targetType = "system",
            targetId = "terminal",
            targetName = "Web 终端",
            summary = "执行命令（exit $exitCode，${cost}ms）：" + raw.take(200),
            before = cwdOf(key),
            after = cwdOf(key),
            ip = ip,
            requestId = requestId,
        )
        return AdminTerminalResultDto(
            stdout = stdout,
            stderr = stderr,
            exitCode = exitCode,
            durationMs = cost,
            cwd = cwdOf(key),
            truncated = truncated,
        )
    }

    // ------------------------------------------------------------------ 内部

    private fun pickInitialCwd(): String {
        val data = config.dataDir.absoluteFile
        if (data.isDirectory) return data.absolutePath
        return File(System.getProperty("user.dir", "/")).absolutePath
    }

    /** `cd` / `cd xxx` / `cd "xxx"`；不是纯 cd 命令返回 null。 */
    private fun parseCd(cmd: String): String? {
        val match = CD_PATTERN.matchEntire(cmd) ?: return null
        val target = match.groupValues[1].trim().removeSurrounding("\"").removeSurrounding("'")
        return target.ifBlank { System.getProperty("user.home", "/") }
    }

    private fun resolveDirectory(key: String, raw: String): File {
        val file = File(raw).let { if (it.isAbsolute) it else File(cwdOf(key), raw) }
        val canonical = runCatching { file.canonicalFile }.getOrElse {
            throw ApiException(ApiCodes.BAD_PARAM, "路径不合法：$raw")
        }
        if (!canonical.isDirectory) throw ApiException(ApiCodes.BAD_PARAM, "目录不存在：${canonical.absolutePath}")
        return canonical
    }

    /** 边读边丢：超过上限继续读（避免管道阻塞），只是不再写进结果。返回是否截断。 */
    private fun drain(stream: InputStream, target: StringBuilder): Boolean {
        var truncated = false
        stream.bufferedReader(Charsets.UTF_8).use { reader ->
            val buffer = CharArray(4096)
            while (true) {
                val read = reader.read(buffer)
                if (read <= 0) break
                if (target.length < MAX_OUTPUT_CHARS) {
                    val room = (MAX_OUTPUT_CHARS - target.length).coerceAtMost(read)
                    target.appendRange(buffer, 0, room)
                    if (room < read) truncated = true
                } else {
                    truncated = true
                }
            }
        }
        return truncated
    }

    private companion object {
        /** 没有会话 id 时的兜底 key（运维令牌 / 脚本）。 */
        const val DEFAULT_KEY = "ops-terminal"

        const val DEFAULT_TIMEOUT_MS = 10_000L
        const val MAX_TIMEOUT_MS = 30_000L
        const val MAX_OUTPUT_CHARS = 200_000

        val CD_PATTERN = Regex("""^cd(?:\s+(.+))?$""")
    }
}
