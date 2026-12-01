package com.kernixdev.conest

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.kernixdev.conest.core.i18n.wrapWithLanguage
import com.kernixdev.conest.ui.AppRoot
import com.kernixdev.conest.ui.theme.AppTheme

/**
 * 单 Activity 架构的唯一入口。
 * 业务页面全部以 Compose 页面（Screen）的形式在这里挂载。
 */
class MainActivity : ComponentActivity() {

    /**
     * P18：按设置页选的语言包一层 `Configuration`。
     *
     * 设置页切换语言后会 `recreate()`，新的 Activity 走这里拿到新语言；
     * 不需要重启进程，也不影响系统语言（只影响本应用）。
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(wrapWithLanguage(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            AppTheme {
                // Android 13+ 通知权限：只请求一次，拒绝也不阻塞任何功能
                NotificationPermissionEffect()
                AppRoot()
            }
        }
    }
}

/**
 * 请求 `POST_NOTIFICATIONS`（API 33+）。
 *
 * - 只请求一次（`rememberSaveable` 标记）：用户拒绝后不再骚扰，通知自然不出现；
 * - 用户已授权 / 系统版本低于 33 时什么都不做；
 * - 请求结果不改变任何界面状态：通知是「锦上添花」，不该挡住记账。
 */
@Composable
private fun NotificationPermissionEffect() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return

    val context = LocalContext.current
    var requested by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { /* 拒绝不阻塞：NotificationHelper 会自己判断有没有权限 */ }

    LaunchedEffect(Unit) {
        if (requested) return@LaunchedEffect
        requested = true
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            runCatching { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }
}
