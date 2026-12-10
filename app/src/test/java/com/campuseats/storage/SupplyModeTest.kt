package com.campuseats.storage

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * 供给形态五属性声明、固定顺序列表、池子归属、编码往返与未知编码失败断言（ADR-0015）。
 */
class SupplyModeTest {

    @Test
    fun all_keepsFixedOrderAndDisplayNames() {
        assertThat(SupplyMode.all.map { it.code })
            .containsExactly("DELIVERY", "CAMPUS_GROUP_MEAL", "ONLINE_BAKERY", "RETAIL_BRAND")
            .inOrder()
        assertThat(SupplyMode.all.map { it.displayName })
            .containsExactly("常驻外卖", "校园团餐", "线上团购", "零售品牌")
            .inOrder()
    }

    @Test
    fun attributes_matchDeclaredPoolsAndDefaults() {
        assertThat(SupplyMode.DELIVERY.feedsDailyRecommendation).isTrue()
        assertThat(SupplyMode.DELIVERY.feedsPurchaseAdvice).isFalse()
        assertThat(SupplyMode.DELIVERY.defaultActivityMode)
            .isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY)
        assertThat(SupplyMode.DELIVERY.supportsMealSlot).isFalse()
        assertThat(SupplyMode.DELIVERY.defaultFulfillmentLabel)
            .isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY.fulfillmentLabel)

        assertThat(SupplyMode.CAMPUS_GROUP_MEAL.feedsDailyRecommendation).isTrue()
        assertThat(SupplyMode.CAMPUS_GROUP_MEAL.feedsPurchaseAdvice).isFalse()
        assertThat(SupplyMode.CAMPUS_GROUP_MEAL.defaultActivityMode)
            .isEqualTo(GroupBuyActivityMode.CAMPUS_GROUP_MEAL)
        assertThat(SupplyMode.CAMPUS_GROUP_MEAL.supportsMealSlot).isTrue()
        assertThat(SupplyMode.CAMPUS_GROUP_MEAL.defaultFulfillmentLabel)
            .isEqualTo(GroupBuyActivityMode.CAMPUS_GROUP_MEAL.fulfillmentLabel)

        assertThat(SupplyMode.ONLINE_BAKERY.feedsDailyRecommendation).isFalse()
        assertThat(SupplyMode.ONLINE_BAKERY.feedsPurchaseAdvice).isTrue()
        assertThat(SupplyMode.ONLINE_BAKERY.defaultActivityMode)
            .isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY)
        assertThat(SupplyMode.ONLINE_BAKERY.supportsMealSlot).isFalse()
        assertThat(SupplyMode.ONLINE_BAKERY.defaultFulfillmentLabel)
            .isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY.fulfillmentLabel)

        assertThat(SupplyMode.RETAIL_BRAND.feedsDailyRecommendation).isFalse()
        assertThat(SupplyMode.RETAIL_BRAND.feedsPurchaseAdvice).isTrue()
        assertThat(SupplyMode.RETAIL_BRAND.defaultActivityMode)
            .isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY)
        assertThat(SupplyMode.RETAIL_BRAND.supportsMealSlot).isFalse()
        assertThat(SupplyMode.RETAIL_BRAND.defaultFulfillmentLabel)
            .isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY.fulfillmentLabel)
    }

    @Test
    fun pools_areDefinedOnlyOnMode() {
        assertThat(SupplyMode.all.filter { it.feedsDailyRecommendation }.map { it.code })
            .containsExactly("DELIVERY", "CAMPUS_GROUP_MEAL")
        assertThat(SupplyMode.all.filter { it.feedsPurchaseAdvice }.map { it.code })
            .containsExactly("ONLINE_BAKERY", "RETAIL_BRAND")
    }

    @Test
    fun persistedCodes_roundTripThroughFromCode() {
        SupplyMode.all.forEach { mode ->
            assertThat(SupplyMode.fromCode(mode.code)).isEqualTo(mode)
        }
    }

    @Test
    fun fromCode_unknownCode_failsWithoutFallback() {
        val thrown = assertThrows(IllegalArgumentException::class.java) {
            SupplyMode.fromCode("NOT_A_REAL_MODE")
        }
        assertThat(thrown.message).contains("NOT_A_REAL_MODE")
    }

    @Test
    fun fromSupplyMode_returnsDeclaredDefaultActivityMode() {
        assertThat(GroupBuyActivityMode.fromSupplyMode(SupplyMode.CAMPUS_GROUP_MEAL))
            .isEqualTo(GroupBuyActivityMode.CAMPUS_GROUP_MEAL)
        assertThat(GroupBuyActivityMode.fromSupplyMode(SupplyMode.DELIVERY))
            .isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY)
        assertThat(GroupBuyActivityMode.fromSupplyMode(SupplyMode.ONLINE_BAKERY))
            .isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY)
        assertThat(GroupBuyActivityMode.fromSupplyMode(SupplyMode.RETAIL_BRAND))
            .isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY)
    }
}
