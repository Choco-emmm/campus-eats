package com.campuseats.purchase

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.campuseats.CampusEatsApplication
import com.campuseats.core.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private val adviceReceiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private fun Context.adviceContainerOrNull(): AppContainer? =
    (applicationContext as? CampusEatsApplication)?.container

/**
 * 每日采购建议闹钟到点：交编排层做本地门控与按需生成，再串排下一次闹钟。
 */
class AdviceAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = context.adviceContainerOrNull() ?: return
        val pending = goAsync()
        adviceReceiverScope.launch {
            try {
                container.scheduledAdviceService.onDailyAlarm()
                container.adviceReminderScheduler.scheduleNextAfterAlarm()
            } finally {
                pending.finish()
            }
        }
    }
}
