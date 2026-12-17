package com.campuseats.capture

import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.MealBookingWindow
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.SupplyMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** 与既有预订窗口偏离达到该分钟数时触发更新建议（默认 30 分钟）。 */
const val SIGNIFICANT_DEVIATION_MINUTES: Int = 30

/** 同商家同餐段连续开团触发建议所需的最小场次数。 */
const val CONSISTENT_HISTORY_MIN_COUNT: Int = 2

/** 连续开团视为“稳定时间规律”的最大允许抖动（分钟）。 */
const val CONSISTENT_HISTORY_TOLERANCE_MINUTES: Int = 20

enum class WindowSuggestionKind {
    /** 商家尚未配置该餐段预订窗口。 */
    NEW_WINDOW,

    /** 已有预订窗口，但新活动时间明显偏离既有规则。 */
    UPDATE_WINDOW,
}

data class BookingWindowSuggestion(
    val merchantId: String,
    val merchantName: String,
    val slot: CampusMealSlot,
    val proposedRule: BookingWindowRule,
    val kind: WindowSuggestionKind,
    val message: String,
) {
    /** 用于忽略去重的稳定键（同一商家+餐段+提议时刻不重复打扰）。 */
    val dedupeKey: String
        get() = "$merchantId:${slot.name}:${proposedRule.openDayOffset}:${proposedRule.cutoffDayOffset}:${proposedRule.openMinuteOfDay}:${proposedRule.cutoffMinuteOfDay}"
}

/**
 * 预订窗口轻量建议评估纯函数（#241）：
 * - AI 识图落成带明确开订/截单时间的校园团餐活动后：未配窗口 → 提议新建；已配且一致 → 不打扰；
 *   已配且明显偏离（≥30 分钟或跨日变化）→ 提议更新；
 * - 同商家同餐段连续 ≥2 次开团呈现稳定时间规律且未配置窗口 → 提议新建；
 * - 永不静默改写既有规则，仅输出建议对象供用户一键确认或忽略。
 */
object BookingWindowSuggestionEvaluator {

    private data class ExtractedTiming(
        val openMinute: Int,
        val cutoffMinute: Int,
        val openDayOffset: Int,
        val cutoffDayOffset: Int,
    )

    fun evaluate(
        merchant: MerchantProfile,
        landedActivity: GroupBuyActivity,
        recentMerchantActivities: List<GroupBuyActivity>,
        fromActiveVision: Boolean,
        zoneId: ZoneId,
    ): BookingWindowSuggestion? {
        if (merchant.merchant.supplyMode != SupplyMode.CAMPUS_GROUP_MEAL) return null
        val slot = landedActivity.mealSlot ?: return null
        val landedTiming = extractTiming(landedActivity, zoneId) ?: return null
        val existingRule = merchant.merchant.bookingWindowRules.firstOrNull {
            it.slot == slot && it.isConfigured
        }

        if (fromActiveVision) {
            return if (existingRule == null) {
                buildSuggestion(merchant, slot, landedTiming, WindowSuggestionKind.NEW_WINDOW)
            } else if (isSignificantlyDeviating(existingRule, landedTiming)) {
                buildSuggestion(merchant, slot, landedTiming, WindowSuggestionKind.UPDATE_WINDOW)
            } else {
                null
            }
        }

        // 非主动识图路径：同商家同餐段连续 ≥2 次稳定开团且未配置窗口时触发建议。
        if (existingRule != null) return null
        val sameSlotActivities = (recentMerchantActivities + landedActivity)
            .distinctBy { it.id }
            .filter { it.merchantId == merchant.merchant.id && it.mealSlot == slot }
            .sortedByDescending { it.createdAtEpochMillis }

        val timings = sameSlotActivities.mapNotNull { extractTiming(it, zoneId) }
        if (timings.size < CONSISTENT_HISTORY_MIN_COUNT) return null
        val window = timings.take(CONSISTENT_HISTORY_MIN_COUNT)
        val openSpread = window.maxOf { it.openMinute } - window.minOf { it.openMinute }
        val cutoffSpread = window.maxOf { it.cutoffMinute } - window.minOf { it.cutoffMinute }
        val sameOffset = window.map { it.openDayOffset to it.cutoffDayOffset }.distinct().size == 1
        if (openSpread > CONSISTENT_HISTORY_TOLERANCE_MINUTES ||
            cutoffSpread > CONSISTENT_HISTORY_TOLERANCE_MINUTES ||
            !sameOffset
        ) {
            return null
        }
        return buildSuggestion(merchant, slot, window.first(), WindowSuggestionKind.NEW_WINDOW)
    }

    /** 一键应用建议时生成新的商家预订窗口规则列表（保留其他餐段规则）。 */
    fun applySuggestion(
        existingRules: List<BookingWindowRule>,
        suggestion: BookingWindowSuggestion,
    ): List<BookingWindowRule> {
        val retained = existingRules.filterNot { it.slot == suggestion.slot }
        return retained + suggestion.proposedRule
    }

    private fun extractTiming(activity: GroupBuyActivity, zoneId: ZoneId): ExtractedTiming? {
        if (activity.cutoffIsEstimated) return null
        val openMillis = activity.openAtEpochMillis ?: return null
        val cutoffMillis = activity.cutoffAtEpochMillis ?: return null
        val openZdt = Instant.ofEpochMilli(openMillis).atZone(zoneId)
        val cutoffZdt = Instant.ofEpochMilli(cutoffMillis).atZone(zoneId)
        val openMin = openZdt.hour * 60 + openZdt.minute
        val cutoffMin = cutoffZdt.hour * 60 + cutoffZdt.minute
        val mealDate = activity.mealDateEpochDay?.let { LocalDate.ofEpochDay(it) } ?: cutoffZdt.toLocalDate()
        val rawOffset = ChronoUnit.DAYS.between(openZdt.toLocalDate(), mealDate).toInt().coerceIn(0, 14)
        val offset = if (rawOffset == 0 && openMin > cutoffMin) 1 else rawOffset
        val cutoffOffset = ChronoUnit.DAYS.between(cutoffZdt.toLocalDate(), mealDate).toInt()
        if (cutoffOffset !in 0..offset || cutoffMillis < openMillis) return null
        return ExtractedTiming(openMin, cutoffMin, offset, cutoffOffset)
    }

    private fun isSignificantlyDeviating(
        existing: BookingWindowRule,
        candidate: ExtractedTiming,
    ): Boolean {
        val existingOpen = existing.openMinuteOfDay ?: return true
        val existingCutoff = existing.cutoffMinuteOfDay ?: return true
        val openDiff = abs(candidate.openMinute - existingOpen)
        val cutoffDiff = abs(candidate.cutoffMinute - existingCutoff)
        val offsetChanged = existing.openDayOffset.coerceAtLeast(0) != candidate.openDayOffset ||
            existing.cutoffDayOffset != candidate.cutoffDayOffset
        return openDiff >= SIGNIFICANT_DEVIATION_MINUTES ||
            cutoffDiff >= SIGNIFICANT_DEVIATION_MINUTES ||
            offsetChanged
    }

    private fun buildSuggestion(
        merchant: MerchantProfile,
        slot: CampusMealSlot,
        timing: ExtractedTiming,
        kind: WindowSuggestionKind,
    ): BookingWindowSuggestion {
        val openText = MealBookingWindow.formatMinute(timing.openMinute)
        val cutoffText = MealBookingWindow.formatMinute(timing.cutoffMinute)
        val rangeText = if (timing.cutoffDayOffset > 0) {
            "提前 ${timing.openDayOffset} 天 $openText–提前 ${timing.cutoffDayOffset} 天 $cutoffText"
        } else when (timing.openDayOffset) {
            0 -> "当日 $openText–$cutoffText"
            1 -> "前一天 $openText–次日 $cutoffText"
            else -> "提前 ${timing.openDayOffset} 天 $openText–当天 $cutoffText"
        }
        val message = when (kind) {
            WindowSuggestionKind.NEW_WINDOW ->
                "检测到「${merchant.merchant.name}」常在 $rangeText 预订${slot.displayName}，保存为预订窗口？"
            WindowSuggestionKind.UPDATE_WINDOW ->
                "检测到「${merchant.merchant.name}」${slot.displayName}时间变为 $rangeText，更新预订窗口？"
        }
        val rule = BookingWindowRule(
            id = "suggested-${merchant.merchant.id}-${slot.name.lowercase()}",
            slot = slot,
            repeat = BookingRepeat.DAILY,
            openMinuteOfDay = timing.openMinute,
            cutoffMinuteOfDay = timing.cutoffMinute,
            openDayOffset = timing.openDayOffset,
            cutoffDayOffset = timing.cutoffDayOffset,
        )
        return BookingWindowSuggestion(
            merchantId = merchant.merchant.id,
            merchantName = merchant.merchant.name,
            slot = slot,
            proposedRule = rule,
            kind = kind,
            message = message,
        )
    }
}
