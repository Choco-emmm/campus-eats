package com.campuseats.storage

import java.time.Instant
import java.time.ZoneId

/**
 * 校园团餐当日场次：以本地时区每日 13:00（第 780 分钟）为界划分
 * 「午场（< 13:00）」与「晚场（≥ 13:00）」（GLOSSARY.md「发团来源」）。
 */
enum class MealSession {
    /** 午场：13:00 之前。 */
    LUNCH,

    /** 晚场：13:00 及以后。 */
    EVENING;

    companion object {
        const val SESSION_BOUNDARY_MINUTE = 13 * 60

        fun sessionOf(epochMillis: Long, zone: ZoneId): MealSession {
            val zdt = Instant.ofEpochMilli(epochMillis).atZone(zone)
            val minuteOfDay = zdt.hour * 60 + zdt.minute
            return if (minuteOfDay < SESSION_BOUNDARY_MINUTE) LUNCH else EVENING
        }

        /** 活动归属时刻：开团时刻优先，缺失时依次回退截单 / 取餐时刻。 */
        fun anchorOf(activity: GroupBuyActivity): Long? =
            activity.openAtEpochMillis ?: activity.cutoffAtEpochMillis ?: activity.pickupAtEpochMillis

        fun anchorOf(open: Long?, cutoff: Long?, pickup: Long?): Long? = open ?: cutoff ?: pickup
    }
}
