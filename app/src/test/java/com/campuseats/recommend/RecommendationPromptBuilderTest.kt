package com.campuseats.recommend

import com.campuseats.storage.ExplorationLevel
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.TasteBudget
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.UserLockedProfile
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 发给 AI 的预算上下文只带当前餐段的一个有效值：默认值与其他餐段覆盖值都不得出现。
 * 关注单品 / 囤货只作优先消耗上下文，预算不对其金额做扣减。
 */
class RecommendationPromptBuilderTest {

    private val builder = RecommendationPromptBuilder()

    private fun candidate(profile: MerchantProfile): RecalledCandidate = RecalledCandidate(
        profile = profile,
        bucket = CandidateBucket.SAFE,
        urgentCutoffAtEpochMillis = null,
        lastEatenAtEpochMillis = null,
        daysSinceLastEaten = null,
        recentGoodCount = 0,
        recentBadCount = 0,
        slotHits = 0,
        referencePriceCents = null,
        likedItems = emptyList(),
        dislikedItems = emptyList(),
        oneShotMatched = false,
        budgetVerdict = BudgetVerdict.NO_BUDGET,
    )

    private fun build(budget: TasteBudget, slot: MealSlot?): RecommendationPromptBuilder.Assembly {
        val profile = TasteProfile(userLocked = UserLockedProfile(budget = budget))
        return builder.build(
            candidates = listOf(candidate(TestFixtures.merchantProfile(id = "m1", name = "候选店"))),
            profile = profile,
            activeStatuses = emptyList(),
            recentRecords = emptyList(),
            oneShotDemand = null,
            slot = slot,
            ratio = SlotContract.ratio(ExplorationLevel.BALANCED),
        )
    }

    @Test
    fun defaultOnly_carriesDefaultValue() {
        val assembly = build(
            TasteBudget(globalMaxCents = 3000L, slotOverrides = emptyMap()),
            MealSlot.LUNCH,
        )

        assertThat(assembly.userText).contains("参考预算：¥30.00 以内")
    }

    @Test
    fun singleSlotOverride_contextOnlyCarriesOverrideValue() {
        val assembly = build(
            TasteBudget(globalMaxCents = 3000L, slotOverrides = mapOf(MealSlot.LUNCH to 2500L)),
            MealSlot.LUNCH,
        )

        assertThat(assembly.userText).contains("¥25.00")
        assertThat(assembly.userText).doesNotContain("¥30.00")
    }

    @Test
    fun multiSlotOverride_contextOmitsOtherSlotOverridesAndDefault() {
        val assembly = build(
            TasteBudget(
                globalMaxCents = 3000L,
                slotOverrides = mapOf(
                    MealSlot.LUNCH to 2500L,
                    MealSlot.DINNER to 4000L,
                    MealSlot.BRUNCH to 2200L,
                ),
            ),
            MealSlot.LUNCH,
        )

        assertThat(assembly.userText).contains("¥25.00")
        assertThat(assembly.userText).doesNotContain("¥30.00")
        assertThat(assembly.userText).doesNotContain("¥40.00")
        assertThat(assembly.userText).doesNotContain("¥22.00")
    }

    @Test
    fun nullSlot_contextFallsBackToDefaultAndOmitsOverrides() {
        val assembly = build(
            TasteBudget(
                globalMaxCents = 3000L,
                slotOverrides = mapOf(MealSlot.LUNCH to 2500L, MealSlot.DINNER to 4000L),
            ),
            slot = null,
        )

        assertThat(assembly.userText).contains("¥30.00")
        assertThat(assembly.userText).doesNotContain("¥25.00")
        assertThat(assembly.userText).doesNotContain("¥40.00")
    }

    @Test
    fun noBudget_contextOmitsBudgetLine() {
        val assembly = build(TasteBudget(), MealSlot.LUNCH)

        assertThat(assembly.userText).doesNotContain("参考预算")
    }

    @Test
    fun trackedAndPantryLinesAreNotDeductedByBudget() {
        val tracked = listOf(
            RecommendationPromptBuilder.TrackedContextRow(
                merchantName = "卤味店",
                itemName = "卤蛋",
                tagLabel = "想买",
                note = "2 元以内",
            ),
        )
        val pantry = listOf(
            RecommendationPromptBuilder.PantryContextRow(
                merchantName = "泡面店",
                itemName = "红烧泡面",
                quantity = 2,
                unit = "桶",
                storageLabel = "常温",
                freshnessLabel = "充足",
                daysUntilExpiry = 3,
            ),
        )

        val lowBudget = builder.build(
            candidates = listOf(candidate(TestFixtures.merchantProfile(id = "m1", name = "候选店"))),
            profile = TasteProfile(userLocked = UserLockedProfile(budget = TasteBudget(globalMaxCents = 3000L))),
            activeStatuses = emptyList(),
            recentRecords = emptyList(),
            oneShotDemand = null,
            slot = MealSlot.LUNCH,
            ratio = SlotContract.ratio(ExplorationLevel.BALANCED),
            pantryItems = pantry,
            trackedItems = tracked,
        )
        val highBudget = builder.build(
            candidates = listOf(candidate(TestFixtures.merchantProfile(id = "m1", name = "候选店"))),
            profile = TasteProfile(userLocked = UserLockedProfile(budget = TasteBudget(globalMaxCents = 8000L))),
            activeStatuses = emptyList(),
            recentRecords = emptyList(),
            oneShotDemand = null,
            slot = MealSlot.LUNCH,
            ratio = SlotContract.ratio(ExplorationLevel.BALANCED),
            pantryItems = pantry,
            trackedItems = tracked,
        )

        val trackedLinesLow = lowBudget.userText.lines().filter { it.startsWith("- 关注：") }
        val trackedLinesHigh = highBudget.userText.lines().filter { it.startsWith("- 关注：") }
        val pantryLinesLow = lowBudget.userText.lines().filter { it.startsWith("- 囤货：") }
        val pantryLinesHigh = highBudget.userText.lines().filter { it.startsWith("- 囤货：") }

        assertThat(trackedLinesHigh).isEqualTo(trackedLinesLow)
        assertThat(pantryLinesHigh).isEqualTo(pantryLinesLow)
        // 关注单品的好价备注原样保留，不出现按预算扣减后的价格。
        assertThat(trackedLinesLow).contains("- 关注：[卤味店] 卤蛋（想买），备注：2 元以内")
        assertThat(lowBudget.userText).doesNotContain("扣减")
        assertThat(highBudget.userText).doesNotContain("扣减")
    }
}
