package com.campuseats.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.campuseats.CampusEatsApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private fun Context.appContainerOrNull(): com.campuseats.core.AppContainer? =
    (applicationContext as? CampusEatsApplication)?.container

/**
 * 查价计划到点：交给 `PriceCheckTrigger` 判断「当餐已打卡则静默」，并串排下一次触发。
 */
class PriceCheckAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getStringExtra(AndroidReminderPort.EXTRA_REMINDER_ID) ?: return
        val container = context.appContainerOrNull() ?: return
        val pending = goAsync()
        receiverScope.launch {
            try {
                container.priceCheckTrigger.onAlarm(reminderId)
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * 重启 / 应用更新后重新注册所有启用的查价计划（AlarmManager 会随重启清空）。
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val container = context.appContainerOrNull() ?: return
        val pending = goAsync()
        receiverScope.launch {
            try {
                container.priceCheckScheduler.rescheduleAll()
            } finally {
                pending.finish()
            }
        }
    }
}
