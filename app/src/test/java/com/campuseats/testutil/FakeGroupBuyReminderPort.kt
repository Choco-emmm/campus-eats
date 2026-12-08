package com.campuseats.testutil

import com.campuseats.reminder.GroupBuyReminderMessage
import com.campuseats.reminder.GroupBuyReminderPort

class FakeGroupBuyReminderPort : GroupBuyReminderPort {

    data class Scheduled(val triggerAtEpochMillis: Long, val message: GroupBuyReminderMessage)

    val scheduled = mutableListOf<Scheduled>()
    val cancelled = mutableListOf<String>()
    val notified = mutableListOf<GroupBuyReminderMessage>()
    var cancelAllCount: Int = 0

    override fun schedule(triggerAtEpochMillis: Long, message: GroupBuyReminderMessage) {
        scheduled += Scheduled(triggerAtEpochMillis, message)
    }

    override fun cancel(reminderId: String) {
        cancelled += reminderId
    }

    override fun cancelAll() {
        cancelAllCount += 1
    }

    override fun notifyNow(message: GroupBuyReminderMessage) {
        notified += message
    }

    fun scheduledFor(activityId: String): List<Scheduled> =
        scheduled.filter { it.message.activityIds.contains(activityId) }
}
