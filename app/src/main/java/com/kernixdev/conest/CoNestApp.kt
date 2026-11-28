package com.kernixdev.conest

import android.app.Application
import com.kernixdev.conest.core.AppGraph

/**
 * 应用入口：只做依赖装配的初始化（DataStore 需要 Context）。
 * 业务初始化一律留在各自的 Repository / ViewModel 里。
 */
class CoNestApp : Application() {

    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
    }
}
