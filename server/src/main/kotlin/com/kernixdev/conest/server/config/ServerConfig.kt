package com.kernixdev.conest.server.config

import java.io.File
import java.util.Properties

/**
 * 服务端运行配置（`server/config/application.properties`）。
 *
 * 查找顺序：`-Dconest.config=<路径>` → 工作目录 `config/application.properties`
 * → 工作目录 `server/config/application.properties` → classpath `/application.properties` → 内置默认值。
 *
 * 单项可用 JVM 参数覆盖（优先级最高）：`-Dconest.port=8080` 等。
 *
 * `dataDir` 若是相对路径，按**仓库根目录**（含 `settings.gradle.kts` 的那一层）解析，
 * 这样 `:server:run`（工作目录 = server/）和 `java -cp ...`（工作目录 = 仓库根）都能落到
 * 同一个 `server/data`，不会出现 `server/server/data`。
 */
data class ServerConfig(
    val host: String,
    val port: Int,
    val dataDir: File,
    /** accessToken 有效期（分钟）。 */
    val tokenTtlMinutes: Long,
    /** 后台口令（P15 起；P16 改成「运维旁路令牌」）：空串 = 不启用。
     *  启用后 `X-Admin-Token: <token>` 等同超级管理员（给脚本 / 部署用）。 */
    val adminToken: String,
    /** 请求处理线程数（P16：从单线程改成固定线程池）。 */
    val workerThreads: Int,
    /** 配置来源，启动日志里打印，排障时一眼看出读的是哪份。 */
    val source: String,
) {

    companion object {

        private const val CONFIG_RELATIVE_PATH = "config/application.properties"
        private const val CLASSPATH_CONFIG = "/application.properties"

        const val DEFAULT_HOST: String = "127.0.0.1"
        const val DEFAULT_PORT: Int = 8080
        const val DEFAULT_DATA_DIR: String = "server/data"
        const val DEFAULT_TOKEN_TTL_MINUTES: Long = 720L

        /** 请求处理线程数默认值（P16：原来单线程，一台设备拉 2.5 万条学校名单会拖住所有人）。 */
        const val DEFAULT_WORKER_THREADS: Int = 8

        fun load(): ServerConfig {
            val workingDir = File(System.getProperty("user.dir")).absoluteFile
            val explicit = System.getProperty("conest.config")?.let { File(it) }
            val configFile = listOfNotNull(
                explicit,
                File(workingDir, CONFIG_RELATIVE_PATH),
                File(workingDir, "server/$CONFIG_RELATIVE_PATH"),
            ).firstOrNull { it.isFile }

            val props = Properties()
            val source = when {
                configFile != null -> {
                    configFile.bufferedReader(Charsets.UTF_8).use { props.load(it) }
                    "文件 ${configFile.absolutePath}"
                }

                else -> {
                    val stream = ServerConfig::class.java.getResourceAsStream(CLASSPATH_CONFIG)
                    if (stream != null) {
                        stream.bufferedReader(Charsets.UTF_8).use { props.load(it) }
                        "classpath:$CLASSPATH_CONFIG"
                    } else {
                        "内置默认值（没找到 application.properties）"
                    }
                }
            }

            // -D 覆盖优先于配置文件
            applyOverride(props, "port", "conest.port")
            applyOverride(props, "host", "conest.host")
            applyOverride(props, "dataDir", "conest.dataDir")
            applyOverride(props, "tokenTtlMinutes", "conest.tokenTtlMinutes")
            applyOverride(props, "adminToken", "conest.adminToken")
            // 环境变量兜底（Docker / 云平台一般不习惯传 -D）
            System.getenv("CONEST_ADMIN_TOKEN")?.takeIf { it.isNotBlank() }
                ?.let { props.setProperty("adminToken", it) }

            val host = props.getProperty("host", DEFAULT_HOST).trim().ifEmpty { DEFAULT_HOST }
            val port = props.getProperty("port", DEFAULT_PORT.toString()).trim().toIntOrNull() ?: DEFAULT_PORT
            val ttl = props.getProperty("tokenTtlMinutes", DEFAULT_TOKEN_TTL_MINUTES.toString())
                .trim().toLongOrNull()?.coerceAtLeast(1L) ?: DEFAULT_TOKEN_TTL_MINUTES
            val adminToken = props.getProperty("adminToken", "").trim()
            val workers = props.getProperty("workerThreads", DEFAULT_WORKER_THREADS.toString())
                .trim().toIntOrNull()?.coerceIn(1, 64) ?: DEFAULT_WORKER_THREADS

            // 相对路径锚点：配置文件所在目录的上一层（server/），再往上找仓库根
            val anchor = configFile?.absoluteFile?.parentFile?.parentFile ?: workingDir
            val repoRoot = findRepoRoot(anchor) ?: findRepoRoot(workingDir) ?: workingDir
            val rawDataDir = props.getProperty("dataDir", DEFAULT_DATA_DIR).trim().ifEmpty { DEFAULT_DATA_DIR }
            val dataDir = File(rawDataDir).let { if (it.isAbsolute) it else File(repoRoot, rawDataDir) }

            return ServerConfig(
                host = host,
                port = port,
                dataDir = dataDir.absoluteFile,
                tokenTtlMinutes = ttl,
                adminToken = adminToken,
                workerThreads = workers,
                source = source,
            )
        }

        private fun applyOverride(props: Properties, key: String, systemProperty: String) {
            System.getProperty(systemProperty)?.takeIf { it.isNotBlank() }?.let { props.setProperty(key, it) }
        }

        /** 从 [start] 向上找含 `settings.gradle.kts` 的目录（仓库根）。 */
        private fun findRepoRoot(start: File): File? {
            var dir: File? = start.absoluteFile
            while (dir != null) {
                if (File(dir, "settings.gradle.kts").isFile) return dir
                dir = dir.parentFile
            }
            return null
        }
    }
}
