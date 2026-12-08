package com.campuseats.recommend

import com.campuseats.storage.ExplorationLevel

/**
 * 显式槽位合同：按探索欲档位下发稳妥 / 尝鲜配比。
 *
 * - 偏稳妥：3:0（3 稳妥，0 尝鲜）
 * - 均衡：2:1（2 稳妥 / 贴合，1 尝鲜）
 * - 爱尝鲜：1:2（1 稳妥 / 贴合，2 尝鲜）
 *
 * `FIT` 不是独立配比桶，而是从稳妥 / 贴合候选中优先占用今日临期校园团餐与单次需求命中项。
 * 桶 → 槽位、槽位 → 徽标、原始槽位字符串 → 槽位的映射都收敛在本对象，其他处统一引用。
 */
object SlotContract {
    data class Ratio(val safe: Int, val explore: Int)

    fun ratio(level: ExplorationLevel): Ratio = when (level) {
        ExplorationLevel.CAUTIOUS -> Ratio(safe = 3, explore = 0)
        ExplorationLevel.BALANCED -> Ratio(safe = 2, explore = 1)
        ExplorationLevel.ADVENTUROUS -> Ratio(safe = 1, explore = 2)
    }

    /** 候选桶默认归属的槽位；大模型未给出槽位时按此兜底。 */
    fun defaultSlot(bucket: CandidateBucket): RecommendSlot = when (bucket) {
        CandidateBucket.CAMPUS, CandidateBucket.ONESHOT -> RecommendSlot.FIT
        CandidateBucket.SAFE -> RecommendSlot.SAFE
        CandidateBucket.EXPLORE -> RecommendSlot.EXPLORE
    }

    /** 解析模型返回的槽位字符串；无法识别时返回 null。 */
    fun fromRawSlot(raw: String): RecommendSlot? = when (raw.uppercase()) {
        "SAFE" -> RecommendSlot.SAFE
        "FIT" -> RecommendSlot.FIT
        "EXPLORE" -> RecommendSlot.EXPLORE
        else -> null
    }

    /** 尝鲜池为空时，尝鲜位降级为冷门老店；再不足则回落稳妥位，避免空槽。 */
    fun downgradeSlot(slot: RecommendSlot): RecommendSlot = when (slot) {
        RecommendSlot.EXPLORE -> RecommendSlot.SAFE
        RecommendSlot.SAFE, RecommendSlot.FIT -> slot
    }

    /** 徽标文案：今日团餐 / 贴合当下 / 稳妥复购 / 待探尝鲜。 */
    fun badge(slot: RecommendSlot, bucket: CandidateBucket, isCampus: Boolean): String = when (slot) {
        RecommendSlot.FIT -> if (isCampus) "今日团餐" else "贴合当下"
        RecommendSlot.SAFE -> "稳妥复购"
        RecommendSlot.EXPLORE -> "待探尝鲜"
    }
}
