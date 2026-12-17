package com.campuseats.storage

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 列表筛选 / 关键词匹配纯函数表驱动测试：覆盖商家名、别名、来源群名、活动摘要四种命中来源，
 * 形态 / 标签 / 关键词叠加关系，以及大小写与首尾空白归一。
 */
class ActivityListFilterTest {

    private val now = 1_760_000_000_000L

    private fun activity(
        id: String,
        merchantId: String = "m-1",
        activityMode: GroupBuyActivityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        summary: String = "双拼 13.8 元",
        tags: List<String> = emptyList(),
    ) = GroupBuyActivity(
        id = id,
        merchantId = merchantId,
        activityMode = activityMode,
        channelEntryId = null,
        openAtEpochMillis = now - 3_600_000L,
        cutoffAtEpochMillis = now + 3_600_000L,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = now + 1_800_000L,
        summary = summary,
        isClosed = false,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = true,
        tags = tags,
        bookingState = BookingState.UNKNOWN,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun searchable(
        activity: GroupBuyActivity,
        merchantName: String? = null,
        aliases: List<String> = emptyList(),
        sourceNames: List<String> = emptyList(),
    ) = ActivitySearchable(
        activity = activity,
        merchantName = merchantName,
        aliases = aliases,
        sourceNames = sourceNames,
    )

    @Test
    fun mealFilterCombinesWithTagsAndKeywordOnlyForCampus() {
        val items = (CampusMealSlot.entries + null).map { slot ->
            searchable(activity(slot?.name ?: "unknown", tags = listOf("双拼")).copy(mealSlot = slot))
        }
        val online = searchable(activity("online", activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY))
        val filter = ActivityListFilter(GroupBuyActivityMode.CAMPUS_GROUP_MEAL, "双拼", "13.8", TimelineMealFilter.BREAKFAST)
        assertThat(filter.apply(items).single().activity.id).isEqualTo("BREAKFAST")
        assertThat(filter.copy(meal = TimelineMealFilter.UNSPECIFIED).apply(items).single().activity.id).isEqualTo("unknown")
        assertThat(filter.copy(keyword = "无匹配").apply(items)).isEmpty()
        assertThat(filter.copy(tag = "其他").apply(items)).isEmpty()
        assertThat(ActivityListFilter(meal = TimelineMealFilter.DINNER).apply(items + online)).hasSize(5)
    }

    @Test
    fun keyword_hitsMerchantName_alias_sourceName_summary_allFourSources() {
        val byName = searchable(
            activity("a-name", summary = "与名字无关的摘要"),
            merchantName = "岭南甜品屋",
        )
        val byAlias = searchable(
            activity("a-alias", summary = "与别名无关的摘要"),
            merchantName = "岭南甜品屋",
            aliases = listOf("阿甜"),
        )
        val bySource = searchable(
            activity("a-source", summary = "与群名无关的摘要"),
            sourceNames = listOf("二饭面包接龙群"),
        )
        val bySummary = searchable(
            activity("a-summary", summary = "贝果 9.9 元 限周二"),
        )

        assertThat(ActivityListFilter(keyword = "岭南甜品屋").matches(byName)).isTrue()
        assertThat(ActivityListFilter(keyword = "阿甜").matches(byAlias)).isTrue()
        assertThat(ActivityListFilter(keyword = "二饭面包接龙群").matches(bySource)).isTrue()
        assertThat(ActivityListFilter(keyword = "贝果").matches(bySummary)).isTrue()
    }

    @Test
    fun keyword_isCaseInsensitiveAndTrimsSurroundingWhitespace() {
        val item = searchable(
            activity("a-1", summary = "全麦贝果套餐"),
            merchantName = "Sweet House",
        )

        assertThat(ActivityListFilter(keyword = "  SWEET  ").matches(item)).isTrue()
        assertThat(ActivityListFilter(keyword = "全麦 贝果").matches(item)).isFalse()
        assertThat(ActivityListFilter(keyword = "贝果").matches(item)).isTrue()
    }

    @Test
    fun keyword_missesActivityWhenNoSourceMatches() {
        val item = searchable(
            activity("a-1", summary = "贝果套餐"),
            merchantName = "岭南甜品屋",
            aliases = listOf("阿甜"),
            sourceNames = listOf("二饭面包接龙群"),
        )
        assertThat(ActivityListFilter(keyword = "寿司").matches(item)).isFalse()
    }

    @Test
    fun mode_tag_keyword_stack_noneClearsAnother() {
        val campusBread = searchable(
            activity(
                "a-1",
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                summary = "海盐面包",
                tags = listOf("面包"),
            ),
            merchantName = "校园馆",
        )
        val campusRice = searchable(
            activity(
                "a-2",
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                summary = "饭团双拼",
                tags = listOf("饭团"),
            ),
            merchantName = "校园馆",
        )
        val onlineBread = searchable(
            activity(
                "a-3",
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                summary = "海盐面包",
                tags = listOf("面包"),
            ),
            merchantName = "线上店",
        )
        val items = listOf(campusBread, campusRice, onlineBread)

        // 只选形态：两条校园团餐保留。
        assertThat(ActivityListFilter(mode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL).apply(items).map { it.activity.id })
            .containsExactly("a-1", "a-2")

        // 叠加标签：只剩面包那条。
        val modeAndTag = ActivityListFilter(
            mode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            tag = "面包",
        )
        assertThat(modeAndTag.apply(items).map { it.activity.id }).containsExactly("a-1")

        // 再叠加关键词：三条件同时命中才保留；关键词不回退形态 / 标签。
        val stacked = modeAndTag.copy(keyword = "海盐")
        assertThat(stacked.apply(items).map { it.activity.id }).containsExactly("a-1")

        // 关键词换成线上店：形态与标签未清，组合条件下无匹配。
        assertThat(stacked.copy(keyword = "线上店").apply(items)).isEmpty()
    }

    @Test
    fun emptyKeywordReturnsAll_separateFromPartition() {
        val items = listOf(
            searchable(activity("a-1", summary = "贝果")),
            searchable(activity("a-2", summary = "饭团")),
        )

        val blank = ActivityListFilter(keyword = "   ")
        assertThat(blank.apply(items).map { it.activity.id }).containsExactly("a-1", "a-2")

        // 清空关键词回到分区结果：形态 / 标签仍按既有条件生效，但关键词不参与过滤。
        val withMode = ActivityListFilter(mode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL, keyword = "")
        assertThat(withMode.apply(items).map { it.activity.id }).containsExactly("a-1", "a-2")
    }

    @Test
    fun tagMatchingNormalizesCaseAndWhitespace() {
        val item = searchable(
            activity("a-1", tags = listOf("  面包 ", "甜点")),
        )

        assertThat(ActivityListFilter(tag = "面包").matches(item)).isTrue()
        assertThat(ActivityListFilter(tag = " 甜点 ").matches(item)).isTrue()
        assertThat(ActivityListFilter(tag = "饭团").matches(item)).isFalse()
    }
}
