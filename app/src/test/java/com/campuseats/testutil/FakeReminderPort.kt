package com.campuseats.testutil

import com.campuseats.reminder.ReminderMessage
import com.campuseats.reminder.ReminderPort

class FakeReminderPort : ReminderPort {

    data class Scheduled(val triggerAtEpochMillis: Long, val message: ReminderMessage)

    val scheduled = mutableListOf<Scheduled>()
    val cancelled = mutableListOf<String>()
    val notified = mutableListOf<ReminderMessage>()
    var cancelAllCount: Int = 0

    override fun schedule(triggerAtEpochMillis: Long, message: ReminderMessage) {
        scheduled += Scheduled(triggerAtEpochMillis, message)
    }

    override fun cancel(reminderId: String) {
        cancelled += reminderId
    }

    override fun cancelAll() {
        cancelAllCount += 1
    }

    override fun notifyNow(message: ReminderMessage) {
        notified += message
    }

    fun scheduledFor(reminderId: String): List<Scheduled> =
        scheduled.filter { it.message.id == reminderId }
}
