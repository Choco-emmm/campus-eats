package com.campuseats.recommend

import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.GroupBuyRepository

/**
 * 推荐槽位合同（GLOSSARY.md「AI 每日推荐」）：稳妥复购 / 贴合当下 / 待探尝鲜。
 */
enum class RecommendSlot(val displayName: String) {
    SAFE("稳妥复购"),
    FIT("贴合当下"),
    EXPLORE("待探尝鲜"),
}

/**
 * 本地三桶召回的归类：当日校园团餐、稳妥复购、待探尝鲜，以及单次当下需求保送项。
 */
enum class CandidateBucket {
    CAMPUS,
    SAFE,
    EXPLORE,
    ONESHOT,
}

/**
 * 召回阶段的候选商家及本地统计信号；不直接面向界面，供 Prompt 装配与槽位分配使用。
 */
data class RecalledCandidate(
    val profile: MerchantProfile,
    val bucket: CandidateBucket,
    val urgentCutoffAtEpochMillis: Long?,
    val lastEatenAtEpochMillis: Long?,
    val daysSinceLastEaten: Long?,
    val recentGoodCount: Int,
    val recentBadCount: Int,
    val slotHits: Int,
    val referencePriceCents: Long?,
    val likedItems: List<String>,
    val dislikedItems: List<String>,
    val oneShotMatched: Boolean,
    val historyRecordCount: Int = 0,
    val historyGoodCount: Int = 0,
    val budgetVerdict: BudgetVerdict = BudgetVerdict.NO_BUDGET,
    /** 严格小于 72 小时内吃过：排序靠后但仍可翻到；≥72 小时不标记。 */
    val recentlyEatenWithinWindow: Boolean = false,
)

/** 最终落地到首页的一条推荐：槽位徽标、命中理由与本地画像一并透出。 */
data class RecommendedMerchant(
    val profile: MerchantProfile,
    val slot: RecommendSlot,
    val badge: String,
    val reason: String,
    val bucket: CandidateBucket,
    val budgetVerdict: BudgetVerdict = BudgetVerdict.NO_BUDGET,
)

/** 推荐结果来源：大模型在线重排，或未配置 / 离线 / 异常时的本地离线翻牌兜底。 */
enum class RecommendationSource {
    AI,
    LOCAL_FALLBACK,
}

data class DailyRecommendationResult(
    val items: List<RecommendedMerchant>,
    val source: RecommendationSource,
    /** 兜底至本地离线推荐时的一行克制提示；在线正常结果为 null。 */
    val fallbackNotice: String?,
    internal val availability: MealAvailability? = null,
)

/** 仅供会话内缓存复核，不写入 AI 回看记录。 */
data class MealAvailability(
    val meals: List<BookableMealActivity>,
    val urgent: Map<String, Long>,
    val policy: com.campuseats.storage.RecommendationPoolPolicy,
) {
    fun forTarget(day: Long?, slot: MealSlot?, today: Int, now: Long): MealAvailability {
        if (day == null || slot == null) return this
        val matching = meals.filter { meal ->
            (meal.mealDateEpochDay == null || meal.mealDateEpochDay == day) &&
                (meal.mealSlot == null || meal.mealSlot.name == slot.name) &&
                RecommendationPoolAdmission.matchesPickupWindow(meal, today, policy)
        }
        val deadlines = matching.mapNotNull { meal ->
            val cutoff = meal.urgentCutoff ?: return@mapNotNull null
            if (cutoff <= now || cutoff > now + GroupBuyRepository.URGENT_WINDOW_MILLIS) return@mapNotNull null
            meal.merchantId to cutoff
        }.groupBy({ it.first }, { it.second }).mapValues { it.value.min() }
        return copy(meals = matching, urgent = deadlines)
    }
}
