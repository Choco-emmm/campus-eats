package com.campuseats.ui.meal

import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealSlot
import com.campuseats.storage.TrackedItem
import com.campuseats.storage.TrackedItemTag
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** 品名快捷点选候选：关注单品在前、近 90 天历史在后，去重并截断到上限。 */
class MealSuggestionsTest {

    private val now = 1_760_000_000_000L
    private val dayMillis = 86_400_000L

    private fun tracked(id: String, name: String, tag: TrackedItemTag = TrackedItemTag.WANT_TO_TRY) =
        TrackedItem(
            id = id,
            merchantId = "m-1",
            itemName = name,
            tag = tag,
            targetPriceNote = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )

    private fun record(id: String, items: List<String>, eatenAt: Long?) =
        MealRecord(
            id = id,
            merchantId = "m-1",
            channelEntryId = null,
            eatenAtEpochMillis = eatenAt,
            mealSlot = MealSlot.LUNCH,
            itemNames = items,
            paidPriceCents = 1800,
            couponNote = null,
            sentiment = null,
            reviewNote = null,
            photoPaths = emptyList(),
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )

    @Test
    fun trackedItemsComeFirst_thenRecentHistory_deduplicated() {
        val suggestions = MealSuggestions.from(
            tracked = listOf(tracked("t-1", "招牌汉堡"), tracked("t-2", "柠檬水")),
            records = listOf(
                record("r-1", listOf("招牌汉堡", "炸鸡"), now - 10 * dayMillis),
                record("r-2", listOf("奶茶"), now - 30 * dayMillis),
            ),
            now = now,
        )

        assertThat(suggestions).containsExactly("招牌汉堡", "柠檬水", "炸鸡", "奶茶").inOrder()
    }

    @Test
    fun historyOlderThanNinetyDays_isExcluded() {
        val suggestions = MealSuggestions.from(
            tracked = emptyList(),
            records = listOf(
                record("r-1", listOf("近三月餐品"), now - 89 * dayMillis),
                record("r-2", listOf("过期餐品"), now - 91 * dayMillis),
            ),
            now = now,
        )

        assertThat(suggestions).containsExactly("近三月餐品")
    }

    @Test
    fun untimedHistory_isExcluded() {
        val suggestions = MealSuggestions.from(
            tracked = emptyList(),
            records = listOf(record("r-1", listOf("未记时间餐品"), eatenAt = null)),
            now = now,
        )

        assertThat(suggestions).isEmpty()
    }

    @Test
    fun blankNames_areDropped() {
        val suggestions = MealSuggestions.from(
            tracked = listOf(tracked("t-1", "  "), tracked("t-2", "可乐")),
            records = listOf(record("r-1", listOf("", "  "), now)),
            now = now,
        )

        assertThat(suggestions).containsExactly("可乐")
    }

    @Test
    fun cappedAtEight_droppingExtrasInOrder() {
        val suggestions = MealSuggestions.from(
            tracked = List(8) { tracked("t-$it", "关注$it") },
            records = listOf(record("r-1", List(4) { "历史$it" }, now)),
            now = now,
        )

        assertThat(suggestions).hasSize(MealSuggestions.MAX_SUGGESTIONS)
        assertThat(suggestions).containsExactly("关注0", "关注1", "关注2", "关注3", "关注4", "关注5", "关注6", "关注7")
    }
}
