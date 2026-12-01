package com.kernixdev.conest.ui.common

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 用系统浏览器打开一个链接（更新下载页 / 项目主页）。
 *
 * 返回是否真的打开了：没有浏览器、或链接非法时返回 `false`，由调用方提示用户手动复制。
 */
fun openInBrowser(context: Context, url: String): Boolean {
    if (url.isBlank()) return false
    return runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
