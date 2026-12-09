package com.campuseats.ui.meal

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * 用餐时间在本地日期时间与 epoch 毫秒之间互转。
 *
 * Material3 日期选择器回传的毫秒是所选日期在 UTC 当日 00:00 的时刻；必须按 UTC 取日期，
 * 再与时分在目标时区组合，否则负 UTC 偏移下会被当成前一天晚上，造成日期回退一天。
 */
internal object MealLocalDateTime {

    /** 把本地日期 + 时分按 [zone] 组合成 epoch 毫秒。 */
    fun combine(date: LocalDate, hour: Int, minute: Int, zone: ZoneId): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    /** 从选择器回传的 UTC 零点毫秒取所选本地日期。 */
    fun dateFromPicker(millis: Long): LocalDate =
        Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate()

    /** 把 epoch 毫秒按 [zone] 还原成本地日期时间，用于回显与边界校验。 */
    fun localDateTime(millis: Long, zone: ZoneId): LocalDateTime =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()
}
