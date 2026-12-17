package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.core.DAY_MILLIS

/** 只在阶段变化、进入临期或跨日时唤醒。 */
internal fun nextActivityChange(activities: List<GroupBuyActivity>, clock: Clock, now: Long): Long {
    var next = clock.today().plusDays(1).atStartOfDay(clock.zoneId()).toInstant().toEpochMilli()
    fun consider(time: Long?) {
        if (time != null && time > now && time < next) next = time
    }
    for (activity in activities) {
        if (activity.isClosed) continue
        consider(activity.openAtEpochMillis)
        consider(activity.cutoffAtEpochMillis?.minus(GroupBuyRepository.URGENT_WINDOW_MILLIS))
        consider(activity.cutoffAtEpochMillis)
        consider(activity.pickupAtEpochMillis)
        if (activity.mealDateEpochDay == null && activity.cutoffAtEpochMillis == null &&
            activity.pickupAtEpochMillis == null
        ) {
            consider(activity.createdAtEpochMillis + DAY_MILLIS)
        }
    }
    return next
}
