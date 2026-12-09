package com.campuseats.storage

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * 单个餐段的常用预订窗口：开订时刻 → 截单时刻（当日分钟数 0..1439），供通知归属场次时辅助定位。
 *
 * @param openMinuteOfDay 开订时刻（当日分钟数）；null 表示该餐段未配置窗口。
 * @param cutoffMinuteOfDay 截单时刻（当日分钟数）；null 表示该餐段未配置窗口。
 * @param openDayOffset 开订相对用餐日提前的天数：0 当日开订；1 前一日傍晚开订（跨午夜午餐）；
 *   2.. 提前数天的周订团餐。开订时刻晚于截单时刻时同样按跨午夜处理。
 */
@Serializable
data class MealBookingWindow(
    val openMinuteOfDay: Int? = null,
    val cutoffMinuteOfDay: Int? = null,
    val openDayOffset: Int = 0,
) {
    /** 两个时刻都齐备才算已配置；任一为空表示窗口已清空。 */
    val isConfigured: Boolean
        get() = openMinuteOfDay != null && cutoffMinuteOfDay != null

    companion object {
        /** 解析 `HH:mm` 为当日分钟数；非法输入返回 null。 */
        fun parseMinute(text: String): Int? {
            val parts = text.trim().split(":")
            if (parts.size != 2) return null
            val hour = parts[0].toIntOrNull() ?: return null
            val minute = parts[1].toIntOrNull() ?: return null
            if (hour !in 0..23 || minute !in 0..59) return null
            return hour * 60 + minute
        }

        /** 当日分钟数格式化为 `HH:mm`；空值返回空串。 */
        fun formatMinute(minute: Int?): String =
            minute?.let { "%02d:%02d".format(it / 60, it % 60) }.orEmpty()
    }
}

/**
 * 商家预订窗口 → 用餐日 + 餐段归属推断。
 *
 * 优先级：正文明确给出的用餐日 / 餐段 / 时刻优先于窗口推断；本推断只在正文证据不足时补缺。
 * 两条窗口同时覆盖当前时刻，或没有任何窗口覆盖时，视为归属含糊，返回 null 保留待人工核实，
 * 不静默猜测。不同商家的窗口互不影响；独立接龙的合并判定仍由活动作用域负责。
 */
object BookingWindowResolver {

    /** 窗口推断命中的唯一用餐场次。 */
    data class Match(val mealDateEpochDay: Long, val slot: CampusMealSlot)

    fun resolve(
        nowMillis: Long,
        zone: ZoneId,
        lunch: MealBookingWindow?,
        dinner: MealBookingWindow?,
    ): Match? {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val candidates = listOfNotNull(
            lunch?.takeIf { it.isConfigured }?.let { CampusMealSlot.LUNCH to it },
            dinner?.takeIf { it.isConfigured }?.let { CampusMealSlot.DINNER to it },
        )
        val matches = candidates.mapNotNull { (slot, window) ->
            matchFor(window, slot, nowMillis, today, zone)
        }
        // 午 / 晚两条窗口同时命中说明归属含糊，不挑一个静默合并；
        // 同一窗口跨多天开订区间重叠时，取最临近的用餐日。
        if (matches.map { it.slot }.distinct().size > 1) return null
        return matches.maxByOrNull { it.mealDateEpochDay }
    }

    private fun matchFor(
        window: MealBookingWindow,
        slot: CampusMealSlot,
        nowMillis: Long,
        today: LocalDate,
        zone: ZoneId,
    ): Match? {
        val openMinute = window.openMinuteOfDay ?: return null
        val cutoffMinute = window.cutoffMinuteOfDay ?: return null
        // 开订晚于截单视为跨午夜（傍晚开订、次日早晨截单）；显式提前天数优先。
        val explicitOffset = window.openDayOffset.coerceAtLeast(0)
        val offset = if (explicitOffset > 0) explicitOffset else if (openMinute > cutoffMinute) 1 else 0
        val earliest = today.minusDays(1)
        val latest = today.plusDays((offset + 1).toLong())
        val now = Instant.ofEpochMilli(nowMillis)
        var matched: LocalDate? = null
        var date = earliest
        while (!date.isAfter(latest)) {
            val openInstant = date.minusDays(offset.toLong())
                .atTime(LocalTime.of(openMinute / 60, openMinute % 60))
                .atZone(zone).toInstant()
            val cutoffInstant = date
                .atTime(LocalTime.of(cutoffMinute / 60, cutoffMinute % 60))
                .atZone(zone).toInstant()
            if (!now.isBefore(openInstant) && now.isBefore(cutoffInstant)) {
                matched = date
            }
            date = date.plusDays(1)
        }
        return matched?.let { Match(it.toEpochDay(), slot) }
    }
}
