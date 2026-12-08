package com.campuseats.recommend

import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.orderedTimedThenUntimed

/**
 * 三桶配额分层本地召回：纯本地配额与历史信号排序，不接入外部检索增强。
 *
 * 硬过滤之后按「当日校园团餐 ≤3 + 稳妥复购 ≤7 + 待探/冷门 ≤5」配额取池；
 * 单次当下需求按关键词 / 自定义分组 / 参考价保送 ≤4 家；可用商家 ≤16 家时小池直通不截断。
 */
class CandidateRecall(
    private val antiRepeatHours: Long = ANTI_REPEAT_HOURS,
) {
    private class Stats(
        val lastEatenAt: Long?,
        val daysSinceLastEaten: Long?,
        val recentGood: Int,
        val recentBad: Int,
        val slotHits: Int,
        val referencePriceCents: Long?,
        val likedItems: List<String>,
        val dislikedItems: List<String>,
    )

    fun recall(
        profiles: List<MerchantProfile>,
        records: List<MealRecord>,
        urgentCutoffs: Map<String, Long>,
        excludedMerchantIds: Set<String>,
        oneShotDemand: String?,
        slot: MealSlot?,
        now: Long,
    ): List<RecalledCandidate> {
        val byMerchant = records.groupBy { it.merchantId }
        val eligible = profiles.mapNotNull { profile ->
            if (!passesHardFilter(profile, excludedMerchantIds)) return@mapNotNull null
            val stats = stats(profile.merchant.id, byMerchant[profile.merchant.id].orEmpty(), slot, now)
            val recentlyEaten = stats.lastEatenAt != null &&
                stats.lastEatenAt >= now - antiRepeatHours * MILLIS_PER_HOUR
            val cutoff = urgentCutoffs[profile.merchant.id]
            // 72h 防重复豁免：今日仍在开团的校园团餐即使刚吃过也保留，避免错过截单。
            if (recentlyEaten && cutoff == null) return@mapNotNull null
            RecalledCandidate(
                profile = profile,
                bucket = classify(profile, stats, cutoff),
                urgentCutoffAtEpochMillis = cutoff,
                lastEatenAtEpochMillis = stats.lastEatenAt,
                daysSinceLastEaten = stats.daysSinceLastEaten,
                recentGoodCount = stats.recentGood,
                recentBadCount = stats.recentBad,
                slotHits = stats.slotHits,
                referencePriceCents = stats.referencePriceCents,
                likedItems = stats.likedItems,
                dislikedItems = stats.dislikedItems,
                oneShotMatched = false,
            )
        }

        // 小池直通：可用非避雷商家不多时全量送入，不做配额截断。
        if (eligible.size <= SMALL_POOL_THRESHOLD) {
            return eligible
        }

        val oneshot = oneShotDemand?.takeIf { it.isNotBlank() }?.let { demand ->
            eligible.filter { matchesOneShot(it, demand) }.take(MAX_ONESHOT)
        }.orEmpty()

        val rest = eligible - oneshot.toSet()
        val campus = rest.filter { it.bucket == CandidateBucket.CAMPUS }
            .sortedWith(campusOrder)
            .take(MAX_CAMPUS)
        val safe = rest.filter { it.bucket == CandidateBucket.SAFE }
            .sortedWith(safeOrder)
            .take(MAX_SAFE)
        val explore = rest.filter { it.bucket == CandidateBucket.EXPLORE }
            .sortedWith(exploreOrder)
            .take(MAX_EXPLORE)

        return campus + safe + explore + oneshot.map {
            it.copy(bucket = CandidateBucket.ONESHOT, oneShotMatched = true)
        }
    }

    private fun passesHardFilter(profile: MerchantProfile, excluded: Set<String>): Boolean {
        val merchant = profile.merchant
        if (merchant.deletedAtEpochMillis != null || merchant.isArchived) return false
        if (merchant.stance == MerchantStance.AVOID) return false
        if (merchant.supplyMode != SupplyMode.DELIVERY &&
            merchant.supplyMode != SupplyMode.CAMPUS_GROUP_MEAL
        ) return false
        return merchant.id !in excluded
    }

    private fun classify(
        profile: MerchantProfile,
        stats: Stats,
        cutoff: Long?,
    ): CandidateBucket {
        val merchant = profile.merchant
        if (merchant.supplyMode == SupplyMode.CAMPUS_GROUP_MEAL && cutoff != null) {
            return CandidateBucket.CAMPUS
        }
        if (merchant.stance == MerchantStance.FAVORITE) return CandidateBucket.SAFE
        if (merchant.stance == MerchantStance.NEUTRAL && stats.recentGood > 0) return CandidateBucket.SAFE
        if (merchant.stance == MerchantStance.TO_EXPLORE) return CandidateBucket.EXPLORE
        // 超过 30 天未吃的冷门老店归入尝鲜桶；其余未归类项也先按尝鲜参与轮换。
        return CandidateBucket.EXPLORE
    }

    private fun stats(
        merchantId: String,
        records: List<MealRecord>,
        slot: MealSlot?,
        now: Long,
    ): Stats {
        // 不计入口味画像的记录不进入偏好统计，但仍参与最近吃过时间判断（见上）。
        val mine = records.filter { !it.excludeFromTasteProfile }
        val timed = mine.filter { it.eatenAtEpochMillis != null }
        val lastEatenAt = timed.mapNotNull { it.eatenAtEpochMillis }.maxOrNull()
        val recentFrom = now - RECENT_WINDOW_DAYS * MILLIS_PER_DAY
        val recentGood = timed.count {
            it.sentiment == MealSentiment.GOOD && it.eatenAtEpochMillis!! >= recentFrom
        }
        val recentBad = timed.count {
            it.sentiment == MealSentiment.BAD && it.eatenAtEpochMillis!! >= recentFrom
        }
        val slotHits = mine.count { it.mealSlot == slot }
        val daysSinceLastEaten = lastEatenAt?.let {
            ((now - it).coerceAtLeast(0L) / MILLIS_PER_DAY)
        }
        val liked = LinkedHashSet<String>()
        val disliked = LinkedHashSet<String>()
        mine.orderedTimedThenUntimed().forEach { record ->
            when (record.sentiment) {
                MealSentiment.GOOD -> liked.addAll(record.itemNames)
                MealSentiment.BAD -> disliked.addAll(record.itemNames)
                else -> Unit
            }
        }
        val referencePriceCents = mine.orderedTimedThenUntimed()
            .firstOrNull { it.paidPriceCents != null }
            ?.paidPriceCents
        return Stats(
            lastEatenAt = lastEatenAt,
            daysSinceLastEaten = daysSinceLastEaten,
            recentGood = recentGood,
            recentBad = recentBad,
            slotHits = slotHits,
            referencePriceCents = referencePriceCents,
            likedItems = liked.toList(),
            dislikedItems = disliked.toList(),
        )
    }

    private fun matchesOneShot(candidate: RecalledCandidate, demand: String): Boolean {
        val haystack = buildString {
            append(candidate.profile.merchant.name)
            append(candidate.profile.merchant.aliases)
            candidate.profile.groups.forEach { append(it.name) }
            append(candidate.profile.merchant.notes.orEmpty())
            append(candidate.likedItems)
        }.lowercase()
        val tokens = demand.lowercase().split(Regex("\\s+")).filter { it.length >= 2 }
        return tokens.any { haystack.contains(it) }
    }

    private val campusOrder = compareBy<RecalledCandidate> { it.urgentCutoffAtEpochMillis ?: Long.MAX_VALUE }
        .thenBy { it.profile.merchant.name }

    private val safeOrder = compareByDescending<RecalledCandidate> {
        it.slotHits * 3.0 + it.recentGoodCount * 2.0 +
            minOf(it.daysSinceLastEaten ?: 0L, 30L) * 0.3 - it.recentBadCount * 1.5
    }.thenBy { it.profile.merchant.name }

    private val exploreOrder = compareByDescending<RecalledCandidate> {
        minOf(it.daysSinceLastEaten ?: 30L, 30L).toDouble()
    }.thenBy { it.profile.merchant.name }

    companion object {
        const val MAX_CAMPUS = 3
        const val MAX_SAFE = 7
        const val MAX_EXPLORE = 5
        const val MAX_ONESHOT = 4
        const val SMALL_POOL_THRESHOLD = 16
        const val ANTI_REPEAT_HOURS = 72L
        const val RECENT_WINDOW_DAYS = 14L
        internal const val MILLIS_PER_HOUR = 3_600_000L
        internal const val MILLIS_PER_DAY = 86_400_000L
    }
}
