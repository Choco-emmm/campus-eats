package com.campuseats.parser

import com.campuseats.testutil.FakeClock
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchSignalsTest {

    private val clock = FakeClock(1_760_000_000_000L)
    private val keywords = resolveKeywords(StoredKeywordList.seed(), null)

    @Test
    fun groupChatSignalRequiresAtAllMarker() {
        assertTrue(WatchSignals.hasGroupChatSignal("@所有人 今晚取餐", keywords))
        assertFalse(WatchSignals.hasGroupChatSignal("今天吃什么", keywords))
        assertFalse(WatchSignals.hasGroupChatSignal("好的收到", keywords))
    }

    // 通用词层已下线：活动 / 福利 / 详情 / 购买 / 排单不再构成群信号。
    @Test
    fun genericWords_noLongerSignalGroupChat() {
        assertFalse(WatchSignals.hasGroupChatSignal("今天有福利", keywords))
        assertFalse(WatchSignals.hasGroupChatSignal("今天有活动，详情看图", keywords))
        assertTrue(WatchSignals.hasGroupChatSignal("@所有人 今晚取餐", keywords))
    }

    @Test
    fun dmSignalOnlyCountsActionableCarriers() {
        assertTrue(WatchSignals.hasMerchantDmSignal("[小程序] 新品上架", clock, keywords))
        assertTrue(WatchSignals.hasMerchantDmSignal("看这里 https://x.cn/abc", clock, keywords))
        assertTrue(WatchSignals.hasMerchantDmSignal("[图片] 今日菜单", clock, keywords))
        assertTrue(WatchSignals.hasMerchantDmSignal("今晚八点取餐", clock, keywords))
        assertFalse(WatchSignals.hasMerchantDmSignal("可以的，好的亲", clock, keywords))
        assertFalse(WatchSignals.hasMerchantDmSignal("收到谢谢", clock, keywords))
    }

    @Test
    fun parserRelaxesActionOnlyForWatchSource() {
        val parser = GroupBuyL1Parser()
        val text = "@所有人 今晚八点取餐"
        assertTrue(parser.parse(text, clock, keywords).action == CaptureAction.NEUTRAL)
        assertTrue(
            parser.parse(text, clock, keywords, WatchSourceType.GROUP_CHAT).action ==
                CaptureAction.OPEN
        )
    }
}
