package com.campuseats.parser

/**
 * 时段桶：软去重按「商家 + 目标日期 + 时段桶」归并（GLOSSARY.md / Spec #16）。
 */
enum class TimeBucket(val displayName: String) {
    MORNING("早"),
    NOON("午"),
    EVENING("晚"),
    ALL_DAY("全天");

    companion object {
        /** 按分钟数归入时段桶；缺时刻时归全天。 */
        fun ofMinuteOfDay(minuteOfDay: Int?): TimeBucket {
            if (minuteOfDay == null) return ALL_DAY
            return when (minuteOfDay) {
                in 0..10*60 - 1 -> MORNING
                in 10*60..15*60 - 1 -> NOON
                else -> EVENING
            }
        }
    }
}
