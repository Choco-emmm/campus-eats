package com.campuseats.storage

import com.campuseats.parser.WatchSourceType
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 绑定判定三态纯函数：归一化后精确相等；禁止 contains / 前缀模糊；重复登记归 Ambiguous。
 */
class BoundSourceMatcherTest {

    private fun source(
        id: String,
        merchantId: String,
        sourceName: String,
        enabled: Boolean = true,
    ) = WatchSource(
        id = id,
        merchantId = merchantId,
        sourceName = sourceName,
        sourceType = WatchSourceType.GROUP_CHAT,
        enabled = enabled,
        ignoredKeywords = emptyList(),
        pickupPointIds = emptyList(),
        lastPickupPointId = null,
        createdAtEpochMillis = 0L,
    )

    @Test
    fun commonDecorationsMatchWithoutResolvingDuplicateGroups() {
        val first = source("1", "m", "⭐午餐群⏰")
        val second = source("2", "n", "午餐群⭕")
        assertThat(BoundSourceMatcher.resolve("午餐群", listOf(first))).isEqualTo(BoundSourceMatch.Bound(first))
        assertThat(BoundSourceMatcher.resolve("午餐群", listOf(first, second)))
            .isInstanceOf(BoundSourceMatch.Ambiguous::class.java)
    }

    @Test
    fun wechatPlaceholdersMatchDecoratedNamesButNeverEmptyKeys() {
        val cake = source("1", "m", "豆丁🍰广工👩‍🍳群")
        val bread = source("2", "m", "广东）阿星的吃包群🥖")
        val sources = listOf(cake, bread, source("3", "m", "🍰"))
        assertThat(BoundSourceMatcher.resolve("豆丁[表情]广工[图片]群", sources)).isEqualTo(BoundSourceMatch.Bound(cake))
        assertThat(BoundSourceMatcher.resolve("广东）阿星的吃包群[表情]", sources)).isEqualTo(BoundSourceMatch.Bound(bread))
        assertThat(BoundSourceMatcher.resolve("[表情]❤️", sources)).isEqualTo(BoundSourceMatch.Unbound)
    }

    @Test
    fun exactMatch_afterCaseSpaceNormalization_resolvesToBound() {
        val sources = listOf(source("ws-1", "m-1", " 甜品商家A 团购 群 "))

        val result = BoundSourceMatcher.resolve("甜品商家A团购群", sources)

        assertThat(result).isInstanceOf(BoundSourceMatch.Bound::class.java)
        assertThat((result as BoundSourceMatch.Bound).source.merchantId).isEqualTo("m-1")
    }

    @Test
    fun containsOnlyMatch_isUnbound() {
        // 旧 match() 的 contains 语义不得进入自动路径：子串 / 前缀相似都不算绑定。
        val sources = listOf(source("ws-1", "m-1", "面包"))

        assertThat(BoundSourceMatcher.resolve("面包团", sources))
            .isInstanceOf(BoundSourceMatch.Unbound::class.java)
        assertThat(BoundSourceMatcher.resolve("面包A团购群", sources))
            .isInstanceOf(BoundSourceMatch.Unbound::class.java)
    }

    @Test
    fun sameKeyRegisteredTwice_isAmbiguous_andDoesNotPickFirst() {
        val sources = listOf(
            source("ws-1", "m-1", "午团群"),
            source("ws-2", "m-2", "午团 群"),
        )

        val result = BoundSourceMatcher.resolve("午团群", sources)

        assertThat(result).isInstanceOf(BoundSourceMatch.Ambiguous::class.java)
        assertThat((result as BoundSourceMatch.Ambiguous).sources).hasSize(2)
    }

    @Test
    fun twoGroupsBoundToSameMerchant_eachResolvesBoundIndependently() {
        val sources = listOf(
            source("ws-1", "m-1", "吐司群A"),
            source("ws-2", "m-1", "吐司群B"),
        )

        val first = BoundSourceMatcher.resolve("吐司群A", sources)
        val second = BoundSourceMatcher.resolve("吐司群B", sources)

        assertThat(first).isInstanceOf(BoundSourceMatch.Bound::class.java)
        assertThat(second).isInstanceOf(BoundSourceMatch.Bound::class.java)
        assertThat((first as BoundSourceMatch.Bound).source.id).isEqualTo("ws-1")
        assertThat((second as BoundSourceMatch.Bound).source.id).isEqualTo("ws-2")
    }

    @Test
    fun emptyGroupKey_isUnbound() {
        val sources = listOf(source("ws-1", "m-1", "午团群"))

        assertThat(BoundSourceMatcher.resolve("   ", sources))
            .isInstanceOf(BoundSourceMatch.Unbound::class.java)
    }
}
