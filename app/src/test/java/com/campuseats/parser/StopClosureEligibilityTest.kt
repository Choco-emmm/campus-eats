package com.campuseats.parser

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 停接联动资格判定：只有不含开团词 / 价格商品 / 开团取餐时间结构 / 时间字段标签的纯状态短句
 * 才进入来源级停接管线；开团结构消息不被全局停接词劫持。
 */
class StopClosureEligibilityTest {

    private fun evidence(
        openKeywordHit: KeywordHit? = null,
        priceOrMenu: Boolean = false,
    ) = OpenEvidence(
        openKeywordHit = openKeywordHit,
        priceOrMenu = priceOrMenu,
    )

    private val groupOpenHit = KeywordHit("补单", KeywordOrigin.GROUP, LocalKeywordCategory.OPEN)

    @Test
    fun pureStatusPhrases_areEligibleForClosure() {
        assertThat(StopClosureEligibility.isPureStatusStop("今日已停接", evidence(), emptyList())).isTrue()
        assertThat(StopClosureEligibility.isPureStatusStop("报满了", evidence(), emptyList())).isTrue()
        assertThat(StopClosureEligibility.isPureStatusStop("截团了", evidence(), emptyList())).isTrue()
    }

    @Test
    fun openKeywordMessage_isNotPureStatus() {
        assertThat(
            StopClosureEligibility.isPureStatusStop("甜品商家A：今天开团，现在停接", evidence(openKeywordHit = groupOpenHit), emptyList()),
        ).isFalse()
    }

    @Test
    fun priceOrMenuMessage_isNotPureStatus() {
        assertThat(
            StopClosureEligibility.isPureStatusStop("甜品商家A：双拼 13.8 元，现在停接", evidence(priceOrMenu = true), emptyList()),
        ).isFalse()
    }

    @Test
    fun openOrPickupTimeSlot_isNotPureStatus() {
        val openSlot = ParsedSlot(dateEpochDay = 20_000L, openMinuteOfDay = 11 * 60, bucket = TimeBucket.NOON)
        val pickupSlot = ParsedSlot(dateEpochDay = 20_000L, pickupMinuteOfDay = 11 * 60, bucket = TimeBucket.NOON)

        assertThat(StopClosureEligibility.isPureStatusStop("今天开团", evidence(), listOf(openSlot))).isFalse()
        assertThat(StopClosureEligibility.isPureStatusStop("今天取餐", evidence(), listOf(pickupSlot))).isFalse()
    }

    @Test
    fun cutoffFieldLabel_isNotPureStatus() {
        assertThat(
            StopClosureEligibility.isPureStatusStop("甜品商家A：截单时间：明天 18:00，现在停接", evidence(), emptyList()),
        ).isFalse()
    }

    @Test
    fun cutoffMinuteOnlySlot_stillPureStatus() {
        // 只有截单时刻、无开团 / 取餐时间与字段标签，仍留在停接管线按唯一归场判定。
        val cutoffSlot = ParsedSlot(dateEpochDay = 20_000L, cutoffMinuteOfDay = 18 * 60, bucket = TimeBucket.NOON)
        assertThat(StopClosureEligibility.isPureStatusStop("现在停接", evidence(), listOf(cutoffSlot))).isTrue()
    }
}
