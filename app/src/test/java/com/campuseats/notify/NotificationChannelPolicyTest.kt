package com.campuseats.notify

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 渠道匹配纯策略测试（Spec #18 验收标准 2 / 3 / 4）：
 * 动态 `message_channel_*` 前缀、`category == "msg"` 命中；`voip_*` 与通话类别绝对排除；
 * 微店运营渠道与订单物流关键词排除；折叠前缀识别；履约通知排除。
 */
class NotificationChannelPolicyTest {

    private val policy = NotificationChannelPolicy()

    private val whitelist = NotificationWhitelist(
        wechatGroupNames = listOf("甜品团", "面包群"),
        wecomServiceNames = listOf("面包商家D"),
        wechatServiceNoticeMiniPrograms = listOf("某买菜小程序"),
        weidianMerchantNames = listOf("面包商家B"),
        weidianPushChannelEnabled = false,
    )

    private fun snapshot(
        packageName: String = "com.tencent.mm",
        channelId: String? = "message_channel_1751631527047",
        category: String? = "msg",
        title: String? = "甜品团",
        text: String? = "甜品商家A：明天 11:40 开团下单",
        key: String = "0|com.tencent.mm|1|null|10001",
        tag: String? = null,
        id: Int = 1,
        postTimeMillis: Long = 1_760_000_000_000L,
    ) = NotificationSnapshot(
        packageName = packageName,
        channelId = channelId,
        category = category,
        title = title,
        text = text,
        key = key,
        tag = tag,
        id = id,
        postTimeMillis = postTimeMillis,
    )

    @Test
    fun wechat_messageChannelPrefix_isAcceptedForWhitelistedGroup() {
        val decision = policy.decide(snapshot(), whitelist)

        assertThat(decision).isInstanceOf(ChannelDecision.Accepted::class.java)
        val accepted = decision as ChannelDecision.Accepted
        assertThat(accepted.source).isEqualTo(NotifySource.WECHAT_GROUP)
        assertThat(accepted.matchedName).isEqualTo("甜品团")
    }

    @Test
    fun wechat_categoryMsgWithoutDynamicChannel_isAccepted() {
        val decision = policy.decide(
            snapshot(channelId = null, category = "msg", title = "面包群"),
            whitelist,
        )

        assertThat(decision).isInstanceOf(ChannelDecision.Accepted::class.java)
        assertThat((decision as ChannelDecision.Accepted).source).isEqualTo(NotifySource.WECHAT_GROUP)
    }

    @Test
    fun wechat_voipChannel_isRejectedAndMustNeverBeCleaned() {
        val decision = policy.decide(
            snapshot(
                channelId = "voip_norify_channel_silent1751631527047",
                category = "call",
                title = "通话邀请",
                text = "语音通话",
            ),
            whitelist,
        )

        assertThat(decision).isInstanceOf(ChannelDecision.Rejected::class.java)
        assertThat((decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.VOIP_CALL_CHANNEL)
    }

    @Test
    fun wechat_callCategory_isRejectedEvenIfChannelLooksLikeMessage() {
        val decision = policy.decide(
            snapshot(channelId = "message_channel_1751631527047", category = "call"),
            whitelist,
        )

        assertThat((decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.VOIP_CALL_CHANNEL)
    }

    @Test
    fun wechat_otherReminderChannel_isRejected() {
        val decision = policy.decide(
            snapshot(channelId = "reminder_channel_id", category = null),
            whitelist,
        )

        assertThat((decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.NOT_MESSAGE_CHANNEL)
    }

    @Test
    fun wechat_groupNotInWhitelist_isRejected() {
        val decision = policy.decide(snapshot(title = "未配置的闲聊群"), whitelist)

        assertThat((decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.NOT_WHITELISTED)
    }

    @Test
    fun wechat_serviceNotice_matchedMiniProgram_isAccepted() {
        val decision = policy.decide(
            snapshot(
                title = "服务通知",
                text = "某买菜小程序: 订单状态提醒",
            ),
            whitelist,
        )

        assertThat(decision).isInstanceOf(ChannelDecision.Accepted::class.java)
        val accepted = decision as ChannelDecision.Accepted
        assertThat(accepted.source).isEqualTo(NotifySource.WECHAT_SERVICE_NOTICE)
        assertThat(accepted.matchedName).isEqualTo("某买菜小程序")
    }

    @Test
    fun wechat_serviceNotice_unknownMiniProgram_isRejected() {
        val decision = policy.decide(
            snapshot(title = "服务通知", text = "别的小程序: 订单状态提醒"),
            whitelist,
        )

        assertThat((decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.NOT_WHITELISTED)
    }

    @Test
    fun wework_whitelistedService_isAccepted() {
        val decision = policy.decide(
            snapshot(
                packageName = "com.tencent.wework",
                channelId = "chat1",
                category = "msg",
                title = "面包商家D",
                text = "新品九折团正在开团中",
            ),
            whitelist,
        )

        assertThat(decision).isInstanceOf(ChannelDecision.Accepted::class.java)
        assertThat((decision as ChannelDecision.Accepted).source).isEqualTo(NotifySource.WECOM_SERVICE)
    }

    @Test
    fun weidian_subscriptionChannel_matchedMerchant_isAccepted() {
        val decision = policy.decide(
            snapshot(
                packageName = "com.koudai.weidian.buyer",
                channelId = "mipush|com.koudai.weidian.buyer|101688",
                category = null,
                title = "面包商家B",
                text = "面包商家B: 新品上架",
            ),
            whitelist,
        )

        assertThat(decision).isInstanceOf(ChannelDecision.Accepted::class.java)
        assertThat((decision as ChannelDecision.Accepted).source).isEqualTo(NotifySource.WEIDIAN)
    }

    @Test
    fun weidian_opsDefaultChannel_isRejected() {
        val decision = policy.decide(
            snapshot(
                packageName = "com.koudai.weidian.buyer",
                channelId = "mipush|com.koudai.weidian.buyer|default",
                title = "微店小游戏",
                text = "大包菜驾到！",
            ),
            whitelist,
        )

        assertThat((decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.WEIDIAN_OPS_MESSAGE)
    }

    @Test
    fun weidian_logisticsKeywords_areRejected() {
        val logistics = listOf(
            "面包商家B: 付款成功！你购买的面包",
            "面包商家B: 商品派送中(中通速递)",
            "面包商家B: 商品已签收！",
        )
        for (body in logistics) {
            val decision = policy.decide(
                snapshot(
                    packageName = "com.koudai.weidian.buyer",
                    channelId = "mipush|com.koudai.weidian.buyer|101688",
                    title = "面包商家B",
                    text = body,
                ),
                whitelist,
            )
            assertThat((decision as ChannelDecision.Rejected).reason)
                .isEqualTo(RejectReason.WEIDIAN_LOGISTICS)
        }
    }

    @Test
    fun weidian_pushChannel_isRejectedWhenDisabled_acceptedWhenEnabled() {
        val disabled = policy.decide(
            snapshot(
                packageName = "com.koudai.weidian.buyer",
                channelId = "channel_push",
                title = "面包商家B",
                text = "面包商家B: 新品上架",
            ),
            whitelist,
        )
        assertThat((disabled as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.NOT_MESSAGE_CHANNEL)

        val enabled = whitelist.copy(weidianPushChannelEnabled = true)
        val accepted = policy.decide(
            snapshot(
                packageName = "com.koudai.weidian.buyer",
                channelId = "channel_push",
                title = "面包商家B",
                text = "面包商家B: 新品上架",
            ),
            enabled,
        )
        assertThat(accepted).isInstanceOf(ChannelDecision.Accepted::class.java)
    }

    @Test
    fun fulfillmentDeliveryNotice_isRejected() {
        val decision = policy.decide(
            snapshot(title = "甜品团", text = "商家X: @所有人 到了"),
            whitelist,
        )

        assertThat((decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.FULFILLMENT_NOTICE)
    }

    @Test
    fun unknownPackage_isRejected() {
        val decision = policy.decide(snapshot(packageName = "com.some.other.app"), whitelist)

        assertThat((decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.UNKNOWN_PACKAGE)
    }

    @Test
    fun foldedPrefix_isRecognized() {
        assertThat(policy.isFolded(snapshot(text = "[3条]甜品商家A: 明天开团"))).isTrue()
        assertThat(policy.isFolded(snapshot(text = "甜品商家A: 明天开团"))).isFalse()
    }
}
