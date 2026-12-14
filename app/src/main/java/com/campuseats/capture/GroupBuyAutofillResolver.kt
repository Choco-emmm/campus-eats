package com.campuseats.capture

import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.GroupBuyActivity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 活动缺失取餐时刻与提供取餐点的纯函数补全器（ADR-0019）。
 *
 * 取餐时刻优先级：消息明确 > 命中预订窗口常规取餐时刻 > 同餐段近期已确认活动；
 * 任何回落候选早于截单时刻时直接丢弃（防倒挂）。
 * 提供取餐点优先级：消息明确 > 来源/商家默认常用取餐点 > 同餐段近期已确认活动提供取餐点。
 */
data class AutofillResult(
    val pickupAtEpochMillis: Long?,
    val providedPickupPointIds: List<String>,
)

object GroupBuyAutofillResolver {

    fun resolve(
        explicitPickupAt: Long?,
        explicitPointIds: List<String>,
        cutoffAtEpochMillis: Long?,
        mealDateEpochDay: Long?,
        matchedRule: BookingWindowRule?,
        effectiveDefaultPointIds: List<String>,
        recentConfirmedSameSlot: List<GroupBuyActivity>,
        zoneId: ZoneId,
    ): AutofillResult {
        val pickupAt = resolvePickupAt(
            explicitPickupAt = explicitPickupAt,
            cutoffAtEpochMillis = cutoffAtEpochMillis,
            mealDateEpochDay = mealDateEpochDay,
            matchedRule = matchedRule,
            recentConfirmedSameSlot = recentConfirmedSameSlot,
            zoneId = zoneId,
        )
        val pointIds = resolveProvidedPointIds(
            explicitPointIds = explicitPointIds,
            effectiveDefaultPointIds = effectiveDefaultPointIds,
            recentConfirmedSameSlot = recentConfirmedSameSlot,
        )
        return AutofillResult(
            pickupAtEpochMillis = pickupAt,
            providedPickupPointIds = pointIds,
        )
    }

    private fun resolvePickupAt(
        explicitPickupAt: Long?,
        cutoffAtEpochMillis: Long?,
        mealDateEpochDay: Long?,
        matchedRule: BookingWindowRule?,
        recentConfirmedSameSlot: List<GroupBuyActivity>,
        zoneId: ZoneId,
    ): Long? {
        if (explicitPickupAt != null) return explicitPickupAt
        if (mealDateEpochDay == null) return null

        val mealDate = LocalDate.ofEpochDay(mealDateEpochDay)
        val ruleCandidate = matchedRule?.pickupMinuteOfDay?.let { minute ->
            anchorMinuteOnDate(mealDate, minute, zoneId)
        }?.takeIf { candidate ->
            cutoffAtEpochMillis == null || candidate >= cutoffAtEpochMillis
        }
        if (ruleCandidate != null) return ruleCandidate

        return recentConfirmedSameSlot
            .asSequence()
            .filter { it.hasValidTimeline() }
            .mapNotNull { activity ->
                val recentPickup = activity.pickupAtEpochMillis ?: return@mapNotNull null
                val time = Instant.ofEpochMilli(recentPickup).atZone(zoneId).toLocalTime()
                mealDate.atTime(time).atZone(zoneId).toInstant().toEpochMilli()
            }
            .firstOrNull { candidate ->
                cutoffAtEpochMillis == null || candidate >= cutoffAtEpochMillis
            }
    }

    private fun resolveProvidedPointIds(
        explicitPointIds: List<String>,
        effectiveDefaultPointIds: List<String>,
        recentConfirmedSameSlot: List<GroupBuyActivity>,
    ): List<String> {
        val cleanExplicit = explicitPointIds.cleanDistinct()
        if (cleanExplicit.isNotEmpty()) return cleanExplicit

        val cleanDefaults = effectiveDefaultPointIds.cleanDistinct()
        if (cleanDefaults.isNotEmpty()) return cleanDefaults

        return recentConfirmedSameSlot
            .asSequence()
            .map { activity ->
                activity.providedPickupPointIds
                    .ifEmpty { listOfNotNull(activity.pickupPointId) }
                    .cleanDistinct()
            }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
    }

    private fun anchorMinuteOnDate(date: LocalDate, minuteOfDay: Int, zoneId: ZoneId): Long =
        date.atTime((minuteOfDay / 60).coerceIn(0, 23), (minuteOfDay % 60).coerceIn(0, 59))
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()

    private fun GroupBuyActivity.hasValidTimeline(): Boolean {
        val openAfterCutoff = openAtEpochMillis != null &&
            cutoffAtEpochMillis != null &&
            openAtEpochMillis > cutoffAtEpochMillis
        val cutoffAfterPickup = cutoffAtEpochMillis != null &&
            pickupAtEpochMillis != null &&
            cutoffAtEpochMillis > pickupAtEpochMillis
        return !openAfterCutoff && !cutoffAfterPickup
    }

    private fun List<String>.cleanDistinct(): List<String> =
        map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}
