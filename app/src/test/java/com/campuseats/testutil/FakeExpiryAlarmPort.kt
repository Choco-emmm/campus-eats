package com.campuseats.testutil

import com.campuseats.reminder.ExpiryAlarmPort

/** 临期汇总闹钟端口 Fake：记录排闹钟 / 撤回调用，不触碰 AlarmManager。 */
class FakeExpiryAlarmPort : ExpiryAlarmPort {

    data class Scheduled(val triggerAtEpochMillis: Long)

    val scheduled = mutableListOf<Scheduled>()
    var cancelAllCount: Int = 0

    override fun scheduleDaily(triggerAtEpochMillis: Long) {
        scheduled += Scheduled(triggerAtEpochMillis)
    }

    override fun cancelAll() {
        cancelAllCount += 1
        scheduled.clear()
    }
}
