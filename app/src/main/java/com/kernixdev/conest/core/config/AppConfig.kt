package com.kernixdev.conest.core.config

import com.kernixdev.conest.BuildConfig

/**
 * 运行期配置：由 `app/build.gradle.kts` 的 `buildConfigField` 注入，改代码不用动。
 *
 * 后端地址的**唯一真相**在构建脚本里（`app/build.gradle.kts` 顶部），优先级：
 * 1. `local.properties` 的 `conest.apiBaseUrl` —— 本机私有、已 git 忽略，**换服务器只改这一行**；
 * 2. `gradle.properties` 的 `conest.apiBaseUrl` —— 入库的出厂默认值（`http://127.0.0.1:8080/api/v1/`）；
 * 3. 兜底 `http://127.0.0.1:8080/api/v1/`。
 *
 * 末尾漏写 "/" 会被自动补上，然后注入到这里。业务代码一律用 [apiBaseUrl]，
 * 不要在别处再写死地址（Retrofit、实时通道都从这里取）。
 */
object AppConfig {

    /** Mock 开关（`conest.mockApi`，同样支持 `local.properties` 覆盖）。 */
    val useMockApi: Boolean = BuildConfig.MOCK_API

    /**
     * 接口基地址，一定以 "/" 结尾。
     *
     * 关于模拟器：设备里的 `127.0.0.1` 是设备自己，`10.0.2.2` 是宿主别名；本机 API 37 模拟器上
     * 普通应用 UID 访问 `10.0.2.2` 会超时，`adb reverse` 也会「连得上但数据不通」。
     * 所以本地联调直接写宿主机的局域网 IP（例如 `http://192.168.1.20:8080/api/v1/`），
     * 真机与模拟器都走同一条路；换网络后改 `local.properties` 那一行并重新 `assembleDebug`。
     */
    val apiBaseUrl: String = BuildConfig.API_BASE_URL

    /** 实时通道地址：由 [apiBaseUrl] 推导（http→ws、https→wss），不用单独配。 */
    val realtimeUrl: String
        get() = realtimeUrlOf(apiBaseUrl)

    /** Mock 阶段固定验证码，联调用；P1 接真实后端时由服务端下发。 */
    const val MOCK_EMAIL_CODE: String = "123456"

    /**
     * 把接口返回的**相对路径**补成可直接加载的绝对地址。
     *
     * 服务端返回的头像 / 收款码 / 凭据地址都是 `/api/v1/...`（相对路径），
     * 好处是换域名、换端口、换内网 IP 都不用改数据库；显示前在这里拼一次。
     * 已经是 `http(s)://` 的值原样返回（兼容老的网络头像）。
     */
    fun absoluteUrl(path: String?): String? {
        val value = path?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (value.startsWith("http://") || value.startsWith("https://") || value.startsWith("file:")) return value
        if (!value.startsWith("/")) return value
        // apiBaseUrl 形如 http://host:8080/api/v1/ → 取 origin（scheme + host + port）
        val origin = apiBaseUrl.substringBefore("/api/").ifBlank { apiBaseUrl.trimEnd('/') }
        return origin + value
    }

    /** 环境名称，用于首页自检展示。 */
    val environmentLabel: String
        get() = if (useMockApi) "Mock 数据源" else "真实后端"

    /**
     * 把接口基地址换算成实时通道地址：`https://host/api/v1/` → `wss://host/api/v1/realtime`。
     *
     * 实时通道与接口永远同一台服务器，所以地址不单独配，避免「接口改了、WS 忘了改」。
     */
    fun realtimeUrlOf(base: String): String {
        val trimmed = base.trimEnd('/')
        val wsBase = when {
            trimmed.startsWith("https://") -> "wss://" + trimmed.removePrefix("https://")
            trimmed.startsWith("http://") -> "ws://" + trimmed.removePrefix("http://")
            else -> trimmed
        }
        return "$wsBase/realtime"
    }
}
