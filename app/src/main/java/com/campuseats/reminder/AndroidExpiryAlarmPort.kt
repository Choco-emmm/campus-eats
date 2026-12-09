package com.campuseats.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * 生产实现：每日固定时刻的临期汇总闹钟，AlarmManager 精准到分钟。
 * 通知发布不在本端口：到点由 [ExpiryAlarmReceiver] 交编排层经通知网关发出。
 */
class AndroidExpiryAlarmPort(
    private val context: Context,
) : ExpiryAlarmPort {

    override fun scheduleDaily(triggerAtEpochMillis: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = pendingIntent()
        try {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtEpochMillis, pendingIntent)
        } catch (_: SecurityException) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtEpochMillis, pendingIntent)
        }
    }

    override fun cancelAll() {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(pendingIntent())
    }

    private fun pendingIntent(): PendingIntent {
        val intent = Intent(context, ExpiryAlarmReceiver::class.java)
            .putExtra(EXTRA_ALARM_ID, ALARM_ID)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val ALARM_ID = "expiry_summary_daily"
        const val EXTRA_ALARM_ID = "expiry_alarm_id"
        private const val REQUEST_CODE = 41720601
    }
}
