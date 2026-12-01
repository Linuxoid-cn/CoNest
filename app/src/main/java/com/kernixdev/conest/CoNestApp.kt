package com.kernixdev.conest

import android.app.Application
import android.content.Context
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.core.i18n.wrapWithLanguage

/**
 * 应用入口：只做依赖装配的初始化（DataStore 需要 Context）。
 * 业务初始化一律留在各自的 Repository / ViewModel 里。
 *
 * P18：`attachBaseContext` 里按用户选的语言包一层 `Configuration`，
 * 这样 Application 级别的 `getString()` 与界面里的 `stringResource()` 用的是同一种语言。
 */
class CoNestApp : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(wrapWithLanguage(base))
    }

    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
    }
}
