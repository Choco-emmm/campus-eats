package com.campuseats.recommend

import com.campuseats.storage.MerchantStance

/**
 * 槽位配额占用计数：稳妥复购与贴合当下共享 safe 配额，待探尝鲜独占 explore 配额。
 */
class SlotUsage(var safe: Int = 0, var explore: Int = 0) {
    fun hasSafe(ratio: SlotContract.Ratio): Boolean = safe < ratio.safe

    fun hasExplore(ratio: SlotContract.Ratio): Boolean = explore < ratio.explore

    fun take(slot: RecommendSlot) {
        when (slot) {
            RecommendSlot.SAFE, RecommendSlot.FIT -> safe++
            RecommendSlot.EXPLORE -> explore++
        }
    }
}

/** 槽位分配结果：命中合法且有余量的槽位，或被丢弃。 */
sealed interface SlotDecision {
    data class Assigned(val slot: RecommendSlot) : SlotDecision
    data object Dropped : SlotDecision
}

/**
 * 推荐槽位不变量与配额分配的纯函数策略层（GLOSSARY.md「推荐槽位」）：
 *
 * - **稳妥复购 SAFE**：只给「收藏」或「一般 + 有正向历史」的商家；
 * - **待探尝鲜 EXPLORE**：只给「待探」或冷门（用餐记录低于阈值）商家；
 * - **贴合当下 FIT**：可与任意商家印象并存，仅限今日临期校园团餐或单次当下需求命中项。
 *
 * 配额满时只丢弃候选，不做违规改写：不把待探候选塞进稳妥复购，也不把收藏候选塞进待探尝鲜。
 */
object SlotAssigner {

    /** 冷门口径：用餐记录数低于该阈值（0 或 1 条）视为冷门老店 / 新店。 */
    const val COLD_RECORD_THRESHOLD = 2

    fun isCold(recordCount: Int): Boolean = recordCount < COLD_RECORD_THRESHOLD

    fun safeEligible(stance: MerchantStance, goodCount: Int): Boolean = when (stance) {
        MerchantStance.FAVORITE -> true
        MerchantStance.NEUTRAL -> goodCount > 0
        MerchantStance.TO_EXPLORE, MerchantStance.AVOID -> false
    }

    fun exploreEligible(stance: MerchantStance, recordCount: Int): Boolean = when (stance) {
        MerchantStance.TO_EXPLORE -> true
        MerchantStance.NEUTRAL -> isCold(recordCount)
        MerchantStance.FAVORITE, MerchantStance.AVOID -> false
    }

    fun fitEligible(bucket: CandidateBucket): Boolean =
        bucket == CandidateBucket.CAMPUS || bucket == CandidateBucket.ONESHOT

    fun safeEligible(candidate: RecalledCandidate): Boolean =
        safeEligible(candidate.profile.merchant.stance, candidate.historyGoodCount)

    fun exploreEligible(candidate: RecalledCandidate): Boolean =
        exploreEligible(candidate.profile.merchant.stance, candidate.historyRecordCount)

    fun fitEligible(candidate: RecalledCandidate): Boolean = fitEligible(candidate.bucket)

    fun legalSlots(candidate: RecalledCandidate): List<RecommendSlot> = buildList {
        if (fitEligible(candidate)) add(RecommendSlot.FIT)
        if (safeEligible(candidate)) add(RecommendSlot.SAFE)
        if (exploreEligible(candidate)) add(RecommendSlot.EXPLORE)
    }

    /**
     * 为候选分配槽位：优先模型请求槽位，其次按合法槽位顺序回落；
     * 请求槽位非法时不强行保留，落到其余合法槽位；全部合法槽位配额已满则丢弃。
     */
    fun assign(
        candidate: RecalledCandidate,
        requested: RecommendSlot?,
        ratio: SlotContract.Ratio,
        usage: SlotUsage,
    ): SlotDecision {
        val legal = legalSlots(candidate)
        val requestedSlot = requested ?: SlotContract.defaultSlot(candidate.bucket)
        // 请求槽位合法：配额满时丢弃，不跨槽位改写（待探不塞稳妥、收藏不塞尝鲜）。
        if (requestedSlot in legal) {
            return if (quotaFree(requestedSlot, usage, ratio)) {
                usage.take(requestedSlot)
                SlotDecision.Assigned(requestedSlot)
            } else {
                SlotDecision.Dropped
            }
        }
        // 请求槽位非法：回落到其余合法槽位；仍按配额取用，全满则丢弃。
        for (slot in legal) {
            if (quotaFree(slot, usage, ratio)) {
                usage.take(slot)
                return SlotDecision.Assigned(slot)
            }
        }
        return SlotDecision.Dropped
    }

    private fun quotaFree(slot: RecommendSlot, usage: SlotUsage, ratio: SlotContract.Ratio): Boolean =
        when (slot) {
            RecommendSlot.SAFE, RecommendSlot.FIT -> usage.hasSafe(ratio)
            RecommendSlot.EXPLORE -> usage.hasExplore(ratio)
        }
}
