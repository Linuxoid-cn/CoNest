package com.kernixdev.conest.core.i18n

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import java.util.Locale

/**
 * 应用内可选语言（设置页「基本设置 → 语言」）。
 *
 * 三种语言对应 `res/values-*` 三份资源：
 * - [SimplifiedChinese] → `values/strings.xml`（默认，不写后缀）
 * - [TraditionalChinese] → `values-zh-rTW/strings.xml`
 * - [English] → `values-en/strings.xml`
 *
 * 切换方式：改偏好 → 用 [wrapWithLanguage] 包一层 `Configuration` → `Activity.recreate()`。
 * 这样 `stringResource()` 与 `context.getString()` 同时生效，不需要重启进程。
 */
enum class AppLanguage(val tag: String, val nativeName: String) {
    SimplifiedChinese("zh-CN", "简体中文"),
    TraditionalChinese("zh-TW", "繁體中文"),
    English("en", "English"),
    ;

    /** 该语言对应的 [Locale]（`zh-tw` 之类的大小写由 `forLanguageTag` 归一）。 */
    val locale: Locale get() = Locale.forLanguageTag(tag)

    companion object {
        /** 没有存过偏好时的默认语言：简体中文（与 `values/` 一致）。 */
        val DEFAULT: AppLanguage = SimplifiedChinese

        /** 容错解析：存的是 `zh-TW` / `en` 这类标签，也可以是枚举名；认不出就回默认。 */
        fun of(raw: String?): AppLanguage {
            val value = raw?.trim().orEmpty()
            if (value.isEmpty()) return DEFAULT
            return entries.firstOrNull { it.tag.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true) }
                ?: DEFAULT
        }
    }
}

/** 更新通道（与服务端 `app_releases.json` 里的 `channel` 字段一一对应）。 */
object UpdateChannel {
    const val STABLE = "stable"
    const val BETA = "beta"

    /** 通道名（设置页选择用；未知值按稳定版处理）。 */
    fun of(raw: String?): String = if (raw.equals(BETA, ignoreCase = true)) BETA else STABLE
}

/**
 * 应用级轻量偏好（`SharedPreferences`）。
 *
 * 只放「`attachBaseContext` 阶段就要读到」的东西，必须是同步读取，所以不用 DataStore；
 * 登录令牌那种异步数据仍然走 [com.kernixdev.conest.core.net.TokenStore]（DataStore）。
 */
object AppPrefs {

    private const val NAME = "conest.app"

    private const val KEY_LANGUAGE = "app.language"

    private const val KEY_AUTO_CHECK_UPDATE = "update.autoCheck"

    private const val KEY_UPDATE_CHANNEL = "update.channel"

    private fun prefs(context: Context) = runCatching {
        // attachBaseContext 阶段拿到的 Context 可能还没挂上 Application，做一次兜底
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
    }.getOrElse {
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
    }

    /** 当前语言（默认简体中文）。 */
    fun language(context: Context): AppLanguage =
        AppLanguage.of(prefs(context).getString(KEY_LANGUAGE, null))

    fun setLanguage(context: Context, language: AppLanguage) {
        prefs(context).edit().putString(KEY_LANGUAGE, language.tag).apply()
    }

    /** 启动时是否自动检查更新（默认开）。 */
    fun autoCheckUpdate(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_CHECK_UPDATE, true)

    fun setAutoCheckUpdate(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_CHECK_UPDATE, enabled).apply()
    }

    /** 更新通道（默认稳定版）。 */
    fun updateChannel(context: Context): String =
        UpdateChannel.of(prefs(context).getString(KEY_UPDATE_CHANNEL, null))

    fun setUpdateChannel(context: Context, channel: String) {
        prefs(context).edit().putString(KEY_UPDATE_CHANNEL, UpdateChannel.of(channel)).apply()
    }
}

/**
 * 用「用户选的语言」包一层 Context：`Application.attachBaseContext` 与
 * `Activity.attachBaseContext` 都调它，保证 `stringResource()` 和 `getString()` 口径一致。
 *
 * 为什么不改 `Locale.setDefault()`：那会污染整个进程的格式化行为（数字/日期），
 * 而这里只影响本应用拿到的 Resources。
 */
fun wrapWithLanguage(base: Context): Context {
    val language = AppPrefs.language(base)
    val config = Configuration(base.resources.configuration)
    config.setLocale(language.locale)
    config.setLayoutDirection(language.locale)
    return base.createConfigurationContext(config)
}

/** 从任意 Context 往上找 Activity（切换语言后需要 `recreate()`）。 */
fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
