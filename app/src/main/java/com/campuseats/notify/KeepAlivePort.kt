package com.campuseats.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat

/**
 * 后台常驻保活通知薄端口：开关开启后显示常驻通知，关闭后移除；测试注入 Fake，不触碰 NotificationManager。
 */
interface KeepAlivePort {
    /** 按开关状态显示 / 取消常驻保活通知。 */
    fun setKeepAliveNotification(enabled: Boolean)
}

object NoOpKeepAlivePort : KeepAlivePort {
    override fun setKeepAliveNotification(enabled: Boolean) = Unit
}

class AndroidKeepAlivePort(
    private val context: Context,
) : KeepAlivePort {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    override fun setKeepAliveNotification(enabled: Boolean) {
        val manager = notificationManager ?: return
        if (enabled) {
            ensureChannel(manager)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("后台保活中")
                .setContentText("保持后台监听微信群消息")
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .build()
            manager.notify(NOTIFICATION_ID, notification)
        } else {
            manager.cancel(NOTIFICATION_ID)
        }
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "后台保活", NotificationManager.IMPORTANCE_LOW).apply {
                description = "常驻通知用于保持后台监听微信群消息，关闭保活开关即可移除"
            },
        )
    }

    private companion object {
        const val CHANNEL_ID = "keep_alive"
        const val NOTIFICATION_ID = 2001
    }
}
