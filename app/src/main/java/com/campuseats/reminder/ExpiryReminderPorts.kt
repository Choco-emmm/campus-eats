package com.campuseats.reminder

/**
 * 每日临期汇总闹钟调度端口：只负责排 / 撤每日固定时刻的系统闹钟，
 * 通知文案与发布走编排层 + [com.campuseats.notify.NotificationGateway]。
 */
interface ExpiryAlarmPort {
    /** 排下一次每日汇总闹钟；到点由 `ExpiryAlarmReceiver` 交给编排层处理。 */
    fun scheduleDaily(triggerAtEpochMillis: Long)

    /** 撤回全部临期汇总闹钟（开关关闭 / 重启对账时调用）。 */
    fun cancelAll()
}

object NoOpExpiryAlarmPort : ExpiryAlarmPort {
    override fun scheduleDaily(triggerAtEpochMillis: Long) = Unit
    override fun cancelAll() = Unit
}
