package com.campuseats.parser

import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GroupBuyL1ParserTest {

    private val parser = GroupBuyL1Parser()
    private val clock = FakeClock(1_760_000_000_000L) // 2025-10-09 周四 14:13 CST

    @Test
    fun openAction_withDateAndSpecificTime_flagsReadyForPromotionGate() {
        val result = parser.parse("面包商家B：明日下午团开啦 栗子泥奶酪球", clock)

        assertThat(result.action).isEqualTo(CaptureAction.OPEN)
        assertThat(result.explicitDate).isTrue()
        assertThat(result.specificTime).isFalse()
        assertThat(result.candidateMerchantName).isEqualTo("面包商家B")
        assertThat(result.isNoise).isFalse()
    }

    @Test
    fun stopAction_isClassifiedAsClosed() {
        val result = parser.parse("以上接龙都有，现在停接。明早有多余在群里通知", clock)

        assertThat(result.action).isEqualTo(CaptureAction.STOP_CLOSED)
    }

    @Test
    fun noiseMessagesAreFlaggedAndProduceNoSlots() {
        val noise = listOf(
            "[转账] 已收款",
            "\"xxx\"邀请\"yyy\"加入了群聊",
            "商家A: 付款成功！你购买的 [...] ",
            "商家B: 商品派送中(中通速递)",
        )
        for (text in noise) {
            val result = parser.parse(text, clock)
            assertThat(result.isNoise).isTrue()
            assertThat(result.slots).isEmpty()
        }
    }

    @Test
    fun extractsBracketedMerchantName() {
        val result = parser.parse("【甜品商家A】12月8日 双拼13.8元", clock)

        assertThat(result.candidateMerchantName).isEqualTo("甜品商家A")
    }

    @Test
    fun neutralChatWithoutActionStaysPendingLeadMaterial() {
        val result = parser.parse("老板明天活动还有吗", clock)

        assertThat(result.action).isEqualTo(CaptureAction.NEUTRAL)
        assertThat(result.isNoise).isFalse()
    }

    @Test
    fun emptyTextIsNoise() {
        assertThat(parser.parse("   ", clock).isNoise).isTrue()
    }

    @Test
    fun customOpenKeyword_isTreatedAsOpenAction() {
        val text = "面包商家B：明天 11:40 出炉"

        assertThat(parser.parse(text, clock).action).isEqualTo(CaptureAction.NEUTRAL)

        val global = StoredKeywordList.seed().addWord(LocalKeywordCategory.OPEN, "出炉")
        val keywords = resolveKeywords(global, null)
        val result = parser.parse(text, clock, keywords)
        assertThat(result.action).isEqualTo(CaptureAction.OPEN)
        assertThat(result.isNoise).isFalse()
        assertThat(result.matchedHit?.keyword).isEqualTo("出炉")
    }

    @Test
    fun customBlockKeyword_dropsMessageEvenWhenItCouldOpen() {
        val global = StoredKeywordList.seed().addWord(LocalKeywordCategory.BLOCK, "广告")
        val keywords = resolveKeywords(global, null)

        val result = parser.parse("甜品商家A：明天 11:40 开团 广告位招租", clock, keywords)

        assertThat(result.isNoise).isTrue()
        assertThat(result.action).isEqualTo(CaptureAction.NEUTRAL)
    }

    @Test
    fun builtInKeywordsStayAvailableAndReadOnly() {
        assertThat(GroupBuyKeywords.builtInOpenActions).contains("开团")
        assertThat(GroupBuyKeywords.builtInStopActions).contains("截单")
        assertThat(parser.parse("明天 11:40 开团", clock).action).isEqualTo(CaptureAction.OPEN)
    }
}
