package com.kernixdev.conest.server.http

import kotlinx.serialization.Serializable

// ============================================================================================
// 系统信息 / Web 终端（运维后台）
//
// 设计原则：概览页只展示「一眼要用的 6 项」，详细信息收进系统状态页；
// 数据文件统一给「用途 + 绝对路径 + 打开方式」，避免「这个 json 是干嘛的」这种问题。
// ============================================================================================

/** 运行环境快照（`GET /api/v1/admin/overview` 的 `system` 段，系统状态页也是它）。 */
@Serializable
data class AdminSystemInfoDto(
    val hostname: String = "",
    /** 操作系统名（Linux / Windows 11 / macOS）。 */
    val osName: String = "",
    /** 发行版版本（例如 `22.04.4 LTS (Jammy Jellyfish)`）。 */
    val osVersion: String = "",
    /** 一行可读描述（优先 `/etc/os-release` 的 PRETTY_NAME）。 */
    val osPretty: String = "",
    val kernel: String = "",
    val arch: String = "",
    val javaVersion: String = "",
    val javaVendor: String = "",
    val processors: Int = 0,
    val heapMaxBytes: Long = 0,
    val heapUsedBytes: Long = 0,
    /** 终端实际使用的 shell（例如 `/bin/bash`）。 */
    val shell: String = "",
    val shellVersion: String = "",
    /** 终端形态：`web`（后台 Web 终端）/ `web(cmd)`（Windows）。 */
    val terminal: String = "",
    val user: String = "",
    val home: String = "",
    val cwd: String = "",
    /** 是否运行在容器里（检测 `/.dockerenv` 或 cgroup）。 */
    val containerized: Boolean = false,
    val timezone: String = "",
    val locale: String = "",
    val osUptimeSeconds: Long = 0,
    val osUptime: String = "",
    val serverUptimeSeconds: Long = 0,
    val serverUptime: String = "",
    val dataDir: String = "",
    val dataDirExists: Boolean = false,
    val dataDirWritable: Boolean = false,
)

/** 一份数据文件（概览页/系统页的「存储地图」，带用途说明）。 */
@Serializable
data class AdminDataFileDto(
    val name: String = "",
    val path: String = "",
    val purpose: String = "",
    /** `json` / `key` / `dir`。 */
    val kind: String = "json",
    val sizeBytes: Long = 0,
    val exists: Boolean = false,
    /** 文件所属逻辑分组（账号 / 宿舍 / 账单 / 邮件 / 审计 / 系统）。 */
    val group: String = "",
)

/** `GET /api/v1/admin/terminal`：终端页头部信息（不执行任何命令）。 */
@Serializable
data class AdminTerminalInfoDto(
    val shell: String = "",
    val shellPath: String = "",
    val cwd: String = "",
    val user: String = "",
    val home: String = "",
    val hostname: String = "",
    val osPretty: String = "",
    val containerized: Boolean = false,
    val dataDir: String = "",
    val examples: List<AdminTerminalExampleDto> = emptyList(),
)

/** 终端里的一键示例命令。 */
@Serializable
data class AdminTerminalExampleDto(
    val command: String = "",
    val desc: String = "",
)

/** `POST /api/v1/admin/terminal/exec`。 */
@Serializable
data class AdminTerminalExecBody(
    val cmd: String = "",
    /** 为空 = 用服务端记住的当前目录；传了就先校验这个目录。 */
    val cwd: String = "",
    /** 0 = 默认 10 秒；上限 30 秒。 */
    val timeoutMs: Long = 0,
)

/** 一次命令执行结果。 */
@Serializable
data class AdminTerminalResultDto(
    val stdout: String = "",
    val stderr: String = "",
    val exitCode: Int = 0,
    val durationMs: Long = 0,
    val cwd: String = "",
    /** 输出超过上限被截断。 */
    val truncated: Boolean = false,
)

// ============================================================================================
// P18.1：清空所有数据（侧栏最下面的「重置整个服务端」）
// ============================================================================================

/** `POST /api/v1/admin/reset` 的入参。 */
@Serializable
data class AdminResetBody(
    /** 手打的确认词，必须是 `RESET`（大小写不敏感）。 */
    val confirm: String = "",
    /** 连客户端更新的版本与 APK 一起清。 */
    val includeAppReleases: Boolean = false,
    /** 连运营审计一起清（默认 true）。 */
    val includeAdminAudit: Boolean = true,
)

/** 清空前后的规模（`GET /admin/reset/preview` 与 `POST /admin/reset` 共用）。 */
@Serializable
data class AdminResetResultDto(
    val ok: Boolean = true,
    val users: Int = 0,
    val dorms: Int = 0,
    val expenses: Int = 0,
    val dormEvents: Int = 0,
    val adminAudits: Int = 0,
    val mailEntries: Int = 0,
    val files: Int = 0,
    val avatars: Int = 0,
    val appReleases: Int = 0,
    val message: String = "",
    /** 保留项说明（账号 / 邮件配置 / 密钥），确认框里也要写清楚。 */
    val keptHint: String = "后台管理员账号、SMTP 配置与邮件模板、secret.key 都会保留",
)
