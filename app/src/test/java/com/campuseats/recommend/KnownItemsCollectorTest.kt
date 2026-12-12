package com.campuseats.recommend

import com.campuseats.core.DAY_MILLIS
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.storage.TrackedItem
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class KnownItemsCollectorTest {

    private val collector = KnownItemsCollector()
    private val now = TestFixtures.DEFAULT_NOW_EPOCH_MILLIS
    private val day = DAY_MILLIS

    private fun tracked(id: String, merchantId: String, itemName: String) = TrackedItem(
        id = id,
        merchantId = merchantId,
        itemName = itemName,
        tag = com.campuseats.storage.TrackedItemTag.WANT_TO_TRY,
        targetPriceNote = null,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun record(
        id: String,
        merchantId: String?,
        itemNames: List<String>,
        eatenAt: Long?,
        sentiment: MealSentiment?,
        excludeFromTasteProfile: Boolean = false,
    ) = MealRecord(
        id = id,
        merchantId = merchantId,
        channelEntryId = null,
        eatenAtEpochMillis = eatenAt,
        mealSlot = MealSlot.LUNCH,
        itemNames = itemNames,
        paidPriceCents = null,
        couponNote = null,
        sentiment = sentiment,
        reviewNote = null,
        photoPaths = emptyList(),
        excludeFromTasteProfile = excludeFromTasteProfile,
        merchantNameSnapshot = null,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    @Test
    fun emptyInputsReturnEmptyList() {
        assertThat(collector.collect(trackedItems = emptyList(), records = emptyList(), now = now))
            .isEmpty()
    }

    @Test
    fun includesTrackedLikedDislikedAndRecentNames() {
        val trackedItems = listOf(
            tracked("t-1", "m-1", "卤蛋"),
            tracked("t-2", "m-1", "辛拉面"),
        )
        val records = listOf(
            record("r-1", "m-1", listOf("招牌冒菜"), now - 2 * day, MealSentiment.GOOD),
            record("r-2", "m-1", listOf("冰粉"), now - 3 * day, MealSentiment.BAD),
            record("r-3", "m-2", listOf("老菜谱"), now - 30 * day, MealSentiment.GOOD),
            record("r-4", "m-2", listOf("随便吃吃"), now - 1 * day, MealSentiment.NEUTRAL),
        )

        val known = collector.collect(trackedItems, records, now)

        assertThat(known).containsExactly("卤蛋", "辛拉面", "招牌冒菜", "冰粉", "老菜谱", "随便吃吃")
    }

    @Test
    fun oldNeutralRecordIsExcludedButOldSentimentRecordIsKept() {
        val records = listOf(
            record("r-old-neutral", "m-1", listOf("过期清淡菜"), now - 30 * day, MealSentiment.NEUTRAL),
            record("r-old-good", "m-1", listOf("老好评菜"), now - 30 * day, MealSentiment.GOOD),
            record("r-old-bad", "m-2", listOf("老踩雷菜"), now - 20 * day, MealSentiment.BAD),
        )

        val known = collector.collect(emptyList(), records, now)

        assertThat(known).doesNotContain("过期清淡菜")
        assertThat(known).contains("老好评菜")
        assertThat(known).contains("老踩雷菜")
    }

    @Test
    fun deduplicatesByNormalizedWhitespace() {
        val records = listOf(
            record("r-1", "m-1", listOf("红烧排骨"), now - 1 * day, MealSentiment.GOOD),
            record("r-2", "m-1", listOf("红烧 排骨"), now - 2 * day, MealSentiment.GOOD),
            record("r-3", "m-1", listOf("红烧排骨 "), now - 3 * day, MealSentiment.BAD),
        )

        val known = collector.collect(emptyList(), records, now)

        assertThat(known).containsExactly("红烧排骨")
    }

    @Test
    fun recordsExcludedFromTasteProfileAreSkipped() {
        val records = listOf(
            record(
                "r-1", "m-1", listOf("隔离聚餐菜"), now - 1 * day, MealSentiment.GOOD,
                excludeFromTasteProfile = true,
            ),
            record("r-2", "m-1", listOf("正常菜"), now - 1 * day, MealSentiment.GOOD),
        )

        val known = collector.collect(emptyList(), records, now)

        assertThat(known).doesNotContain("隔离聚餐菜")
        assertThat(known).contains("正常菜")
    }

    @Test
    fun unassignedRecordItemsAreNotCollected() {
        val records = listOf(
            record("r-unbound", null, listOf("路边摊散称"), now - 1 * day, MealSentiment.GOOD),
            record("r-2", "m-1", listOf("正常菜"), now - 1 * day, MealSentiment.GOOD),
        )

        val known = collector.collect(emptyList(), records, now)

        assertThat(known).doesNotContain("路边摊散称")
        assertThat(known).contains("正常菜")
    }

    @Test
    fun normalizeRemovesAllWhitespace() {
        assertThat(normalizeItemName("  招牌 冒菜  ")).isEqualTo("招牌冒菜")
        assertThat(normalizeItemName("")).isEmpty()
    }
}
