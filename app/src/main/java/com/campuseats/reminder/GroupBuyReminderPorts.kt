package com.campuseats.reminder

/**
 * 开团提醒槽位：开团前 / 截单前。
 */
enum class GroupBuyReminderSlot { OPEN, CUTOFF }

/**
 * 一次待触发的开团提醒：由纯 Kotlin 编排层算出，再交给闹钟端口落地。
 */
data class GroupBuyAlarm(
    val activityId: String,
    val slot: GroupBuyReminderSlot,
    val triggerAtEpochMillis: Long,
    /** 紧急度排序键：截单前用截单时刻，开团前用开团时刻。 */
    val urgencyAtEpochMillis: Long,
)

/**
 * 汇总提醒通知：同一 5 分钟窗口内的多个活动合并为一条，[activityIds] 支持逐个直达渠道入口。
 */
data class GroupBuyReminderMessage(
    val id: String,
    val title: String,
    val body: String,
    val activityIds: List<String>,
    val payload: Map<String, String> = emptyMap(),
)

/**
 * 开团提醒外部接缝（对齐 [ReminderPort] 范式）：业务侧只依赖本接口，单测用 Fake 断言排闹钟 / 撤回 / 汇总。
 */
interface GroupBuyReminderPort {
    fun schedule(triggerAtEpochMillis: Long, message: GroupBuyReminderMessage)
    fun cancel(reminderId: String)
    fun cancelAll()
    fun notifyNow(message: GroupBuyReminderMessage)
}

object NoOpGroupBuyReminderPort : GroupBuyReminderPort {
    override fun schedule(triggerAtEpochMillis: Long, message: GroupBuyReminderMessage) = Unit
    override fun cancel(reminderId: String) = Unit
    override fun cancelAll() = Unit
    override fun notifyNow(message: GroupBuyReminderMessage) = Unit
}

/**
 * 待写入系统日历的事件。[noReminder] 为 true 时事件不挂系统日历弹窗提醒，
 * 响铃只走 App 闹钟，避免与系统日历双重响铃。
 */
data class CalendarEventSync(
    val activityId: String,
    val title: String,
    val description: String?,
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val noReminder: Boolean,
    /** 全天日程（跟团预计收货）：DTSTART/DTEND 按 UTC 自然日零点，ALL_DAY = 1。 */
    val allDay: Boolean = false,
)

/**
 * 系统日历外部接缝：写入返回平台事件 id（失败返回 null），删除按事件 id 撤回。
 */
interface CalendarPort {
    fun writeEvent(event: CalendarEventSync): String?
    fun deleteEvent(eventId: String)
}

object NoOpCalendarPort : CalendarPort {
    override fun writeEvent(event: CalendarEventSync): String? = null
    override fun deleteEvent(eventId: String) = Unit
}
