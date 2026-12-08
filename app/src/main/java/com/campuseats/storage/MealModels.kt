package com.campuseats.storage

import com.campuseats.core.Money

/**
 * 三档体感（GLOSSARY.md「用餐记录」）：先录价格后可留空，餐后再补录。
 */
enum class MealSentiment(val displayName: String) {
    GOOD("好评"),
    NEUTRAL("一般"),
    BAD("踩雷"),
}

/**
 * 用餐记录 — 强制归属某个商家的单次吃过或下单打卡（GLOSSARY.md）。
 */
data class MealRecord(
    val id: String,
    val merchantId: String,
    val channelEntryId: String?,
    val eatenAtEpochMillis: Long,
    val itemNames: List<String>,
    val paidPriceCents: Long?,
    val couponNote: String?,
    val sentiment: MealSentiment?,
    val reviewNote: String?,
    val photoPaths: List<String>,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    val paidPriceText: String get() = Money.formatYuan(paidPriceCents)
}

data class MealRecordDraft(
    val id: String? = null,
    val merchantId: String,
    val channelEntryId: String? = null,
    val eatenAtEpochMillis: Long? = null,
    val itemNames: List<String> = emptyList(),
    val paidPriceCents: Long? = null,
    val couponNote: String? = null,
    val sentiment: MealSentiment? = null,
    val reviewNote: String? = null,
    val photoPaths: List<String> = emptyList(),
)

/**
 * 商家详情页自动汇总：好评/踩雷品名、历史参考价与最近一餐体感。
 */
data class MealInsights(
    val merchantId: String,
    val likedItems: List<String>,
    val dislikedItems: List<String>,
    val referencePriceCents: Long?,
    val lastEatenAtEpochMillis: Long?,
    val totalRecords: Int,
    val latestSentiment: MealSentiment?,
) {
    val referencePriceText: String get() = Money.formatYuan(referencePriceCents)

    companion object {
        const val MAX_PHOTOS = 3

        fun from(merchantId: String, records: List<MealRecord>): MealInsights {
            val ordered = records.sortedByDescending { it.eatenAtEpochMillis }
            val liked = LinkedHashSet<String>()
            val disliked = LinkedHashSet<String>()
            ordered.forEach { record ->
                when (record.sentiment) {
                    MealSentiment.GOOD -> liked.addAll(record.itemNames)
                    MealSentiment.BAD -> disliked.addAll(record.itemNames)
                    else -> Unit
                }
            }
            // 同一品名既被好评又被踩雷时，以最近一次的体感为准。
            ordered.forEach { record ->
                if (record.sentiment == MealSentiment.BAD) liked.removeAll(record.itemNames.toSet())
                if (record.sentiment == MealSentiment.GOOD) disliked.removeAll(record.itemNames.toSet())
            }
            return MealInsights(
                merchantId = merchantId,
                likedItems = liked.toList(),
                dislikedItems = disliked.toList(),
                referencePriceCents = ordered.firstOrNull { it.paidPriceCents != null }?.paidPriceCents,
                lastEatenAtEpochMillis = ordered.maxOfOrNull { it.eatenAtEpochMillis },
                totalRecords = records.size,
                latestSentiment = ordered.firstOrNull()?.sentiment,
            )
        }
    }
}

/**
 * 保存用餐记录后的非侵入式立场流转建议：只建议、绝不静默修改店铺立场。
 */
data class StanceSuggestion(
    val merchantId: String,
    val suggestedStance: MerchantStance,
    val reason: String,
    val sourceRecordId: String,
) {
    companion object {
        fun from(merchantStance: MerchantStance, latest: MealRecord?): StanceSuggestion? {
            if (latest == null) return null
            return when (latest.sentiment) {
                MealSentiment.GOOD -> if (merchantStance == MerchantStance.FAVORITE) null else StanceSuggestion(
                    merchantId = latest.merchantId,
                    suggestedStance = MerchantStance.FAVORITE,
                    reason = "最近一餐给了好评，要把这家流转为「收藏」吗？",
                    sourceRecordId = latest.id,
                )
                MealSentiment.BAD -> if (merchantStance == MerchantStance.AVOID) null else StanceSuggestion(
                    merchantId = latest.merchantId,
                    suggestedStance = MerchantStance.AVOID,
                    reason = "最近一餐踩雷了，要把这家流转为「避雷」吗？",
                    sourceRecordId = latest.id,
                )
                else -> null
            }
        }
    }
}
