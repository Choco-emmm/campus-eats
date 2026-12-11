package com.campuseats.parser

import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 全局词表（出厂种子可增删改）行为：删除词即从全局词表去掉，无独立「停用内置」层。
 */
class LocalKeywordLexiconTest {

    private val parser = GroupBuyL1Parser()
    private val clock = FakeClock(1_760_000_000_000L)

    private fun keywords(global: StoredKeywordList) = resolveKeywords(global, null)

    @Test
    fun seed_exposesEveryBuiltInKeyword() {
        val seed = StoredKeywordList.seed()
        LocalKeywordCategory.entries.forEach { category ->
            assertThat(seed.words(category)).isEqualTo(GroupBuyKeywords.builtInKeywords(category))
        }
    }

    @Test
    fun removedOpenKeyword_stopsTriggeringCapture() {
        val global = StoredKeywordList.seed().removeWord(LocalKeywordCategory.OPEN, "开团")

        assertThat(parser.parse("明天 11:40 开团", clock, keywords(global)).action)
            .isEqualTo(CaptureAction.NEUTRAL)
        // 其他内置开团词不受影响
        assertThat(parser.parse("明天 11:40 接龙", clock, keywords(global)).action)
            .isEqualTo(CaptureAction.OPEN)
    }

    @Test
    fun removedStopKeyword_noLongerClosesExistingActivity() {
        val global = StoredKeywordList.seed().removeWord(LocalKeywordCategory.STOP, "截单")

        assertThat(parser.parse("以上接龙都有，现在截单", clock, keywords(global)).action)
            .isNotEqualTo(CaptureAction.STOP_CLOSED)
    }

    @Test
    fun removedNoiseKeyword_leavesMessageToNormalRules() {
        val global = StoredKeywordList.seed().removeWord(LocalKeywordCategory.BLOCK, "[转账]")

        assertThat(parser.parse("[转账]", clock, keywords(global)).isNoise).isFalse()
    }

    @Test
    fun customStopKeyword_closesExistingActivity() {
        val global = StoredKeywordList.seed().addWord(LocalKeywordCategory.STOP, "关团")

        assertThat(parser.parse("今晚先关团了", clock, keywords(global)).action)
            .isEqualTo(CaptureAction.STOP_CLOSED)
    }

    @Test
    fun emptyOpenLexicon_neverCrashesAndNeverOpens() {
        val global = StoredKeywordList(open = emptyList(), stop = GroupBuyKeywords.builtInStopActions, block = GroupBuyKeywords.builtInNoiseActions)

        assertThat(global.words(LocalKeywordCategory.OPEN)).isEmpty()

        val result = parser.parse("明天 11:40 开团", clock, keywords(global))
        assertThat(result.action).isEqualTo(CaptureAction.NEUTRAL)
        assertThat(result.isNoise).isFalse()
    }

    @Test
    fun restoringSeed_bringsBackDefaultBehaviour() {
        val edited = StoredKeywordList(
            open = listOf("出炉"),
            stop = listOf("关团"),
            block = listOf("广告位"),
        )

        val restored = StoredKeywordList.seed()
        assertThat(restored.words(LocalKeywordCategory.OPEN)).isEqualTo(GroupBuyKeywords.builtInOpenActions)
        assertThat(restored.words(LocalKeywordCategory.STOP)).isEqualTo(GroupBuyKeywords.builtInStopActions)
        assertThat(GroupBuyKeywords.isNoise("本周菜单上新，欢迎预订")).isFalse()

        // 被编辑过的表仍只反映自己的词，恢复动作不静默回写群表。
        assertThat(edited.words(LocalKeywordCategory.OPEN)).contains("出炉")
    }

    @Test
    fun customWords_areTrimmedDedupedAndBlankFree() {
        val global = StoredKeywordList(
            open = listOf("  出炉 ", "", "出炉", "补货"),
            stop = emptyList(),
            block = emptyList(),
        )

        val merged = global.normalized().words(LocalKeywordCategory.OPEN)
        assertThat(merged).containsAtLeast("出炉", "补货")
        assertThat(merged.size).isEqualTo(merged.toSet().size)
        assertThat(merged).doesNotContain("")
    }
}
