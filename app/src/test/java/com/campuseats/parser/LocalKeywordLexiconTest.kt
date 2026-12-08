package com.campuseats.parser

import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 三类词表的「自定义新增 + 内置词停用」行为（纯 Kotlin，无 Android 依赖）。
 */
class LocalKeywordLexiconTest {

    private val parser = GroupBuyL1Parser()
    private val clock = FakeClock(1_760_000_000_000L)

    @Test
    fun defaultRules_exposeEveryBuiltInKeyword() {
        LocalKeywordCategory.entries.forEach { category ->
            assertThat(GroupBuyKeywords.effectiveKeywords(category))
                .isEqualTo(GroupBuyKeywords.builtInKeywords(category))
        }
    }

    @Test
    fun disabledBuiltInOpenKeyword_stopsTriggeringCapture() {
        val rules = LocalCaptureRules(disabledBuiltInOpen = listOf("开团"))

        assertThat(GroupBuyKeywords.hasOpenAction("明天 11:40 开团", rules)).isFalse()
        assertThat(parser.parse("明天 11:40 开团", clock, rules).action).isEqualTo(CaptureAction.NEUTRAL)
        // 其他内置开团词不受影响
        assertThat(GroupBuyKeywords.hasOpenAction("明天 11:40 接龙", rules)).isTrue()
    }

    @Test
    fun disabledBuiltInStopKeyword_noLongerClosesExistingActivity() {
        val rules = LocalCaptureRules(disabledBuiltInStop = listOf("截单"))

        assertThat(GroupBuyKeywords.hasStopAction("以上接龙都有，现在截单", rules)).isFalse()
        assertThat(parser.parse("以上接龙都有，现在截单", clock, rules).action)
            .isNotEqualTo(CaptureAction.STOP_CLOSED)
    }

    @Test
    fun disabledBuiltInNoiseKeyword_leavesMessageToNormalRules() {
        val rules = LocalCaptureRules(disabledBuiltInNoise = listOf("[转账]", "已收款"))

        assertThat(parser.parse("[转账] 已收款", clock).isNoise).isTrue()
        assertThat(GroupBuyKeywords.isNoise("[转账] 已收款", rules)).isFalse()
    }

    @Test
    fun customStopKeyword_closesExistingActivity() {
        val rules = LocalCaptureRules(extraStopKeywords = listOf("关团"))

        assertThat(GroupBuyKeywords.hasStopAction("今晚先关团了", rules)).isTrue()
        assertThat(parser.parse("今晚先关团了", clock, rules).action).isEqualTo(CaptureAction.STOP_CLOSED)
    }

    @Test
    fun emptyOpenLexicon_neverCrashesAndNeverOpens() {
        val rules = LocalCaptureRules(
            disabledBuiltInOpen = GroupBuyKeywords.builtInOpenActions,
            extraOpenKeywords = emptyList(),
        )

        assertThat(GroupBuyKeywords.effectiveKeywords(LocalKeywordCategory.OPEN, rules)).isEmpty()
        assertThat(GroupBuyKeywords.hasOpenAction("明天 11:40 开团", rules)).isFalse()

        val result = parser.parse("明天 11:40 开团", clock, rules)
        assertThat(result.action).isEqualTo(CaptureAction.NEUTRAL)
        assertThat(result.isNoise).isFalse()
    }

    @Test
    fun restoringBuiltInKeywords_bringsBackDefaultBehaviour() {
        val disabled = LocalCaptureRules(
            disabledBuiltInOpen = listOf("开团"),
            extraOpenKeywords = listOf("出炉"),
            extraStopKeywords = listOf("关团"),
            extraIgnoreKeywords = listOf("广告"),
        )

        // 「恢复全部默认」在偏好层等价于回到 DEFAULT：自定义词与停用记录一起清空。
        assertThat(GroupBuyKeywords.effectiveKeywords(LocalKeywordCategory.OPEN, LocalCaptureRules.DEFAULT))
            .isEqualTo(GroupBuyKeywords.builtInOpenActions)
        assertThat(GroupBuyKeywords.hasOpenAction("开团", disabled)).isFalse()
        assertThat(GroupBuyKeywords.effectiveKeywords(LocalKeywordCategory.STOP, LocalCaptureRules.DEFAULT))
            .doesNotContain("关团")
        assertThat(GroupBuyKeywords.isNoise("广告位招租", LocalCaptureRules.DEFAULT)).isFalse()
    }

    @Test
    fun customWordMatchingDisabledBuiltIn_stillWorks() {
        val rules = LocalCaptureRules(
            disabledBuiltInOpen = listOf("开团"),
            extraOpenKeywords = listOf("开团"),
        )

        assertThat(GroupBuyKeywords.effectiveKeywords(LocalKeywordCategory.OPEN, rules)).contains("开团")
        assertThat(GroupBuyKeywords.hasOpenAction("明天 11:40 开团", rules)).isTrue()
    }

    @Test
    fun customWords_areTrimmedDedupedAndBlankFree() {
        val rules = LocalCaptureRules(
            extraOpenKeywords = listOf("  出炉 ", "", "出炉", "补货"),
        )

        val merged = GroupBuyKeywords.effectiveKeywords(LocalKeywordCategory.OPEN, rules)
        assertThat(merged).containsAtLeast("出炉", "补货")
        assertThat(merged.size).isEqualTo(merged.toSet().size)
        assertThat(merged).doesNotContain("")
    }
}
