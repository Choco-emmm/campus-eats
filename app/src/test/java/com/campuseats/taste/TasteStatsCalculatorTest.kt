package com.campuseats.taste

import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test

class TasteStatsCalculatorTest {

    private lateinit var clock: FakeClock
    private lateinit var calculator: TasteStatsCalculator
    private val now = TestFixtures.DEFAULT_NOW_EPOCH_MILLIS
    private val day = 86_400_000L

    @Before
    fun setUp() {
        clock = FakeClock(now)
        calculator = TasteStatsCalculator(clock)
    }

    @Test
    fun excludedRecords_areSkippedFromPricesFavoritesAndAvoids() {
        val records = listOf(
            TestFixtures.mealRecord(
                id = "r-excluded",
                merchantId = "m-x",
                mealSlot = MealSlot.LUNCH,
                itemNames = listOf("排除品"),
                paidPriceCents = 5000L,
                sentiment = MealSentiment.GOOD,
                excludeFromTasteProfile = true,
                eatenAtEpochMillis = now,
            ),
            TestFixtures.mealRecord(
                id = "r-1",
                merchantId = "m-1",
                mealSlot = MealSlot.LUNCH,
                itemNames = listOf("米饭"),
                paidPriceCents = 1000L,
                sentiment = MealSentiment.GOOD,
                eatenAtEpochMillis = now,
            ),
            TestFixtures.mealRecord(
                id = "r-2",
                merchantId = "m-1",
                mealSlot = MealSlot.LUNCH,
                itemNames = listOf("青菜"),
                paidPriceCents = 2000L,
                sentiment = MealSentiment.NEUTRAL,
                eatenAtEpochMillis = now,
            ),
            TestFixtures.mealRecord(
                id = "r-3",
                merchantId = "m-2",
                mealSlot = MealSlot.LUNCH,
                itemNames = listOf("汤"),
                paidPriceCents = 3000L,
                sentiment = MealSentiment.BAD,
                eatenAtEpochMillis = now,
            ),
        )

        val snapshot = calculator.compute(records) { id -> "店-$id" }

        assertThat(snapshot.globalAverageCents).isEqualTo(2000L)
        assertThat(snapshot.slotAverageCents[MealSlot.LUNCH]).isEqualTo(2000L)
        assertThat(snapshot.favoriteItems.map { it.name }).doesNotContain("排除品")
        assertThat(snapshot.favoriteMerchants.map { it.merchantId }).doesNotContain("m-x")
        assertThat(snapshot.avoidItemsByMerchant).doesNotContainKey("m-x")
    }

    @Test
    fun slotBelowThreeSamples_isOmittedAndFallsBackToGlobalAverage() {
        val records = listOf(
            TestFixtures.mealRecord(
                id = "r-1",
                mealSlot = MealSlot.LUNCH,
                paidPriceCents = 1000L,
                eatenAtEpochMillis = now,
            ),
            TestFixtures.mealRecord(
                id = "r-2",
                mealSlot = MealSlot.LUNCH,
                paidPriceCents = 2000L,
                eatenAtEpochMillis = now,
            ),
            TestFixtures.mealRecord(
                id = "r-3",
                mealSlot = MealSlot.LUNCH,
                paidPriceCents = 3000L,
                eatenAtEpochMillis = now,
            ),
            TestFixtures.mealRecord(
                id = "r-dinner",
                mealSlot = MealSlot.DINNER,
                paidPriceCents = 900L,
                eatenAtEpochMillis = now,
            ),
        )

        val snapshot = calculator.compute(records) { null }

        assertThat(snapshot.globalAverageCents).isEqualTo(1725L)
        assertThat(snapshot.slotAverageCents).containsExactly(MealSlot.LUNCH, 2000L)
        assertThat(snapshot.slotAverageCents).doesNotContainKey(MealSlot.DINNER)
    }

    @Test
    fun favoritesAggregatedFromRecentNinetyDaysAndOldGoodMealsAreExcluded() {
        val records = listOf(
            TestFixtures.mealRecord(
                id = "r-good-1",
                merchantId = "m-1",
                itemNames = listOf("米饭"),
                sentiment = MealSentiment.GOOD,
                eatenAtEpochMillis = now,
            ),
            TestFixtures.mealRecord(
                id = "r-good-2",
                merchantId = "m-1",
                itemNames = listOf("米饭"),
                sentiment = MealSentiment.GOOD,
                eatenAtEpochMillis = now - day,
            ),
            TestFixtures.mealRecord(
                id = "r-good-3",
                merchantId = "m-2",
                itemNames = listOf("面条"),
                sentiment = MealSentiment.GOOD,
                eatenAtEpochMillis = now - 30 * day,
            ),
            TestFixtures.mealRecord(
                id = "r-old",
                merchantId = "m-3",
                itemNames = listOf("旧品"),
                sentiment = MealSentiment.GOOD,
                eatenAtEpochMillis = now - 91 * day,
            ),
            TestFixtures.mealRecord(
                id = "r-bad",
                merchantId = "m-2",
                itemNames = listOf("辣汤"),
                sentiment = MealSentiment.BAD,
                eatenAtEpochMillis = now - 2 * day,
            ),
        )

        val snapshot = calculator.compute(records) { id -> "店-$id" }

        val rice = snapshot.favoriteItems.first { it.name == "米饭" }
        assertThat(rice.count).isEqualTo(2)
        assertThat(snapshot.favoriteItems.map { it.name }).doesNotContain("旧品")
        assertThat(snapshot.favoriteMerchants.first().merchantId).isEqualTo("m-1")
        assertThat(snapshot.avoidItemsByMerchant["m-2"]).containsExactly("辣汤")
    }

    @Test
    fun unassignedRecords_areSkippedFromPricesFavoritesAndAvoids() {
        val records = listOf(
            TestFixtures.mealRecord(
                id = "r-unbound",
                merchantId = null,
                merchantNameSnapshot = "路边摊",
                mealSlot = MealSlot.LUNCH,
                itemNames = listOf("散称小食"),
                paidPriceCents = 5000L,
                sentiment = MealSentiment.GOOD,
                eatenAtEpochMillis = now,
            ),
            TestFixtures.mealRecord(
                id = "r-1",
                merchantId = "m-1",
                mealSlot = MealSlot.LUNCH,
                itemNames = listOf("米饭"),
                paidPriceCents = 1000L,
                sentiment = MealSentiment.GOOD,
                eatenAtEpochMillis = now,
            ),
        )

        val snapshot = calculator.compute(records) { null }

        assertThat(snapshot.globalAverageCents).isEqualTo(1000L)
        assertThat(snapshot.favoriteItems.map { it.name }).doesNotContain("散称小食")
        assertThat(snapshot.favoriteItems.map { it.name }).contains("米饭")
        assertThat(snapshot.favoriteMerchants.map { it.merchantId }).containsExactly("m-1")
        assertThat(snapshot.avoidItemsByMerchant).isEmpty()
    }
}
