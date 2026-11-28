package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.config.ServerConfig
import com.kernixdev.conest.server.http.AdminDataFileDto
import com.kernixdev.conest.server.http.AdminSystemInfoDto
import com.kernixdev.conest.server.http.AdminTerminalExampleDto
import com.kernixdev.conest.server.http.AdminTerminalInfoDto
import java.io.File
import java.lang.management.ManagementFactory
import java.time.Duration
import java.time.OffsetDateTime
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 运行环境快照：概览页的「系统」卡、系统状态页、终端页头都读这里。
 *
 * 设计上分两级：
 * - 概览页只给 6 项（发行版 / 内核 / 终端 / 运行时长 / 数据目录 / 快捷入口）；
 * - 系统状态页给全量（JVM、内存、时区、locale、容器标记、每个数据文件的用途）。
 *
 * Linux 优先读 `/etc/os-release` 与 `/proc/uptime`；Windows / macOS 走系统属性兜底，
 * 读不到就留空字符串，绝不因为环境信息把页面打挂。
 */
class SystemInfoService(
    private val config: ServerConfig,
    private val startedAt: OffsetDateTime,
) {

    private val osRelease: Map<String, String> = readOsRelease()
    private val isWindows: Boolean =
        System.getProperty("os.name", "").lowercase(Locale.ROOT).contains("win")
    private val containerized: Boolean = detectContainer()

    /** 终端要用的 shell：Linux/macOS 优先 bash，找不到退回 sh；Windows 用 cmd.exe。 */
    private val shellPath: String = when {
        isWindows -> "cmd.exe"
        File("/bin/bash").canExecute() -> "/bin/bash"
        File("/bin/sh").canExecute() -> "/bin/sh"
        else -> "sh"
    }

    private val shellVersion: String = readShellVersion()

    /** 概览 / 系统状态共用的一份快照（每次调用都重新算运行时长与内存）。 */
    fun snapshot(): AdminSystemInfoDto {
        val now = OffsetDateTime.now()
        val serverUptime = Duration.between(startedAt, now).seconds.coerceAtLeast(0)
        val osUptimeSeconds = readOsUptimeSeconds()
        val runtime = Runtime.getRuntime()
        val osName = when {
            osRelease.isNotEmpty() -> "Linux"
            else -> System.getProperty("os.name", "")
        }
        val osPretty = osRelease["PRETTY_NAME"]
            ?: listOfNotNull(osName, System.getProperty("os.version")).joinToString(" ").trim()
        val kernel = when {
            osRelease.isNotEmpty() -> runCapture(listOf("uname", "-srm")) ?: System.getProperty("os.version", "")
            else -> System.getProperty("os.version", "")
        }
        return AdminSystemInfoDto(
            hostname = runCapture(listOf("hostname")) ?: System.getenv("HOSTNAME").orEmpty(),
            osName = osName,
            osVersion = osRelease["VERSION"] ?: osRelease["VERSION_ID"].orEmpty(),
            osPretty = osPretty,
            kernel = kernel,
            arch = System.getProperty("os.arch", ""),
            javaVersion = System.getProperty("java.version", ""),
            javaVendor = System.getProperty("java.vendor", ""),
            processors = runtime.availableProcessors(),
            heapMaxBytes = runtime.maxMemory(),
            heapUsedBytes = (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0),
            shell = shellPath,
            shellVersion = shellVersion,
            terminal = if (isWindows) "web(cmd)" else "web(sh)",
            user = System.getProperty("user.name", ""),
            home = System.getProperty("user.home", ""),
            cwd = System.getProperty("user.dir", ""),
            containerized = containerized,
            timezone = java.util.TimeZone.getDefault().id,
            locale = Locale.getDefault().toString(),
            osUptimeSeconds = osUptimeSeconds,
            osUptime = if (osUptimeSeconds > 0) AdminService.humanUptime(osUptimeSeconds) else "",
            serverUptimeSeconds = serverUptime,
            serverUptime = AdminService.humanUptime(serverUptime),
            dataDir = config.dataDir.absolutePath,
            dataDirExists = config.dataDir.isDirectory,
            dataDirWritable = config.dataDir.isDirectory && config.dataDir.canWrite(),
        )
    }

    /** 数据文件地图：每份文件都带「用途 + 分组」，概览与系统状态页都读它。 */
    fun dataFiles(): List<AdminDataFileDto> = DATA_FILES.map { spec ->
        val file = File(config.dataDir, spec.name)
        AdminDataFileDto(
            name = spec.name,
            path = file.absolutePath,
            purpose = spec.purpose,
            kind = spec.kind,
            sizeBytes = if (file.isFile) file.length() else 0L,
            exists = file.isFile,
            group = spec.group,
        )
    }

    /** 终端页头部信息（不执行命令）。 */
    fun terminalInfo(cwd: String): AdminTerminalInfoDto = AdminTerminalInfoDto(
        shell = if (isWindows) "cmd.exe" else shellPath.substringAfterLast('/'),
        shellPath = shellPath,
        cwd = cwd,
        user = System.getProperty("user.name", ""),
        home = System.getProperty("user.home", ""),
        hostname = runCapture(listOf("hostname")) ?: System.getenv("HOSTNAME").orEmpty(),
        osPretty = osRelease["PRETTY_NAME"] ?: System.getProperty("os.name", ""),
        containerized = containerized,
        dataDir = config.dataDir.absolutePath,
        examples = if (isWindows) WINDOWS_EXAMPLES else UNIX_EXAMPLES,
    )

    /** 执行一条命令用的进程前缀（`sh -c cmd` / `cmd.exe /c cmd`）。 */
    fun shellPrefix(): List<String> =
        if (isWindows) listOf("cmd.exe", "/c") else listOf(shellPath, "-c")

    // ------------------------------------------------------------------ 内部

    private fun readOsRelease(): Map<String, String> {
        val file = File("/etc/os-release")
        if (!file.isFile) return emptyMap()
        return runCatching {
            file.readLines(Charsets.UTF_8)
                .mapNotNull { line ->
                    val index = line.indexOf('=')
                    if (index <= 0) null else {
                        val key = line.substring(0, index).trim()
                        val value = line.substring(index + 1).trim().removeSurrounding("\"")
                        key to value
                    }
                }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    private fun readShellVersion(): String = runCatching {
        // Windows 不能用裸 `cmd.exe --version`：cmd 会进交互模式并一直等 stdin（会把启动卡死）。
        val command = if (isWindows) listOf("cmd.exe", "/c", "ver") else listOf(shellPath, "--version")
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        process.waitFor(1, TimeUnit.SECONDS)
        if (process.isAlive) process.destroyForcibly()
        text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    }.getOrDefault("")

    private fun readOsUptimeSeconds(): Long {
        val file = File("/proc/uptime")
        if (!file.isFile) return 0
        return runCatching {
            file.readText(Charsets.UTF_8).trim().substringBefore(' ').toDouble().toLong()
        }.getOrDefault(0)
    }

    private fun detectContainer(): Boolean {
        if (File("/.dockerenv").isFile) return true
        val cgroup = File("/proc/1/cgroup")
        if (cgroup.isFile) {
            val text = runCatching { cgroup.readText(Charsets.UTF_8) }.getOrDefault("")
            if (text.contains("docker") || text.contains("kubepods") || text.contains("containerd")) return true
        }
        return false
    }

    /** 跑一条只读命令拿第一行（`uname`、`hostname`）；失败返回 null。 */
    private fun runCapture(command: List<String>): String? = runCatching {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val first = process.inputStream.bufferedReader().use { it.readLine() }
        process.waitFor(1, TimeUnit.SECONDS)
        first?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private data class FileSpec(val name: String, val purpose: String, val kind: String, val group: String)

    private companion object {

        val DATA_FILES = listOf(
            FileSpec("profiles.json", "用户账号：昵称 / 头像 / 学校 / 密码摘要 / 禁用状态", "json", "账号"),
            FileSpec("dorms.json", "宿舍、成员关系、邀请码与有效期、学期、运营短编号 uid、归档标记", "json", "宿舍"),
            FileSpec("expenses.json", "账单快照 + commit 版本链 + 标签 / 后台改动标记", "json", "账单"),
            FileSpec("idempotency.json", "创建账单的 Idempotency-Key → 账单 id（24h）", "json", "账单"),
            FileSpec("mail.json", "SMTP 配置 / 邮件模板 / 在途验证码 / 生成与核对日志", "json", "邮件"),
            FileSpec("admin_audit.json", "运营后台操作留痕（before/after，append-only）", "json", "审计"),
            FileSpec("dorm_events.json", "宿舍内管理审计（改名 / 转让 / 移除 / 学期 / 凭据 / 还款），客户端只读", "json", "审计"),
            FileSpec("files.json", "文件索引：头像 / 收款码 / 账单凭据（本体在 files/ 目录，单个 ≤5 MB）", "json", "文件"),
            FileSpec("secret.key", "令牌 HMAC 密钥（重启后旧 token 仍有效；文件签名也用它）", "key", "系统"),
        )

        val UNIX_EXAMPLES = listOf(
            AdminTerminalExampleDto("ls -la /data", "看数据目录里有哪些文件"),
            AdminTerminalExampleDto("du -sh /data/* | sort -h", "各数据文件占多大"),
            AdminTerminalExampleDto("python3 - <<'PY'\nimport json;d=json.load(open('/data/mail.json'));print(len(d['logs']),'logs');print(d['config']['host'] or '(capture)')\nPY", "用 Python 读 mail.json"),
            AdminTerminalExampleDto("grep -c '\"code.verified\"' /data/mail.json", "数一数今天核对通过多少次"),
            AdminTerminalExampleDto("free -h && df -h /data", "内存与磁盘"),
            AdminTerminalExampleDto("ps -o pid,etime,cmd -p 1,$$", "容器里的进程"),
        )

        val WINDOWS_EXAMPLES = listOf(
            AdminTerminalExampleDto("dir", "看当前目录"),
            AdminTerminalExampleDto("echo %CD%", "当前目录"),
            AdminTerminalExampleDto("type ..\\config\\application.properties", "看服务端配置"),
        )
    }
}
