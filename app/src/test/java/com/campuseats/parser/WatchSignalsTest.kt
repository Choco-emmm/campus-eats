package com.campuseats.parser

import com.campuseats.testutil.FakeClock
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchSignalsTest {

    private val clock = FakeClock(1_760_000_000_000L)

    @Test
    fun groupChatSignalRequiresAtAllOrWatchKeyword() {
        assertTrue(WatchSignals.hasGroupChatSignal("@所有人 今晚取餐", LocalCaptureRules.DEFAULT))
        assertTrue(WatchSignals.hasGroupChatSignal("今天有福利", LocalCaptureRules.DEFAULT))
        assertFalse(WatchSignals.hasGroupChatSignal("今天吃什么", LocalCaptureRules.DEFAULT))
        assertFalse(WatchSignals.hasGroupChatSignal("好的收到", LocalCaptureRules.DEFAULT))
    }

    @Test
    fun genericWatchWordsCanBeTurnedOff() {
        val rules = LocalCaptureRules(watchIncludesGenericKeywords = false)
        assertFalse(WatchSignals.hasGroupChatSignal("今天有福利", rules))
        assertTrue(WatchSignals.hasGroupChatSignal("@所有人 今晚取餐", rules))
    }

    @Test
    fun dmSignalOnlyCountsActionableCarriers() {
        assertTrue(WatchSignals.hasMerchantDmSignal("[小程序] 新品上架", clock, LocalCaptureRules.DEFAULT))
        assertTrue(WatchSignals.hasMerchantDmSignal("看这里 https://x.cn/abc", clock, LocalCaptureRules.DEFAULT))
        assertTrue(WatchSignals.hasMerchantDmSignal("[图片] 今日菜单", clock, LocalCaptureRules.DEFAULT))
        assertTrue(WatchSignals.hasMerchantDmSignal("今晚八点取餐", clock, LocalCaptureRules.DEFAULT))
        assertFalse(WatchSignals.hasMerchantDmSignal("可以的，好的亲", clock, LocalCaptureRules.DEFAULT))
        assertFalse(WatchSignals.hasMerchantDmSignal("收到谢谢", clock, LocalCaptureRules.DEFAULT))
    }

    @Test
    fun parserRelaxesActionOnlyForWatchSource() {
        val parser = GroupBuyL1Parser()
        val text = "@所有人 今晚八点取餐"
        assertTrue(parser.parse(text, clock).action == CaptureAction.NEUTRAL)
        assertTrue(
            parser.parse(text, clock, LocalCaptureRules.DEFAULT, WatchSourceType.GROUP_CHAT).action ==
                CaptureAction.OPEN
        )
    }
}
