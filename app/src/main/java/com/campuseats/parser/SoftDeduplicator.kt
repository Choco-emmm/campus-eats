package com.campuseats.parser

/**
 * 软去重规则（Spec #16）：同一商家 + 目标日期（YYYY-MM-DD）+ 时段桶归并；
 * 同商家同日两场活动锚点时间差 ≤ 3 小时亦视为同一场，合并而不新建。
 * 纯 Kotlin 判定，持久化保护（人工编辑 / 已跟团 / 本期跳过不被覆盖）在仓库层执行。
 */
object SoftDeduplicator {

    const val MERGE_WINDOW_MILLIS = 3 * 60 * 60 * 1000L

    fun withinMergeWindow(first: Long?, second: Long?): Boolean {
        if (first == null || second == null) return false
        return kotlin.math.abs(first - second) <= MERGE_WINDOW_MILLIS
    }

    fun sameDate(firstEpochDay: Long, secondEpochDay: Long): Boolean = firstEpochDay == secondEpochDay

    fun bucketFor(openMinute: Int?, cutoffMinute: Int?, pickupMinute: Int?): TimeBucket =
        TimeBucket.ofMinuteOfDay(openMinute ?: cutoffMinute ?: pickupMinute)
}
