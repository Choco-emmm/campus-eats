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
 * 生产实现：独立「开团提醒」高优先级通知渠道（与查价渠道 `price_check_reminders` 隔离），
 * AlarmManager 精准到分钟；汇总通知携带多个活动 id，逐个动作直达对应渠道入口。
 */
class AndroidGroupBuyReminderPort(
    private val context: Context,
) : GroupBuyReminderPort {

    override fun schedule(triggerAtEpochMillis: Long, message: GroupBuyReminderMessage) {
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
            Intent(context, GroupBuyAlarmReceiver::class.java).putExtra(EXTRA_REMINDER_ID, reminderId),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    override fun cancelAll() = Unit // 活动数量很少，逐条 cancel 由调度器负责。

    override fun notifyNow(message: GroupBuyReminderMessage) {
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
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(message.title)
            .setContentText(message.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .apply { contentIntent?.let { setContentIntent(it) } }

        // 汇总通知：桶内活动逐个一键直达渠道入口（最多挂 5 个动作，避免通知栏过长）。
        message.activityIds.take(MAX_ACTIONS).forEachIndexed { index, activityId ->
            val actionIntent = Intent(context, GroupBuyChannelLaunchReceiver::class.java)
                .setAction(ACTION_LAUNCH_ACTIVITY)
                .putExtra(EXTRA_ACTIVITY_ID, activityId)
            val actionPendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode("$activityId-launch"),
                actionIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(
                android.R.drawable.ic_menu_send,
                "直达 ${index + 1}",
                actionPendingIntent,
            )
        }

        manager.notify(requestCode(message.id), builder.build())
    }

    private fun alarmPendingIntent(message: GroupBuyReminderMessage, flags: Int): PendingIntent {
        val intent = Intent(context, GroupBuyAlarmReceiver::class.java)
            .putExtra(EXTRA_REMINDER_ID, message.id)
            .putExtra(EXTRA_REMINDER_TITLE, message.title)
            .putExtra(EXTRA_REMINDER_BODY, message.body)
            .putExtra(EXTRA_ACTIVITY_IDS, message.activityIds.toTypedArray())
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
            NotificationChannel(CHANNEL_ID, "开团提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "开团 / 截单前精准提醒，与查价提醒渠道隔离，可单独静音"
            }
        )
    }

    private fun requestCode(reminderId: String): Int = reminderId.hashCode()

    companion object {
        const val CHANNEL_ID = "group_buy_reminders"
        const val EXTRA_REMINDER_ID = "group_reminder_id"
        const val EXTRA_REMINDER_TITLE = "group_reminder_title"
        const val EXTRA_REMINDER_BODY = "group_reminder_body"
        const val EXTRA_ACTIVITY_IDS = "group_activity_ids"
        const val EXTRA_ACTIVITY_ID = "group_activity_id"
        const val ACTION_LAUNCH_ACTIVITY = "com.campuseats.action.LAUNCH_GROUP_ACTIVITY"
        private const val MAX_ACTIONS = 5
    }
}
