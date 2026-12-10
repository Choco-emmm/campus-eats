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
 * 六档餐段（GLOSSARY.md「餐段」）：与具体用餐时间解耦，可留空；
 * 不记具体时间时仍可保留餐段语义。
 */
enum class MealSlot(val displayName: String) {
    BREAKFAST("早餐"),
    BRUNCH("早午餐"),
    LUNCH("午餐"),
    SNACK("加餐"),
    DINNER("晚餐"),
    LATE_NIGHT("夜宵"),
    ;

    companion object {
        /** 按一天中的小时自动预选餐段；无法归类时返回 null（由用户手动选择或留空）。 */
        fun slotForHour(hour: Int): MealSlot? = when (hour) {
            in 21..23, in 0..4 -> LATE_NIGHT
            in 5..9 -> BREAKFAST
            in 10..11 -> BRUNCH
            in 12..13 -> LUNCH
            in 14..16 -> SNACK
            in 17..20 -> DINNER
            else -> null
        }

        /** 备份 / 旧数据回退：未知枚举值返回 null，不抛异常。 */
        fun fromRaw(raw: String?): MealSlot? =
            raw?.let { runCatching { valueOf(it) }.getOrNull() }
    }
}

/**
 * 用餐记录 — 单次吃过或下单打卡（GLOSSARY.md）。
 * 可绑定某个**商家**，也可暂不绑定成为**未归属餐**：此时商家线索只保留一段
 * [merchantNameSnapshot] 纯文本快照，不建商家、不参与商家匹配。
 * 用餐时间可选：留空表示「不记时间」，餐段仍可单独保留。
 */
data class MealRecord(
    val id: String,
    val merchantId: String?,
    val channelEntryId: String?,
    val eatenAtEpochMillis: Long?,
    val mealSlot: MealSlot?,
    val itemNames: List<String>,
    val paidPriceCents: Long?,
    val couponNote: String?,
    val sentiment: MealSentiment?,
    val reviewNote: String?,
    val photoPaths: List<String>,
    val excludeFromTasteProfile: Boolean = false,
    /**
     * 未归属餐的商家名纯文本快照：仅用于回显与补绑建议，不反查商家表、不建商家。
     * 已绑定商家的记录该字段为 null（商家名取自身份关联的商家）。
     */
    val merchantNameSnapshot: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    val paidPriceText: String get() = Money.formatYuan(paidPriceCents)

    /** 是否已绑定商家；未归属餐不进入口味画像、商家统计与复购建议。 */
    val isAssigned: Boolean get() = merchantId != null
}

data class MealRecordDraft(
    val id: String? = null,
    val merchantId: String? = null,
    val channelEntryId: String? = null,
    val eatenAtEpochMillis: Long? = null,
    val mealSlot: MealSlot? = null,
    val itemNames: List<String> = emptyList(),
    val paidPriceCents: Long? = null,
    val couponNote: String? = null,
    val sentiment: MealSentiment? = null,
    val reviewNote: String? = null,
    val photoPaths: List<String> = emptyList(),
    val excludeFromTasteProfile: Boolean = false,
    /** 未归属餐的商家名纯文本快照，语义同 [MealRecord.merchantNameSnapshot]。 */
    val merchantNameSnapshot: String? = null,
    /** 从截屏记一餐时带入的源截图内容 URI；仅在编辑器内暂存，保存时按需压缩，不落库。 */
    val sourcePhotoUri: String? = null,
)

/** 只保留已绑定商家的记录；未归属餐不进入画像、统计与推荐召回。 */
fun List<MealRecord>.assignedOnly(): List<MealRecord> = filter { it.isAssigned }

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
            val ordered = records.orderedTimedThenUntimed()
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
                lastEatenAtEpochMillis = records.mapNotNull { it.eatenAtEpochMillis }.maxOrNull(),
                totalRecords = records.size,
                latestSentiment = ordered.firstOrNull()?.sentiment,
            )
        }
    }
}

/**
 * 保存用餐记录后的非侵入式印象流转建议：只建议、绝不静默修改商家印象。
 */
data class StanceSuggestion(
    val merchantId: String,
    val suggestedStance: MerchantStance,
    val reason: String,
    val sourceRecordId: String,
) {
    companion object {
        fun from(merchantStance: MerchantStance, latest: MealRecord?): StanceSuggestion? {
            if (latest == null || !latest.isAssigned) return null
            return when (latest.sentiment) {
                MealSentiment.GOOD -> if (merchantStance == MerchantStance.FAVORITE) null else StanceSuggestion(
                    merchantId = latest.merchantId!!,
                    suggestedStance = MerchantStance.FAVORITE,
                    reason = "最近一餐给了好评，要把这家流转为「收藏」吗？",
                    sourceRecordId = latest.id,
                )
                MealSentiment.BAD -> if (merchantStance == MerchantStance.AVOID) null else StanceSuggestion(
                    merchantId = latest.merchantId!!,
                    suggestedStance = MerchantStance.AVOID,
                    reason = "最近一餐踩雷了，要把这家流转为「避雷」吗？",
                    sourceRecordId = latest.id,
                )
                else -> null
            }
        }
    }
}

/**
 * 用餐记录统一排序：记了时间的按用餐时间倒序在前，不记时间的按录入时间倒序补在后。
 */
fun List<MealRecord>.orderedTimedThenUntimed(): List<MealRecord> {
    val timed = filter { it.eatenAtEpochMillis != null }
        .sortedByDescending { it.eatenAtEpochMillis ?: 0L }
    val untimed = filter { it.eatenAtEpochMillis == null }
        .sortedByDescending { it.createdAtEpochMillis }
    return timed + untimed
}
