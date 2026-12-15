package com.campuseats.reminder

import com.campuseats.core.Clock
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 开团活动提醒编排调度：把「可被打扰的活动」换算成闹钟触发时刻交给 [GroupBuyReminderPort]，
 * 并按偏好对账系统日历事件。所有计划变更（保存 / 处置流转 / 停接 / 删除 / 重启）都经过这里，
 * 避免闹钟、日历事件与数据漂移。
 */
class GroupBuyReminderScheduler(
    private val activities: GroupBuyRepository,
    private val reminderPort: GroupBuyReminderPort,
    private val calendarPort: CalendarPort,
    private val preferences: UserPreferencesRepository,
    private val clock: Clock,
) {
    private val mutex = Mutex()

    /** 重启 / 应用更新后全量重注册闹钟，并按当前日历开关对账事件。 */
    suspend fun rescheduleAll() = mutex.withLock {
        reminderPort.cancelAll()
        // 到点预告先按原排期转为可订（保留身份 / 关注 / 渠道），再据此重排提醒。
        activities.promoteDuePreviews(clock.nowEpochMillis())
        val prefs = preferences.observePreferences().first()
        val all = activities.getAllActivities()
        all.forEach { scheduleAlarmsLocked(it, prefs.defaultReminderLeadMinutes) }
        reconcileCalendarLocked(all, prefs.calendarSyncEnabled)
        Unit
    }

    /** 活动保存后：撤掉旧闹钟按最新状态重排，并对账它自己的日历事件。 */
    suspend fun onActivitySaved(activityId: String) = mutex.withLock {
        val activity = activities.getActivity(activityId) ?: return
        reminderPort.cancel(GroupBuyReminderPlanner.alarmId(activityId, GroupBuyReminderSlot.OPEN))
        reminderPort.cancel(GroupBuyReminderPlanner.alarmId(activityId, GroupBuyReminderSlot.CUTOFF))
        val prefs = preferences.observePreferences().first()
        if (activity.acceptsReminders) {
            scheduleAlarmsLocked(activity, prefs.defaultReminderLeadMinutes)
        }
        reconcileCalendarLocked(listOf(activity), prefs.calendarSyncEnabled)
        Unit
    }

    /**
     * 处置变为「已跟团 / 本期跳过」、活动标记「已停接」或被删除：
     * 立即撤回尚未触发的闹钟，并删除对应日历事件。
     */
    suspend fun onActivityDismissed(activityId: String) = mutex.withLock {
        dismissLocked(activityId, activities.getActivity(activityId))
    }

    /** 删除活动：按删除前的活动快照撤回闹钟与日历事件（事件 id 随库删除一并消失）。 */
    suspend fun onActivityDeleted(activity: GroupBuyActivity) = mutex.withLock {
        dismissLocked(activity.id, activity)
    }

    private suspend fun dismissLocked(activityId: String, snapshot: GroupBuyActivity?) {
        reminderPort.cancel(GroupBuyReminderPlanner.alarmId(activityId, GroupBuyReminderSlot.OPEN))
        reminderPort.cancel(GroupBuyReminderPlanner.alarmId(activityId, GroupBuyReminderSlot.CUTOFF))
        if (snapshot?.calendarEventId != null) {
            calendarPort.deleteEvent(snapshot.calendarEventId!!)
            activities.setCalendarEventId(activityId, null)
        }
    }

    /** 日历同步开关切换：全量对账（关闭时清掉所有已同步事件）。 */
    suspend fun onCalendarSyncToggled(enabled: Boolean) = mutex.withLock {
        reconcileCalendarLocked(activities.getAllActivities(), enabled)
    }

    private fun scheduleAlarmsLocked(activity: GroupBuyActivity, defaultLeadMinutes: Int) {
        val now = clock.nowEpochMillis()
        GroupBuyReminderPlanner.triggers(activity, defaultLeadMinutes, now).forEach { trigger ->
            reminderPort.schedule(
                triggerAtEpochMillis = trigger.triggerAtEpochMillis,
                message = GroupBuyReminderMessage(
                    id = GroupBuyReminderPlanner.alarmId(trigger.activityId, trigger.slot),
                    title = if (trigger.slot == GroupBuyReminderSlot.CUTOFF) "截单提醒" else "开团提醒",
                    body = activity.summary.ifBlank { "待参与的开团活动" },
                    activityIds = listOf(activity.id),
                    payload = mapOf(
                        GroupBuyReminderPlanner.PAYLOAD_ACTIVITY_ID to trigger.activityId,
                        GroupBuyReminderPlanner.PAYLOAD_SLOT to trigger.slot.name,
                        GroupBuyReminderPlanner.PAYLOAD_TRIGGER_AT to trigger.triggerAtEpochMillis.toString(),
                    ),
                ),
            )
        }
    }

    private suspend fun reconcileCalendarLocked(all: List<GroupBuyActivity>, enabled: Boolean): Boolean {
        var success = true
        all.forEach { activity ->
            val qualifies = GroupBuyReminderPlanner.qualifiesForCalendarSync(activity) && enabled
            when {
                qualifies && activity.calendarEventId == null -> {
                    val eventId = calendarPort.writeEvent(buildEvent(activity)) ?: run {
                        success = false
                        return@forEach
                    }
                    activities.setCalendarEventId(activity.id, eventId)
                }
                !qualifies && activity.calendarEventId != null -> {
                    calendarPort.deleteEvent(activity.calendarEventId!!)
                    activities.setCalendarEventId(activity.id, null)
                }
            }
        }
        return success
    }

    private fun buildEvent(activity: GroupBuyActivity): CalendarEventSync {
        val start = activity.openAtEpochMillis ?: activity.cutoffAtEpochMillis!!
        val end = activity.cutoffAtEpochMillis ?: start + 30 * 60_000L
        return CalendarEventSync(
            activityId = activity.id,
            title = activity.summary.ifBlank { "开团活动" },
            description = activity.summary.takeIf { it.isNotBlank() },
            startEpochMillis = start,
            endEpochMillis = end,
            // 响铃只走 App 闹钟：日历事件不挂系统弹窗提醒，避免双重响铃。
            noReminder = true,
        )
    }
}

/**
 * 开团闹钟到点：把同一 5 分钟窗口内的活动聚合成一条汇总通知；活动已不再被打扰时静默。
 */
class GroupBuyReminderTrigger(
    private val activities: GroupBuyRepository,
    private val reminderPort: GroupBuyReminderPort,
    private val preferences: UserPreferencesRepository,
    private val clock: Clock,
) {
    sealed interface Result {
        data object ActivityMissing : Result
        data object Dismissed : Result
        data class Notified(val bucketStartMillis: Long, val activityIds: List<String>) : Result
    }

    suspend fun onAlarm(alarmId: String): Result {
        val parsed = parseAlarmId(alarmId) ?: return Result.ActivityMissing
        val activity = activities.getActivity(parsed.activityId) ?: return Result.ActivityMissing
        if (!activity.acceptsReminders) return Result.Dismissed
        // 仍是待开团预告时不提前打扰；到点转正后再由调度重排并正常提醒。
        if (activity.isUpcomingPreview(clock.nowEpochMillis())) return Result.Dismissed

        val prefs = preferences.observePreferences().first()
        val all = activities.getAllActivities()
        val now = clock.nowEpochMillis()
        val triggers = all.flatMap {
            GroupBuyReminderPlanner.triggers(
                it,
                prefs.defaultReminderLeadMinutes,
                now,
                pastGraceMillis = TRIGGER_GRACE_MILLIS,
            )
        }
        val own = triggers.firstOrNull {
            it.activityId == parsed.activityId && it.slot == parsed.slot
        } ?: return Result.Dismissed

        val bucket = GroupBuyReminderPlanner.bucketKey(own.triggerAtEpochMillis)
        val inBucket = triggers.filter {
            GroupBuyReminderPlanner.bucketKey(it.triggerAtEpochMillis) == bucket
        }
        val byId = all.associateBy { it.id }
        val message = GroupBuyReminderPlanner.summarize(bucket, inBucket, byId)
        reminderPort.notifyNow(message)
        return Result.Notified(bucket, message.activityIds)
    }

    private data class ParsedAlarm(val activityId: String, val slot: GroupBuyReminderSlot)

    companion object {
        /** 触发侧宽限：闹钟到点时 triggerAt 已过去几秒，需要仍能被汇总到本窗口。 */
        const val TRIGGER_GRACE_MILLIS: Long = 5 * 60_000L
    }

    private fun parseAlarmId(alarmId: String): ParsedAlarm? {
        val separator = alarmId.lastIndexOf(':')
        if (separator <= 0 || separator == alarmId.length - 1) return null
        val activityId = alarmId.substring(0, separator)
        val slot = runCatching {
            GroupBuyReminderSlot.valueOf(alarmId.substring(separator + 1))
        }.getOrNull() ?: return null
        return ParsedAlarm(activityId, slot)
    }
}
