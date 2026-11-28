package com.kernixdev.conest

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kernixdev.conest.ui.AppRoot
import com.kernixdev.conest.ui.theme.AppTheme

/**
 * 单 Activity 架构的唯一入口。
 * 业务页面全部以 Compose 页面（Screen）的形式在这里挂载。
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            AppTheme {
                AppRoot()
            }
        }
    }
}
