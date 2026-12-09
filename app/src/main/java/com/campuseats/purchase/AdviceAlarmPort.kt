package com.campuseats.purchase

/**
 * 每日采购建议闹钟调度端口：只负责排 / 撤每日固定时刻的系统闹钟，
 * 变更门控、建议生成与通知发布走编排层 [ScheduledAdviceService]。
 */
interface AdviceAlarmPort {
    /** 排下一次每日建议闹钟；到点由 `AdviceAlarmReceiver` 交给编排层处理。 */
    fun scheduleDaily(triggerAtEpochMillis: Long)

    /** 撤回全部采购建议闹钟（开关关闭 / 重启对账时调用）。 */
    fun cancelAll()
}

object NoOpAdviceAlarmPort : AdviceAlarmPort {
    override fun scheduleDaily(triggerAtEpochMillis: Long) = Unit
    override fun cancelAll() = Unit
}
