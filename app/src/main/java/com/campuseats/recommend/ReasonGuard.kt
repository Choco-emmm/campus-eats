package com.campuseats.recommend

/** ReasonGuard 判定结果：保留（可能改写理由）或丢弃候选。 */
sealed interface GuardDecision {
    data class Kept(val reason: String) : GuardDecision
    data object Dropped : GuardDecision
}

/**
 * 理由与槽位徽章一致性守卫（纯函数、可注入）：
 *
 * - 稳妥复购理由却在说「新店尝鲜」、待探尝鲜理由却在说「回购复购」，视为理由与徽章矛盾；
 * - 候选信号仍支撑当前槽位时，把矛盾理由改写为本地确定性理由；
 * - 信号也不支撑当前槽位时丢弃候选，不保留自相矛盾的推荐。
 */
class ReasonGuard(
    private val localReason: (RecalledCandidate) -> String = { LocalReasonText.build(it) },
) {
    fun guard(
        candidate: RecalledCandidate,
        slot: RecommendSlot,
        reason: String,
    ): GuardDecision {
        val trimmed = reason.trim()
        if (trimmed.isBlank()) return GuardDecision.Kept(localReason(candidate))

        val claimsExplore = EXPLORE_CLAIM.containsMatchIn(trimmed)
        val claimsSafe = SAFE_CLAIM.containsMatchIn(trimmed)
        val contradiction = when (slot) {
            RecommendSlot.SAFE -> claimsExplore
            RecommendSlot.EXPLORE -> claimsSafe
            RecommendSlot.FIT -> false
        }
        if (!contradiction) return GuardDecision.Kept(trimmed)

        val supportsSlot = when (slot) {
            RecommendSlot.SAFE -> SlotAssigner.safeEligible(candidate)
            RecommendSlot.EXPLORE -> SlotAssigner.exploreEligible(candidate)
            RecommendSlot.FIT -> SlotAssigner.fitEligible(candidate)
        }
        return if (supportsSlot) {
            GuardDecision.Kept(localReason(candidate))
        } else {
            GuardDecision.Dropped
        }
    }

    private companion object {
        val EXPLORE_CLAIM = Regex("新店|尝鲜|试试|换换口味|没吃过|新面孔|打卡新店|探索")
        val SAFE_CLAIM = Regex("回购|常点|常吃|收藏|口碑稳定|吃过几次|复购|老顾客|熟客")
    }
}
