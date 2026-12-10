package com.campuseats.recommend

import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/**
 * 槽位不变量真值表（商家印象 × 历史体感 × 是否冷门）与配额丢弃策略：
 * 配额满时只能丢弃候选，不得把待探改写成稳妥复购，也不得把收藏改写成待探尝鲜。
 */
class SlotAssignerTest {

    private fun candidate(
        stance: MerchantStance,
        bucket: CandidateBucket,
        recordCount: Int = 0,
        goodCount: Int = 0,
        id: String = stance.name + bucket.name + recordCount + goodCount,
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

    // ---------- 不变量：稳妥复购 ----------

    @Test
    fun safeEligibilityTruthTable() {
        val rows = listOf(
            Triple(MerchantStance.FAVORITE, 0, true),
            Triple(MerchantStance.FAVORITE, 3, true),
            Triple(MerchantStance.NEUTRAL, 1, true),
            Triple(MerchantStance.NEUTRAL, 0, false),
            Triple(MerchantStance.TO_EXPLORE, 3, false),
            Triple(MerchantStance.AVOID, 3, false),
        )
        rows.forEach { (stance, good, eligible) ->
            val c = candidate(stance, CandidateBucket.SAFE, recordCount = 2, goodCount = good)
            assertWithMessage(stance.name).that(SlotAssigner.safeEligible(c)).isEqualTo(eligible)
        }
    }

    // ---------- 不变量：待探尝鲜 ----------

    @Test
    fun exploreEligibilityTruthTable() {
        val rows = listOf(
            // stance, recordCount, eligible
            Triple(MerchantStance.TO_EXPLORE, 0, true),
            Triple(MerchantStance.TO_EXPLORE, 4, true),
            Triple(MerchantStance.NEUTRAL, 0, true),
            Triple(MerchantStance.NEUTRAL, 1, true),
            Triple(MerchantStance.NEUTRAL, 2, false),
            Triple(MerchantStance.NEUTRAL, 5, false),
            Triple(MerchantStance.FAVORITE, 0, false),
            Triple(MerchantStance.AVOID, 0, false),
        )
        rows.forEach { (stance, records, eligible) ->
            val c = candidate(stance, CandidateBucket.EXPLORE, recordCount = records)
            assertWithMessage(stance.name + records.toString())
                .that(SlotAssigner.exploreEligible(c)).isEqualTo(eligible)
        }
    }

    @Test
    fun coldThresholdTreatsZeroOrOneRecordAsCold() {
        assertThat(SlotAssigner.isCold(0)).isTrue()
        assertThat(SlotAssigner.isCold(1)).isTrue()
        assertThat(SlotAssigner.isCold(2)).isFalse()
        assertThat(SlotAssigner.isCold(5)).isFalse()
    }

    // ---------- 不变量：贴合当下 ----------

    @Test
    fun fitEligibleOnlyForCampusOrOneshotCandidates() {
        assertThat(SlotAssigner.fitEligible(candidate(MerchantStance.NEUTRAL, CandidateBucket.CAMPUS))).isTrue()
        assertThat(SlotAssigner.fitEligible(candidate(MerchantStance.NEUTRAL, CandidateBucket.ONESHOT))).isTrue()
        assertThat(SlotAssigner.fitEligible(candidate(MerchantStance.NEUTRAL, CandidateBucket.SAFE))).isFalse()
        assertThat(SlotAssigner.fitEligible(candidate(MerchantStance.NEUTRAL, CandidateBucket.EXPLORE))).isFalse()
    }

    @Test
    fun fitCanCoexistWithAnyStance() {
        listOf(MerchantStance.FAVORITE, MerchantStance.NEUTRAL, MerchantStance.TO_EXPLORE, MerchantStance.AVOID)
            .forEach { stance ->
                val c = candidate(stance, CandidateBucket.CAMPUS)
                assertWithMessage(stance.name).that(SlotAssigner.fitEligible(c)).isTrue()
            }
    }

    // ---------- 配额满：丢弃而非改写 ----------

    @Test
    fun safeQuotaFullDropsFavoriteInsteadOfRewritingToExplore() {
        val ratio = SlotContract.Ratio(safe = 2, explore = 1)
        val usage = SlotUsage()
        val candidates = List(3) {
            candidate(MerchantStance.FAVORITE, CandidateBucket.SAFE, id = "fav-$it")
        }

        val decisions = candidates.map {
            SlotAssigner.assign(it, RecommendSlot.SAFE, ratio, usage)
        }

        val assigned = decisions.filterIsInstance<SlotDecision.Assigned>()
        assertThat(assigned.size).isEqualTo(2)
        assertThat(assigned.map { it.slot }).containsExactly(RecommendSlot.SAFE, RecommendSlot.SAFE)
        assertThat(decisions.filterIsInstance<SlotDecision.Dropped>()).hasSize(1)
        // 收藏候选未被改写为待探尝鲜。
        assertThat(assigned.none { it.slot == RecommendSlot.EXPLORE }).isTrue()
    }

    @Test
    fun exploreQuotaFullDropsToExploreInsteadOfRewritingToSafe() {
        val ratio = SlotContract.Ratio(safe = 2, explore = 1)
        val usage = SlotUsage()
        val candidates = List(3) {
            candidate(MerchantStance.TO_EXPLORE, CandidateBucket.EXPLORE, id = "explore-$it")
        }

        val decisions = candidates.map {
            SlotAssigner.assign(it, RecommendSlot.EXPLORE, ratio, usage)
        }

        val assigned = decisions.filterIsInstance<SlotDecision.Assigned>()
        assertThat(assigned.size).isEqualTo(1)
        assertThat(assigned.single().slot).isEqualTo(RecommendSlot.EXPLORE)
        assertThat(decisions.filterIsInstance<SlotDecision.Dropped>()).hasSize(2)
        // 待探候选未被改写为稳妥复购。
        assertThat(assigned.none { it.slot == RecommendSlot.SAFE }).isTrue()
    }

    @Test
    fun safeAndFitShareSafeQuota() {
        val ratio = SlotContract.Ratio(safe = 2, explore = 1)
        val usage = SlotUsage()
        val candidates = listOf(
            candidate(MerchantStance.NEUTRAL, CandidateBucket.CAMPUS, id = "campus-1"),
            candidate(MerchantStance.NEUTRAL, CandidateBucket.CAMPUS, id = "campus-2"),
            candidate(MerchantStance.FAVORITE, CandidateBucket.SAFE, id = "fav-1"),
        )

        val decisions = candidates.map {
            SlotAssigner.assign(it, RecommendSlot.FIT, ratio, usage)
        }

        val assigned = decisions.filterIsInstance<SlotDecision.Assigned>()
        assertThat(assigned.size).isEqualTo(2)
        assertThat(decisions.filterIsInstance<SlotDecision.Dropped>()).hasSize(1)
    }

    @Test
    fun illegalRequestedSlotFallsBackToLegalSlotWhenQuotaAvailable() {
        val ratio = SlotContract.Ratio(safe = 2, explore = 1)
        val usage = SlotUsage()
        // 收藏候选被模型误报为 EXPLORE；合法落点是 SAFE / FIT，不应丢弃在 SAFE 配额内。
        val c = candidate(MerchantStance.FAVORITE, CandidateBucket.SAFE, id = "fav-illegal")

        val decision = SlotAssigner.assign(c, RecommendSlot.EXPLORE, ratio, usage)

        assertThat(decision).isInstanceOf(SlotDecision.Assigned::class.java)
        assertThat((decision as SlotDecision.Assigned).slot).isAnyOf(
            RecommendSlot.SAFE, RecommendSlot.FIT,
        )
    }

    @Test
    fun unrequestedSlotFallsBackToBucketDefault() {
        val ratio = SlotContract.Ratio(safe = 2, explore = 1)
        val usage = SlotUsage()
        val c = candidate(MerchantStance.FAVORITE, CandidateBucket.SAFE, id = "fav-default")

        val decision = SlotAssigner.assign(c, null, ratio, usage)

        assertThat((decision as SlotDecision.Assigned).slot).isEqualTo(RecommendSlot.SAFE)
    }
}
