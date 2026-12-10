package com.campuseats.recommend

import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * ReasonGuard：理由与槽位徽章矛盾时，按信号支撑情况改写为本地确定性理由；
 * 信号也不支撑该槽位时丢弃候选。
 */
class ReasonGuardTest {

    private val localReason: (RecalledCandidate) -> String = { c ->
        "本地理由：${c.profile.merchant.stance.displayName}"
    }

    private val guard = ReasonGuard(localReason)

    private fun candidate(
        stance: MerchantStance,
        bucket: CandidateBucket,
        recordCount: Int = 2,
        goodCount: Int = 1,
        id: String = stance.name + bucket.name,
    ): RecalledCandidate {
        val profile: MerchantProfile = TestFixtures.merchantProfile(
            id = id,
            name = "店-$id",
            stance = stance,
            supplyMode = SupplyMode.DELIVERY,
        )
        return RecalledCandidate(
            profile = profile,
            bucket = bucket,
            urgentCutoffAtEpochMillis = null,
            lastEatenAtEpochMillis = null,
            daysSinceLastEaten = null,
            recentGoodCount = goodCount,
            recentBadCount = 0,
            slotHits = 0,
            referencePriceCents = null,
            likedItems = emptyList(),
            dislikedItems = emptyList(),
            oneShotMatched = false,
            historyRecordCount = recordCount,
            historyGoodCount = goodCount,
        )
    }

    @Test
    fun nonContradictoryReasonPassesThrough() {
        val c = candidate(MerchantStance.FAVORITE, CandidateBucket.SAFE)

        val decision = guard.guard(c, RecommendSlot.SAFE, "今天想吃点稳妥的，这家口碑稳定")

        assertThat(decision).isInstanceOf(GuardDecision.Kept::class.java)
        assertThat((decision as GuardDecision.Kept).reason).isEqualTo("今天想吃点稳妥的，这家口碑稳定")
    }

    @Test
    fun safeSlotWithExploreClaimIsRewrittenWhenSignalsSupportSafe() {
        val c = candidate(MerchantStance.FAVORITE, CandidateBucket.SAFE)

        val decision = guard.guard(c, RecommendSlot.SAFE, "新店尝鲜，正好试试换换口味")

        assertThat(decision).isInstanceOf(GuardDecision.Kept::class.java)
        val reason = (decision as GuardDecision.Kept).reason
        assertThat(reason).isEqualTo(localReason(c))
        assertThat(reason).doesNotContain("新店")
        assertThat(reason).doesNotContain("尝鲜")
    }

    @Test
    fun exploreSlotWithSafeClaimIsRewrittenWhenSignalsSupportExplore() {
        val c = candidate(MerchantStance.TO_EXPLORE, CandidateBucket.EXPLORE)

        val decision = guard.guard(c, RecommendSlot.EXPLORE, "回购复购，老顾客常点")

        assertThat(decision).isInstanceOf(GuardDecision.Kept::class.java)
        val reason = (decision as GuardDecision.Kept).reason
        assertThat(reason).isEqualTo(localReason(c))
        assertThat(reason).doesNotContain("回购")
        assertThat(reason).doesNotContain("复购")
    }

    @Test
    fun contradictionWithoutSignalSupportDropsCandidate() {
        // 待探商家被塞进稳妥复购位、理由却在说新店尝鲜，信号不支撑稳妥复购：丢弃而非保留矛盾理由。
        val c = candidate(MerchantStance.TO_EXPLORE, CandidateBucket.EXPLORE)

        val decision = guard.guard(c, RecommendSlot.SAFE, "新店尝鲜，正好试试换换口味")

        assertThat(decision).isEqualTo(GuardDecision.Dropped)
    }

    @Test
    fun blankReasonFallsBackToLocalReason() {
        val c = candidate(MerchantStance.FAVORITE, CandidateBucket.SAFE)

        val decision = guard.guard(c, RecommendSlot.SAFE, "   ")

        assertThat((decision as GuardDecision.Kept).reason).isEqualTo(localReason(c))
    }

    @Test
    fun fitSlotPassesReasonThroughRegardlessOfStance() {
        val c = candidate(MerchantStance.TO_EXPLORE, CandidateBucket.CAMPUS)

        val decision = guard.guard(c, RecommendSlot.FIT, "今日团餐，截单前来得及")

        assertThat((decision as GuardDecision.Kept).reason).isEqualTo("今日团餐，截单前来得及")
    }
}
