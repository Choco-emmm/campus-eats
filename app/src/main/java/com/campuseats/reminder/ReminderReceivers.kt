package com.campuseats.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.campuseats.CampusEatsApplication
import com.campuseats.core.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private fun Context.appContainerOrNull(): AppContainer? =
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
 * 开团提醒到点：交给 `GroupBuyReminderTrigger` 做同窗汇总；活动已不再被打扰时静默。
 */
class GroupBuyAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getStringExtra(AndroidGroupBuyReminderPort.EXTRA_REMINDER_ID) ?: return
        val container = context.appContainerOrNull() ?: return
        val pending = goAsync()
        receiverScope.launch {
            try {
                container.groupBuyReminderTrigger.onAlarm(reminderId)
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * 每日临期汇总闹钟到点：交编排层合并发出当天第一条汇总，再串排下一次闹钟。
 */
class ExpiryAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = context.appContainerOrNull() ?: return
        val pending = goAsync()
        receiverScope.launch {
            try {
                container.expirySummaryService.onDailyAlarm()
                container.expiryReminderScheduler.scheduleNextAfterAlarm()
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * 汇总通知里的「直达」动作：按活动归属商家的首选渠道入口拉起外部平台。
 */
class GroupBuyChannelLaunchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AndroidGroupBuyReminderPort.ACTION_LAUNCH_ACTIVITY) return
        val activityId = intent.getStringExtra(AndroidGroupBuyReminderPort.EXTRA_ACTIVITY_ID) ?: return
        val container = context.appContainerOrNull() ?: return
        val pending = goAsync()
        receiverScope.launch {
            try {
                val activity = container.groupBuyRepository.getActivity(activityId) ?: return@launch
                val profile = container.merchantRepository.observeMerchant(activity.merchantId).first()
                if (profile != null) {
                    container.channelLauncher.launchPreferred(profile)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * 重启 / 应用更新后重新注册所有启用的查价计划与未处置开团活动（AlarmManager 会随重启清空）。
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
                container.groupBuyReminderScheduler.rescheduleAll()
                container.expiryReminderScheduler.rescheduleAll()
                container.adviceReminderScheduler.rescheduleAll()
            } finally {
                pending.finish()
            }
        }
    }
}
