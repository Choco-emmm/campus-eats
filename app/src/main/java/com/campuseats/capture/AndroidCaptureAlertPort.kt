package com.campuseats.capture

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.campuseats.MainActivity

/**
 * 生产实现：独立「开团捕获提醒」高优先级渠道，无需悬浮窗权限。
 * 点击通知携带 activityId 直接打开对应开团活动。
 */
class AndroidCaptureAlertPort(
    private val context: Context,
) : CaptureAlertPort {

    override fun show(alert: CaptureAlert) {
        ensureChannel()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            alert.activityId?.let { putExtra(EXTRA_CAPTURE_ACTIVITY_ID, it) }
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            alert.sourceKey.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(alert.title)
            .setContentText(alert.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        manager.notify(alert.sourceKey.hashCode(), notification)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "开团捕获提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "特别关注来源捕获到新开团 / 新线索时立即提示，可单独关闭"
            }
        )
    }

    companion object {
        const val CHANNEL_ID = "capture_alerts"
        const val EXTRA_CAPTURE_ACTIVITY_ID = "capture_activity_id"
    }
}
