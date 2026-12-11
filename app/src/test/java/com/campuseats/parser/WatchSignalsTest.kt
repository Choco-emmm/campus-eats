package com.campuseats.parser

import com.campuseats.testutil.FakeClock
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchSignalsTest {

    private val clock = FakeClock(1_760_000_000_000L)

    @Test
    fun groupChatSignalRequiresAtAllMarker() {
        assertTrue(WatchSignals.hasGroupChatSignal("@所有人 今晚取餐"))
        // 通用宽泛词（活动 / 福利 / 详情 / 购买 / 排单）不再作为群信号。
        assertFalse(WatchSignals.hasGroupChatSignal("今天有活动，详情看图"))
        assertFalse(WatchSignals.hasGroupChatSignal("今天吃什么"))
        assertFalse(WatchSignals.hasGroupChatSignal("好的收到"))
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
