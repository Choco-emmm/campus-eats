package com.campuseats.ui.merchant

import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.MealBookingWindow

/** 「更多提前天数」自定义提前天数下限与上限（天）。 */
internal const val MIN_CUSTOM_OPEN_DAY_OFFSET: Int = 2
internal const val MAX_CUSTOM_OPEN_DAY_OFFSET: Int = 14

/** 提前开订天数分段模式：当天 / 前一天 / 更多提前天数（2..14 天）。 */
internal enum class OpenDayMode(val label: String) {
    SAME_DAY("当天开订"),
    PREVIOUS_DAY("前一天开订"),
    CUSTOM("更多提前天数"),
}

internal fun openDayModeFor(offset: Int): OpenDayMode = when {
    offset <= 0 -> OpenDayMode.SAME_DAY
    offset == 1 -> OpenDayMode.PREVIOUS_DAY
    else -> OpenDayMode.CUSTOM
}

/** 预订窗口常用快捷预设，点击一键填入餐段、开订/截单时刻与跨日偏移。 */
internal data class BookingWindowPreset(
    val id: String,
    val label: String,
    val slot: CampusMealSlot,
    val openMinuteOfDay: Int,
    val cutoffMinuteOfDay: Int,
    val openDayOffset: Int,
)

internal val BOOKING_WINDOW_PRESETS: List<BookingWindowPreset> = listOf(
    BookingWindowPreset(
        id = "lunch_same_day",
        label = "当日 09:00–11:00",
        slot = CampusMealSlot.LUNCH,
        openMinuteOfDay = 9 * 60,
        cutoffMinuteOfDay = 11 * 60,
        openDayOffset = 0,
    ),
    BookingWindowPreset(
        id = "lunch_prev_evening",
        label = "前晚 20:00–次日 11:00",
        slot = CampusMealSlot.LUNCH,
        openMinuteOfDay = 20 * 60,
        cutoffMinuteOfDay = 11 * 60,
        openDayOffset = 1,
    ),
    BookingWindowPreset(
        id = "dinner_same_day",
        label = "当日 14:00–17:00",
        slot = CampusMealSlot.DINNER,
        openMinuteOfDay = 14 * 60,
        cutoffMinuteOfDay = 17 * 60,
        openDayOffset = 0,
    ),
)

/**
 * 智能跨日推断：当用户选择的开订时刻晚于截单时刻且当前为「当天开订（0）」时，
 * 自动切换为「前一天开订（1）」；若用户已明确选定提前 1 天或更多天数则保持不变。
 */
internal fun inferOpenDayOffset(
    openMinuteOfDay: Int,
    cutoffMinuteOfDay: Int,
    currentOffset: Int,
): Int {
    val sanitized = currentOffset.coerceAtLeast(0)
    return if (sanitized == 0 && openMinuteOfDay > cutoffMinuteOfDay) 1 else sanitized
}

private val PREVIEW_WEEKDAY_CHARS = listOf("一", "二", "三", "四", "五", "六", "日")

/** 生成弹窗底部白话生效预览，如「每周一、三、五：前一天 20:00 开订 → 当天 11:00 截单 · 取餐 12:15」。 */
internal fun formatBookingRulePreview(
    repeat: BookingRepeat,
    weekDays: Collection<Int>,
    monthDays: Collection<Int>,
    openMinuteOfDay: Int?,
    cutoffMinuteOfDay: Int?,
    openDayOffset: Int,
    pickupMinuteOfDay: Int? = null,
    cutoffDayOffset: Int = 0,
): String {
    val repeatPrefix = when (repeat) {
        BookingRepeat.DAILY -> "每天"
        BookingRepeat.WEEKLY -> {
            val sorted = weekDays.filter { it in 1..7 }.distinct().sorted()
            if (sorted.isEmpty()) "每周（请至少选一天）"
            else "每周" + sorted.joinToString("、") { PREVIEW_WEEKDAY_CHARS[it - 1] }
        }
        BookingRepeat.MONTHLY -> {
            val sorted = monthDays.filter { it in 1..31 }.distinct().sorted()
            if (sorted.isEmpty()) "每月（请至少选一天）"
            else "每月" + sorted.joinToString("、") { "${it}日" }
        }
    }
    val offset = openDayOffset.coerceAtLeast(0)
    val openDayLabel = when (offset) {
        0 -> "当天"
        1 -> "前一天"
        else -> "提前 $offset 天"
    }
    val cutoffDayLabel = when (cutoffDayOffset) {
        0 -> "当天"
        1 -> "前一天"
        else -> "提前 $cutoffDayOffset 天"
    }
    val openStr = MealBookingWindow.formatMinute(openMinuteOfDay)
    val cutoffStr = MealBookingWindow.formatMinute(cutoffMinuteOfDay)
    val pickupStr = MealBookingWindow.formatMinute(pickupMinuteOfDay)
    val windowPart = when {
        openStr.isNotEmpty() && cutoffStr.isNotEmpty() -> "$openDayLabel $openStr 开订 → $cutoffDayLabel $cutoffStr 截单"
        openStr.isNotEmpty() -> "$openDayLabel $openStr 开订"
        cutoffStr.isNotEmpty() -> "$cutoffDayLabel $cutoffStr 截单"
        else -> ""
    }
    val pickupPart = if (pickupStr.isNotEmpty()) "取餐 $pickupStr" else ""
    val body = listOf(windowPart, pickupPart).filter { it.isNotEmpty() }.joinToString(" · ")
    return if (body.isEmpty()) {
        "$repeatPrefix：请至少设置一个时刻（开订 / 截单 / 取餐）"
    } else {
        "$repeatPrefix：$body"
    }
}
