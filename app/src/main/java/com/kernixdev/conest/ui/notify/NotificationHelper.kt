package com.kernixdev.conest.ui.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kernixdev.conest.MainActivity
import com.kernixdev.conest.R

/**
 * 本地通知（P11，不接 FCM）：新账单 / 室友变动 / 被移出宿舍。
 *
 * 三个渠道（Android 8+ 必须显式建渠道，minSdk 26）：
 * - [CHANNEL_EXPENSE]（新账单）：别人记了一笔账；
 * - [CHANNEL_MEMBER]（室友/成员变动）：有人加入宿舍、成员资料变更；
 * - [CHANNEL_SYSTEM]（系统/被移除）：被移出宿舍这类「需要你知道」的事。
 *
 * 权限：Android 13+ 需要 `POST_NOTIFICATIONS`（[com.kernixdev.conest.MainActivity] 里请求一次）。
 * 没授权 / 用户关掉通知时 [NotificationManagerCompat.notify] 会被系统丢弃，
 * 这里额外判一次 `areNotificationsEnabled()`，避免无谓的构造开销。
 *
 * 点击通知固定打开 [MainActivity]（应用只有一个 Activity），走 SINGLE_TOP 复用已有界面。
 */
class NotificationHelper(private val context: Context) {

    /** 建渠道；重复调用是安全的（同 id 的渠道只创建一次）。 */
    fun ensureChannels() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_EXPENSE,
                context.getString(R.string.notify_channel_expense),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.notify_channel_expense_desc)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MEMBER,
                context.getString(R.string.notify_channel_member),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.notify_channel_member_desc)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SYSTEM,
                context.getString(R.string.notify_channel_system),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notify_channel_system_desc)
            },
        )
    }

    /** 新账单：`payerName` 记了一笔 `amountText`（说明 `note` 为空时不显示「 · 」）。 */
    fun notifyExpense(note: String, amountText: String, payerName: String) {
        val body = if (note.isBlank()) {
            context.getString(R.string.notify_expense_body, payerName, amountText)
        } else {
            context.getString(R.string.notify_expense_body_with_note, payerName, amountText, note)
        }
        post(
            channelId = CHANNEL_EXPENSE,
            title = context.getString(R.string.notify_expense_title),
            body = body,
        )
    }

    /** 室友加入 / 成员变动。 */
    fun notifyMember(memberName: String?) {
        val body = if (memberName.isNullOrBlank()) {
            context.getString(R.string.notify_member_body)
        } else {
            context.getString(R.string.notify_member_body_named, memberName)
        }
        post(
            channelId = CHANNEL_MEMBER,
            title = context.getString(R.string.notify_member_title),
            body = body,
        )
    }

    /** 被移出宿舍（红字提示页的推送版本）。 */
    fun notifyRemoved(dormName: String) {
        post(
            channelId = CHANNEL_SYSTEM,
            title = context.getString(R.string.notify_removed_title),
            body = context.getString(
                R.string.notify_removed_body,
                dormName.ifBlank { context.getString(R.string.dorm_removed_unknown_dorm) },
            ),
        )
    }

    /** Android 13+ 是否已拿到通知权限（低版本恒为 true）。 */
    fun canPost(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun post(channelId: String, title: String, body: String) {
        if (!canPost()) return
        ensureChannels()

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(nextNotificationId(), notification)
        }
    }

    private fun nextNotificationId(): Int = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()

    companion object {
        const val CHANNEL_EXPENSE = "conest_expense"
        const val CHANNEL_MEMBER = "conest_member"
        const val CHANNEL_SYSTEM = "conest_system"

        /** 点击通知 → MainActivity 的 PendingIntent 请求码。 */
        private const val REQUEST_CODE = 1001
    }
}
