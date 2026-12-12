package com.campuseats.recommend

import com.campuseats.core.DAY_MILLIS
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.RecommendationPoolPolicy
import com.campuseats.storage.TasteBudget
import com.campuseats.storage.assignedOnly
import com.campuseats.storage.isEligibleForDailyPool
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
        val recordCount: Int,
        val goodCount: Int,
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
        todayEpochDay: Int,
        budget: TasteBudget? = null,
        policy: RecommendationPoolPolicy = RecommendationPoolPolicy.DEFAULT,
        bookableMeals: List<BookableMealActivity> = emptyList(),
    ): List<RecalledCandidate> {
        // 未归属餐不参与复购召回（#208）。
        val byMerchant = records.assignedOnly().groupBy { it.merchantId!! }
        val effectiveBudget = budget?.effectiveFor(slot)
        val bookableByMerchant = bookableMeals.groupBy { it.merchantId }
        val eligible = profiles.mapNotNull { profile ->
            if (!passesHardFilter(profile, excludedMerchantIds, todayEpochDay, policy, bookableByMerchant)) {
                return@mapNotNull null
            }
            val stats = stats(profile.merchant.id, byMerchant[profile.merchant.id].orEmpty(), slot, now)
            val ageMillis = stats.lastEatenAt?.let { now - it }
            // 严格小于 72 小时才算近期吃过；恰为 72 小时或更久不触发降权。
            val recentlyEaten = ageMillis != null && ageMillis < antiRepeatHours * MILLIS_PER_HOUR
            val cutoff = urgentCutoffs[profile.merchant.id]
            // 72h 防重复豁免：今日仍在开团的校园团餐即使刚吃过也不降级，避免错过截单。
            val downgraded = recentlyEaten && cutoff == null
            // 预算软参考：超出容忍上限的候选排除；略超预算保留并在结果上标注。
            val verdict = BudgetPolicy.verdict(effectiveBudget, stats.referencePriceCents)
            if (verdict == BudgetVerdict.OVER_BUDGET) return@mapNotNull null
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
                historyRecordCount = stats.recordCount,
                historyGoodCount = stats.goodCount,
                budgetVerdict = verdict,
                recentlyEatenWithinWindow = downgraded,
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

    private fun passesHardFilter(
        profile: MerchantProfile,
        excluded: Set<String>,
        todayEpochDay: Int,
        policy: RecommendationPoolPolicy,
        bookableByMerchant: Map<String, List<BookableMealActivity>>,
    ): Boolean {
        val merchant = profile.merchant
        if (merchant.deletedAtEpochMillis != null || merchant.isArchived) return false
        // 避雷与当日未出摊的临时出摊是硬底线，任何候选池规则组合都不能放开。
        if (merchant.stance == MerchantStance.AVOID) return false
        if (!merchant.isEligibleForDailyPool(todayEpochDay)) return false
        if (!RecommendationPoolAdmission.admits(
                merchant = merchant,
                activities = bookableByMerchant[merchant.id].orEmpty(),
                todayEpochDay = todayEpochDay,
                policy = policy,
            )
        ) return false
        return merchant.id !in excluded
    }

    private fun classify(
        profile: MerchantProfile,
        stats: Stats,
        cutoff: Long?,
    ): CandidateBucket {
        val merchant = profile.merchant
        if (merchant.supplyMode.supportsMealSlot && cutoff != null) {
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
        // 不计入饮食偏好的记录不进入偏好统计，但仍参与最近吃过时间判断（见上）。
        val mine = records.filter { !it.excludeFromTasteProfile }
        val timed = mine.filter { it.eatenAtEpochMillis != null }
        val lastEatenAt = timed.mapNotNull { it.eatenAtEpochMillis }.maxOrNull()
        val recentFrom = now - RECENT_WINDOW_DAYS * DAY_MILLIS
        val recentGood = timed.count {
            it.sentiment == MealSentiment.GOOD && it.eatenAtEpochMillis!! >= recentFrom
        }
        val recentBad = timed.count {
            it.sentiment == MealSentiment.BAD && it.eatenAtEpochMillis!! >= recentFrom
        }
        val slotHits = mine.count { it.mealSlot == slot }
        val recordCount = mine.size
        val goodCount = mine.count { it.sentiment == MealSentiment.GOOD }
        val daysSinceLastEaten = lastEatenAt?.let {
            ((now - it).coerceAtLeast(0L) / DAY_MILLIS)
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
            recordCount = recordCount,
            goodCount = goodCount,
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
        val keywordMatch = tokens.any { haystack.contains(it) }
        return keywordMatch || parsePriceBudget(demand).matches(candidate.referencePriceCents)
    }

    /** 单次需求里的价格诉求；null 边界表示该方向不限。 */
    private data class PriceBudget(val minCents: Long?, val maxCents: Long?) {
        fun matches(priceCents: Long?): Boolean {
            // 无参考价时价格维度不参与，避免误杀；边界内即视为命中。
            if (priceCents == null) return true
            if (minCents != null && priceCents < minCents) return false
            if (maxCents != null && priceCents > maxCents) return false
            return true
        }
    }

    private fun parsePriceBudget(demand: String): PriceBudget {
        val range = Regex("""(\d+(?:\.\d+)?)\s*(?:-|~|到|—)\s*(\d+(?:\.\d+)?)\s*(?:元|块)""")
            .find(demand)
        if (range != null) {
            return PriceBudget(
                minCents = range.groupValues[1].toDoubleOrNull()?.let { (it * 100).toLong() },
                maxCents = range.groupValues[2].toDoubleOrNull()?.let { (it * 100).toLong() },
            )
        }
        val upper = Regex("""(\d+(?:\.\d+)?)\s*(?:元|块)\s*(?:以内|以下|内)""").find(demand)
        val lower = Regex("""(\d+(?:\.\d+)?)\s*(?:元|块)\s*(?:以上|起)""").find(demand)
        return PriceBudget(
            minCents = lower?.groupValues?.get(1)?.toDoubleOrNull()?.let { (it * 100).toLong() },
            maxCents = upper?.groupValues?.get(1)?.toDoubleOrNull()?.let { (it * 100).toLong() },
        )
    }

    // 近期吃过（72h 内）的候选在桶内排到最后，其余按既有印象与历史信号排序。
    private val campusOrder = compareBy<RecalledCandidate> { if (it.recentlyEatenWithinWindow) 1 else 0 }
        .thenBy { it.urgentCutoffAtEpochMillis ?: Long.MAX_VALUE }
        .thenBy { it.profile.merchant.name }

    private val safeOrder = compareBy<RecalledCandidate> { if (it.recentlyEatenWithinWindow) 1 else 0 }
        .thenByDescending {
            it.slotHits * SLOT_HIT_WEIGHT +
                it.recentGoodCount * RECENT_GOOD_WEIGHT +
                minOf(it.daysSinceLastEaten ?: 0L, RECENCY_DAYS_CAP) * RECENCY_DAYS_WEIGHT -
                it.recentBadCount * RECENT_BAD_WEIGHT
        }.thenBy { it.profile.merchant.name }

    private val exploreOrder = compareBy<RecalledCandidate> { if (it.recentlyEatenWithinWindow) 1 else 0 }
        .thenByDescending {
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

        // 稳妥桶排序系数：餐段命中、近期好评、距上次吃天数（封顶）与近期差评。
        private const val SLOT_HIT_WEIGHT = 3.0
        private const val RECENT_GOOD_WEIGHT = 2.0
        private const val RECENCY_DAYS_WEIGHT = 0.3
        private const val RECENT_BAD_WEIGHT = 1.5
        private const val RECENCY_DAYS_CAP = 30L
    }
}
