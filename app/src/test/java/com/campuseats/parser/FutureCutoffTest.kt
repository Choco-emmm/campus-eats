package com.campuseats.parser

import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class FutureCutoffTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val dec14 = LocalDate.of(2026, 12, 14)

    private fun clockAt(hour: Int, minute: Int) =
        FakeClock(dec14.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli(), zone)

    @Test
    fun futureAbsoluteCutoff_isDetected() {
        val clock = clockAt(9, 24)
        val result = FutureCutoffDetector.detect("明天上午 10 点截团", clock)

        assertThat(result).isNotNull()
        assertThat(result!!.atEpochMillis).isGreaterThan(clock.nowEpochMillis())
        assertThat(FutureCutoffDetector.hasCutoffMoment("明天上午 10 点截团")).isTrue()
    }

    @Test
    fun pastAbsoluteCutoff_isNotFuture() {
        val clock = clockAt(9, 24)
        assertThat(FutureCutoffDetector.detect("今天 08:00 截团", clock)).isNull()
    }

    @Test
    fun cutoffPhraseWithoutTime_isNotMoment() {
        assertThat(FutureCutoffDetector.hasCutoffMoment("今晚 12 点截单啦，这期还要上车的宝子冲哈～"))
            .isTrue()
        assertThat(FutureCutoffDetector.hasCutoffMoment("已截团")).isFalse()
    }

    @Test
    fun pureFulfillmentNotice_isRecognized() {
        val clock = clockAt(12, 0)
        assertThat(FulfillmentNoticeDetector.isPureFulfillment("二饭马上到", clock)).isTrue()
        assertThat(FulfillmentNoticeDetector.isPureFulfillment("已存黄色美团外卖柜，尾号取餐", clock)).isTrue()
    }

    @Test
    fun openAnnouncementWithPickup_isNotFulfillment() {
        val clock = clockAt(12, 0)
        assertThat(FulfillmentNoticeDetector.isPureFulfillment("开始接龙，19:30 截单，20:00 三饭取餐", clock)).isFalse()
    }

    @Test
    fun priceOrMenu_isNotFulfillment() {
        val clock = clockAt(12, 0)
        assertThat(FulfillmentNoticeDetector.isPureFulfillment("手抓饼 12 元，今天出摊", clock)).isFalse()
    }
}
