package com.campuseats.parser

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 正文证据抽取与意图分类：开团词只是证据之一，裸词 / @ / 卡片 / 链接 / 提问归弱信号。
 * 通用宽泛词（活动 / 福利 / 详情等）已下线，不再作为弱信号来源。
 */
class OpenIntentClassifierTest {

    private val keywords = resolveKeywords(StoredKeywordList.seed(), null)

    private fun examine(text: String, slots: List<ParsedSlot> = emptyList()) =
        OpenIntentClassifier.examine(
            text = text,
            keywords = keywords,
            slots = slots,
            explicitDate = slots.any { it.hasExplicitDate },
            specificTime = slots.any { it.hasSpecificTime },
        )

    @Test
    fun openKeywordWithDateAndTime_isConfirmedOpen() {
        val slot = ParsedSlot(
            dateEpochDay = 20_000L,
            openMinuteOfDay = 11 * 60 + 30,
            bucket = TimeBucket.NOON,
            hasExplicitDate = true,
            hasSpecificTime = true,
        )
        val evidence = examine("甜品商家A：明天 11:30 开团", listOf(slot))

        assertThat(evidence.openKeywordHit?.keyword).isEqualTo("开团")
        assertThat(evidence.explicitDate).isTrue()
        assertThat(evidence.specificTime).isTrue()
        assertThat(evidence.mealBucket).isTrue()
        assertThat(OpenIntentClassifier.classify(evidence)).isEqualTo(OpenIntent.CONFIRMED_OPEN)
        assertThat(evidence.describe()).isNotEmpty()
    }

    @Test
    fun standaloneAtAll_isWeakSignalWithoutOpenKeyword() {
        val evidence = examine("@所有人 看看群里消息")

        assertThat(evidence.atAll).isTrue()
        assertThat(evidence.openKeywordHit).isNull()
        assertThat(OpenIntentClassifier.classify(evidence)).isEqualTo(OpenIntent.WEAK_SIGNAL)
    }

    @Test
    fun genericCardMarker_isWeakSignal() {
        val evidence = examine("[小程序] 本店精选55件口碑好物，快来进店选购吧！")

        assertThat(evidence.cardOrLink).isTrue()
        assertThat(OpenIntentClassifier.classify(evidence)).isEqualTo(OpenIntent.WEAK_SIGNAL)
    }

    @Test
    fun pureLink_isWeakSignal() {
        val evidence = examine("https://example.com/group/123")

        assertThat(evidence.cardOrLink).isTrue()
        assertThat(OpenIntentClassifier.classify(evidence)).isEqualTo(OpenIntent.WEAK_SIGNAL)
    }

    // 通用宽泛词不再构成弱信号：无任何有效旁证时归 NEUTRAL。
    @Test
    fun broadGenericWord_isNeutralWithoutOpenKeyword() {
        val evidence = examine("今天有活动，欢迎看看")

        assertThat(evidence.openKeywordHit).isNull()
        assertThat(OpenIntentClassifier.classify(evidence)).isEqualTo(OpenIntent.NEUTRAL)
    }

    @Test
    fun groupMemberQuestion_isWeakEvenWithOpenWord() {
        val evidence = examine("请问明天还有团吗？")

        assertThat(evidence.question).isTrue()
        assertThat(OpenIntentClassifier.classify(evidence)).isEqualTo(OpenIntent.WEAK_SIGNAL)
    }

    @Test
    fun plainSmallTalk_isNeutral() {
        val evidence = examine("可以的，好的亲")

        assertThat(OpenIntentClassifier.classify(evidence)).isEqualTo(OpenIntent.NEUTRAL)
    }

    @Test
    fun priceOrMenuSnippet_countsAsCorroboratingEvidence() {
        val evidence = examine("栗子泥奶酪球 13.8 元 菜单如下")

        assertThat(evidence.priceOrMenu).isTrue()
        assertThat(evidence.describe()).contains("价格/菜单片段")
    }
}
