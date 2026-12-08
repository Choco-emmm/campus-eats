package com.campuseats.reminder

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

/**
 * 一条提醒消息：id 同时作为闹钟请求键与通知 ID。
 */
data class ReminderMessage(
    val id: String,
    val title: String,
    val body: String,
    val payload: Map<String, String> = emptyMap(),
)

/**
 * Outer test seam (Spec #10): `AlarmManager` / 通知调度端口。
 * 业务侧只依赖本接口，单测用 `FakeReminderPort` 断言「排了什么、取消了什么、是否静默」。
 */
interface ReminderPort {
    fun schedule(triggerAtEpochMillis: Long, message: ReminderMessage)
    fun cancel(reminderId: String)
    fun cancelAll()
    fun notifyNow(message: ReminderMessage)
}

object NoOpReminderPort : ReminderPort {
    override fun schedule(triggerAtEpochMillis: Long, message: ReminderMessage) = Unit
    override fun cancel(reminderId: String) = Unit
    override fun cancelAll() = Unit
    override fun notifyNow(message: ReminderMessage) = Unit
}

/**
 * 生产实现：独立「查价提醒」通知渠道（中优先级、可单独静音），AlarmManager 精确到分钟。
 */
class AndroidReminderPort(
    private val context: Context,
) : ReminderPort {

    override fun schedule(triggerAtEpochMillis: Long, message: ReminderMessage) {
        ensureChannel()
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = alarmPendingIntent(message, PendingIntent.FLAG_UPDATE_CURRENT)
        try {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtEpochMillis, pendingIntent)
        } catch (_: SecurityException) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtEpochMillis, pendingIntent)
        }
    }

    override fun cancel(reminderId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode(reminderId),
            Intent(context, PriceCheckAlarmReceiver::class.java).putExtra(EXTRA_REMINDER_ID, reminderId),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    override fun cancelAll() = Unit // 计划数量很少，逐条 cancel 由调度器负责。

    override fun notifyNow(message: ReminderMessage) {
        ensureChannel()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val contentIntent = launchIntent?.let {
            PendingIntent.getActivity(
                context,
                requestCode(message.id),
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val notification: Notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(message.title)
            .setContentText(message.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .apply { contentIntent?.let { setContentIntent(it) } }
            .build()
        manager.notify(requestCode(message.id), notification)
    }

    private fun alarmPendingIntent(message: ReminderMessage, flags: Int): PendingIntent {
        val intent = Intent(context, PriceCheckAlarmReceiver::class.java)
            .putExtra(EXTRA_REMINDER_ID, message.id)
            .putExtra(EXTRA_REMINDER_TITLE, message.title)
            .putExtra(EXTRA_REMINDER_BODY, message.body)
        return PendingIntent.getBroadcast(
            context,
            requestCode(message.id),
            intent,
            flags or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "查价提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "周期查价计划到点提醒，可单独静音"
            }
        )
    }

    private fun requestCode(reminderId: String): Int = reminderId.hashCode()

    companion object {
        const val CHANNEL_ID = "price_check_reminders"
        const val EXTRA_REMINDER_ID = "reminder_id"
        const val EXTRA_REMINDER_TITLE = "reminder_title"
        const val EXTRA_REMINDER_BODY = "reminder_body"
    }
}
