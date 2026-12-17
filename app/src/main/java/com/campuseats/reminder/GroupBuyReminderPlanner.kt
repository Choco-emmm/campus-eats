package com.campuseats.reminder

import com.campuseats.storage.GroupBuyActivity

/**
 * 开团提醒编排的纯 Kotlin 决策层（无 Android 依赖，可毫秒级 JVM 单测）：
 * 提前分钟数解析、触发时刻计算、5 分钟同窗分桶、紧急度排序与汇总消息组装。
 * 闹钟 / 日历等系统交互一律走薄端口，本类不直接触碰系统服务。
 */
object GroupBuyReminderPlanner {

    /** 同窗汇总窗口：5 分钟内触发的多个活动合并为一条汇总通知。 */
    const val SUMMARY_BUCKET_MILLIS: Long = 5 * 60_000L

    /** 编辑器预设提前分钟数。 */
    val PRESET_LEAD_MINUTES: List<Int> = listOf(5, 10, 15)

    const val MAX_LEAD_MINUTES: Int = 120

    const val PAYLOAD_ACTIVITY_ID = "activity_id"
    const val PAYLOAD_SLOT = "slot"
    const val PAYLOAD_TRIGGER_AT = "trigger_at_millis"
    const val PAYLOAD_BUCKET = "bucket_millis"

    fun openLeadMinutes(activity: GroupBuyActivity, defaultMinutes: Int): Int =
        activity.openLeadMinutesOverride ?: defaultMinutes.coerceIn(0, MAX_LEAD_MINUTES)

    fun cutoffLeadMinutes(activity: GroupBuyActivity, defaultMinutes: Int): Int =
        activity.cutoffLeadMinutesOverride ?: defaultMinutes.coerceIn(0, MAX_LEAD_MINUTES)

    fun alarmId(activityId: String, slot: GroupBuyReminderSlot): String =
        "$activityId:${slot.name}"

    /**
     * 计算活动在 [nowMillis] 之后仍需触发的提醒；已结束 / 已跟团 / 已跳过的活动不产生提醒。
     * 仅有推算截单（[GroupBuyActivity.cutoffIsEstimated]）但截单时刻已落库时，截单提醒照常排。
     */
    fun triggers(
        activity: GroupBuyActivity,
        defaultLeadMinutes: Int,
        nowMillis: Long,
        pastGraceMillis: Long = 0L,
    ): List<GroupBuyAlarm> {
        if (!activity.acceptsReminders) return emptyList()
        // 宽限仅补偿闹钟延迟，不能越过截单或取餐时间。
        if (activity.cutoffAtEpochMillis?.let { it <= nowMillis } == true ||
            activity.pickupAtEpochMillis?.let { it <= nowMillis } == true
        ) return emptyList()
        // 闹钟到点触发时 triggerAt 刚刚过去，若仍按 triggerAt > now 过滤会把自己的提醒丢掉
        // （截单 / 开团提醒窗口错位），触发侧因此传入一个宽限窗口。
        val earliest = nowMillis - pastGraceMillis
        val result = mutableListOf<GroupBuyAlarm>()

        activity.openAtEpochMillis?.let { openAt ->
            // 绝对提醒时刻优先；否则按相对提前分钟数推算开订前提醒。
            val triggerAt = activity.reminderAtEpochMillis
                ?: openAt - openLeadMinutes(activity, defaultLeadMinutes) * 60_000L
            if (triggerAt > earliest) {
                result += GroupBuyAlarm(activity.id, GroupBuyReminderSlot.OPEN, triggerAt, openAt)
            }
        }

        activity.cutoffAtEpochMillis?.let { cutoffAt ->
            val lead = cutoffLeadMinutes(activity, defaultLeadMinutes)
            val triggerAt = cutoffAt - lead * 60_000L
            if (triggerAt > earliest) {
                result += GroupBuyAlarm(activity.id, GroupBuyReminderSlot.CUTOFF, triggerAt, cutoffAt)
            }
        }

        return result
    }

    /** 把时刻向下对齐到 5 分钟窗口起点，作为同窗汇总的分桶键。 */
    fun bucketKey(epochMillis: Long): Long =
        Math.floorDiv(epochMillis, SUMMARY_BUCKET_MILLIS) * SUMMARY_BUCKET_MILLIS

    /**
     * 汇总一条同窗提醒：按紧急度（截单 / 开团时刻由近到远，截单槽位优先）排序，
     * [GroupBuyReminderMessage.activityIds] 携带桶内全部活动 id，供逐个直达渠道入口。
     */
    fun summarize(
        bucketStartMillis: Long,
        triggers: List<GroupBuyAlarm>,
        activities: Map<String, GroupBuyActivity>,
    ): GroupBuyReminderMessage {
        val ordered = triggers.sortedWith(
            compareBy({ it.urgencyAtEpochMillis }, { it.slot.ordinal })
        )
        val activityIds = ordered.map { it.activityId }.distinct()
        val summaries = ordered
            .mapNotNull { activities[it.activityId]?.summary?.takeIf { it.isNotBlank() } }
            .distinct()
        val hasCutoff = ordered.any { it.slot == GroupBuyReminderSlot.CUTOFF }
        val title = if (hasCutoff) {
            if (activityIds.size > 1) "截单提醒：${activityIds.size} 场开团即将截单" else "截单提醒：开团即将截单"
        } else {
            if (activityIds.size > 1) "开团提醒：${activityIds.size} 场开团即将开始" else "开团提醒：开团即将开始"
        }
        val body = when {
            summaries.isEmpty() -> "点击查看待参与的开团活动"
            else -> summaries.joinToString("、").take(120)
        }
        return GroupBuyReminderMessage(
            id = "bucket-$bucketStartMillis",
            title = title,
            body = body,
            activityIds = activityIds,
            payload = mapOf(
                PAYLOAD_BUCKET to bucketStartMillis.toString(),
                PAYLOAD_SLOT to (if (hasCutoff) GroupBuyReminderSlot.CUTOFF.name else GroupBuyReminderSlot.OPEN.name),
            ),
        )
    }

    /** 日历同步资格：已关注且至少有一个明确时刻（开团时刻，或非推算的截单时刻）。 */
    fun qualifiesForCalendarSync(activity: GroupBuyActivity): Boolean {
        if (activity.disposition != com.campuseats.storage.GroupBuyDisposition.WATCHING) return false
        if (activity.openAtEpochMillis != null) return true
        return activity.cutoffAtEpochMillis != null && !activity.cutoffIsEstimated
    }
}
