package com.campuseats.parser

import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CountdownCutoffTest {

    private val parser = GroupBuyL1Parser()
    private val clock = FakeClock(1_760_000_000_000L)

    @Test
    fun countdownMinutes_capturedAsCutoffActionStillAccepting() {
        val result = parser.parse("Bobo：还有 10 分钟截单", clock)

        assertThat(result.action).isEqualTo(CaptureAction.COUNTDOWN_CUTOFF)
        assertThat(result.countdownCutoffMinutes).isEqualTo(10)
    }

    @Test
    fun countdownHour_convertedToMinutes() {
        val result = parser.parse("Bobo：倒计时 1 小时截单", clock)

        assertThat(result.action).isEqualTo(CaptureAction.COUNTDOWN_CUTOFF)
        assertThat(result.countdownCutoffMinutes).isEqualTo(60)
    }

    @Test
    fun bareSoonPhrase_marksZeroMinuteCountdown() {
        val result = parser.parse("Bobo：即将截单", clock)

        assertThat(result.action).isEqualTo(CaptureAction.COUNTDOWN_CUTOFF)
        assertThat(result.countdownCutoffMinutes).isEqualTo(0)
    }

    @Test
    fun plainStopPhraseStillClassifiedAsClosed() {
        val result = parser.parse("Bobo：现在停接", clock)

        assertThat(result.action).isEqualTo(CaptureAction.STOP_CLOSED)
        assertThat(result.countdownCutoffMinutes).isNull()
    }

    @Test
    fun openActionUnaffectedByCountdownRules() {
        val result = parser.parse("Bobo：明天 11:40 开团下单", clock)

        assertThat(result.action).isEqualTo(CaptureAction.OPEN)
        assertThat(result.countdownCutoffMinutes).isNull()
    }
}
