package com.campuseats.storage

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * 查价计划 — 到点提醒用户去比价的周期计划（GLOSSARY.md）。
 *
 * 触发时刻用「当天第几分钟」表达，避免存储层的时区漂移；换时区时按本地时间重新解释。
 */
data class PriceCheckPlan(
    val id: String,
    val name: String,
    val triggerMinuteOfDay: Int,
    /** 空集合表示每天都触发。 */
    val repeatDays: Set<DayOfWeek>,
    val groupId: String?,
    val merchantIds: List<String>,
    val silentWhenLogged: Boolean,
    val enabled: Boolean,
    val couponUrl: String?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    val triggerText: String
        get() = "%02d:%02d".format(triggerMinuteOfDay / 60, triggerMinuteOfDay % 60)

    val repeatLabel: String
        get() = if (repeatDays.isEmpty()) {
            "每天"
        } else {
            repeatDays.sortedBy { it.value }.joinToString("、") { day ->
                "周" + "一二三四五六日"[day.value - 1]
            }
        }

    val scopeLabel: String
        get() = when {
            merchantIds.isNotEmpty() -> "${merchantIds.size} 家指定商家"
            groupId != null -> "按自定义分组"
            else -> "全部日常商家"
        }

    /** 该商家是否属于本次查价范围（指定商家集合与自定义分组取交集）。 */
    fun includes(profile: MerchantProfile): Boolean {
        if (merchantIds.isNotEmpty() && profile.merchant.id !in merchantIds) return false
        val targetGroup = groupId ?: return true
        return profile.groups.any { it.id == targetGroup }
    }

    /**
     * 下一次触发时刻：严格晚于 [nowMillis]，最多向后找 7 天。
     */
    fun nextTriggerAt(nowMillis: Long, zoneId: ZoneId): Long {
        val now = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val time = LocalTime.of(triggerMinuteOfDay / 60, triggerMinuteOfDay % 60)
        for (offset in 0..7L) {
            val date: LocalDate = now.toLocalDate().plusDays(offset)
            val candidate = date.atTime(time).atZone(zoneId).toInstant().toEpochMilli()
            if (candidate <= nowMillis) continue
            if (repeatDays.isEmpty() || date.dayOfWeek in repeatDays) return candidate
        }
        // 理论上不可达（每天都允许时 offset 0/1 必命中），保底按 24 小时后处理。
        return nowMillis + 24 * 3_600_000L
    }
}

data class PriceCheckPlanDraft(
    val id: String? = null,
    val name: String,
    val triggerMinuteOfDay: Int,
    val repeatDays: Set<DayOfWeek> = emptySet(),
    val groupId: String? = null,
    val merchantIds: List<String> = emptyList(),
    val silentWhenLogged: Boolean = true,
    val enabled: Boolean = true,
    val couponUrl: String? = null,
)

/**
 * 查价提醒落到的「当餐时段」：午饭 10:30–14:30，晚饭 16:30–20:30，其余时间扩成前后 2 小时。
 * 判断「当餐是否已打卡」时用它圈定用餐记录的时间窗。
 */
enum class MealPeriod(val displayName: String) {
    LUNCH("午饭"),
    DINNER("晚饭"),
    OTHER("这顿"),
}

data class MealWindow(
    val startMillis: Long,
    val endMillis: Long,
    val period: MealPeriod,
)

object MealWindows {
    private const val MINUTE_MILLIS = 60_000L

    fun around(nowMillis: Long, zoneId: ZoneId): MealWindow {
        val local = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val date = local.toLocalDate()
        val minute = local.hour * 60 + local.minute
        return when {
            minute in 10 * 60 + 30..14 * 60 + 30 -> window(date, 10 * 60 + 30, 14 * 60 + 30, MealPeriod.LUNCH, zoneId)
            minute in 16 * 60 + 30..20 * 60 + 30 -> window(date, 16 * 60 + 30, 20 * 60 + 30, MealPeriod.DINNER, zoneId)
            else -> MealWindow(
                startMillis = nowMillis - 120 * MINUTE_MILLIS,
                endMillis = nowMillis,
                period = MealPeriod.OTHER,
            )
        }
    }

    private fun window(
        date: LocalDate,
        startMinute: Int,
        endMinute: Int,
        period: MealPeriod,
        zoneId: ZoneId,
    ): MealWindow = MealWindow(
        startMillis = date.atTime(startMinute / 60, startMinute % 60).atZone(zoneId).toInstant().toEpochMilli(),
        endMillis = date.atTime(endMinute / 60, endMinute % 60).atZone(zoneId).toInstant().toEpochMilli(),
        period = period,
    )

    fun minuteOfDayText(minuteOfDay: Int): String =
        "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)
}
