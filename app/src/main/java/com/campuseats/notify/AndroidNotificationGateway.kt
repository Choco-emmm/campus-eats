package com.campuseats.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat

/**
 * 生产端口实现：权限查询读 `Settings.Secure`，跳转系统「通知使用权」设置页；
 * 临期汇总通知走独立「临期提醒」渠道发布。
 */
class AndroidNotificationGateway(
    private val context: Context,
) : NotificationGateway {

    override fun isPermissionGranted(): Boolean {
        return runCatching {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                ENABLED_NOTIFICATION_LISTENERS_KEY,
            ) ?: return false
            val self = context.packageName
            enabled.split(":").any { it == self || it.startsWith("$self/") }
        }.getOrDefault(false)
    }

    override fun openPermissionSettings() {
        runCatching {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    override fun postSummaryNotification(message: LocalSummaryNotification) {
        ensureChannel()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val contentIntent = pendingIntent(message)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(message.title)
            .setContentText(message.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .apply { contentIntent?.let { setContentIntent(it) } }
            .build()
        manager.notify(message.id.hashCode(), notification)
    }

    private fun pendingIntent(message: LocalSummaryNotification): PendingIntent? {
        val intent = if (message.openPurchaseAdvice) {
            Intent(context, com.campuseats.MainActivity::class.java)
                .putExtra(EXTRA_OPEN_PURCHASE_ADVICE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        } else {
            context.packageManager.getLaunchIntentForPackage(context.packageName)
        } ?: return null
        return PendingIntent.getActivity(
            context,
            message.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "临期提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "每日汇总临期 / 已过期囤货条目，可单独静音"
            }
        )
    }

    companion object {
        const val EXTRA_OPEN_PURCHASE_ADVICE = "open_purchase_advice"
        private const val CHANNEL_ID = "expiry_summary"
        private const val ENABLED_NOTIFICATION_LISTENERS_KEY = "enabled_notification_listeners"
    }
}
