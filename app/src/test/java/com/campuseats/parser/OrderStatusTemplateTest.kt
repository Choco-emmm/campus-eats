package com.campuseats.parser

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/**
 * 团购小程序订单状态模板识别（纯 Kotlin）：
 * 平台来源标识与订单确认短语同时命中才判定为订单回执；普通群聊 / 私聊不被本规则误杀。
 */
class OrderStatusTemplateTest {

    private val orderConfirmationPhrases = listOf(
        "下单成功", "订单已提交", "接龙成功", "支付成功", "已付款", "发货",
    )

    private val platformSourceKeys = listOf("群接龙", "快团团", "我要接龙")

    private val openGroupBuyCopies = listOf("快来接龙", "接龙开始了", "明天 11:40 开团")
    @Test
    fun orderStatusPhrases_fromPlatformSource_areRecognized() {
        for (phrase in orderConfirmationPhrases) {
            for (sourceKey in platformSourceKeys) {
                val matched = OrderStatusTemplate.isOrderStatusNotification(
                    sourceKey = sourceKey,
                    text = "$sourceKey: $phrase",
                )
                assertWithMessage("来源 %s + 短语 %s 应识别为订单状态通知", sourceKey, phrase)
                    .that(matched).isTrue()
            }
        }
    }

    @Test
    fun platformMarkerInBodyPrefix_isRecognizedEvenWithoutSourceKey() {
        for (phrase in orderConfirmationPhrases) {
            val matched = OrderStatusTemplate.isOrderStatusNotification(
                sourceKey = null,
                text = "快团团: $phrase",
            )
            assertThat(matched).isTrue()
        }
    }

    @Test
    fun openGroupBuyCopies_areNotTreatedAsOrderStatus() {
        for (copy in openGroupBuyCopies) {
            for (sourceKey in platformSourceKeys) {
                val matched = OrderStatusTemplate.isOrderStatusNotification(
                    sourceKey = sourceKey,
                    text = "$sourceKey: $copy",
                )
                assertWithMessage("开团文案 %s 不应被判定为订单状态通知", copy)
                    .that(matched).isFalse()
            }
        }
    }
    @Test
    fun plainChatOrderPhrase_isLeftToNormalRules() {
        val plainSources = listOf("甜品福利群", "妈", "闲聊群")
        for (sourceKey in plainSources) {
            val text = "我刚才下单成功了，大家别买"
            assertThat(OrderStatusTemplate.matchesOrderConfirmationBody(text)).isTrue()
            assertWithMessage("普通来源 %s 不应被订单模板规则命中", sourceKey)
                .that(OrderStatusTemplate.isOrderStatusNotification(sourceKey, text)).isFalse()
        }
    }

    @Test
    fun samePhrase_differsByPlatformSource() {
        val phrase = "下单成功"
        assertThat(OrderStatusTemplate.isOrderStatusNotification("群接龙", "群接龙: $phrase")).isTrue()
        assertThat(OrderStatusTemplate.isOrderStatusNotification("甜品福利群", "甜品福利群: $phrase")).isFalse()
    }

    @Test
    fun nonPlatformMiniProgramPhrase_isNotMatched() {
        assertThat(
            OrderStatusTemplate.isOrderStatusNotification("某买菜小程序", "某买菜小程序: 下单成功"),
        ).isFalse()
    }

    @Test
    fun blankText_isNotMatched() {
        assertThat(OrderStatusTemplate.isOrderStatusNotification("群接龙", null)).isFalse()
        assertThat(OrderStatusTemplate.isOrderStatusNotification(null, "")).isFalse()
    }
}