package com.campuseats.notify

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 渠道匹配纯策略：目标应用默认监听（免白名单）、屏蔽来源优先拒绝、
 * `voip_*` / 通话类别、微店运营与物流、履约通知等噪声红线，以及折叠前缀清洗。
 */
class NotificationChannelPolicyTest {

    private val policy = NotificationChannelPolicy()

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
    fun wechat_messageChannel_isAcceptedWithoutWhitelist() {
        val decision = policy.decide(snapshot())

        assertThat(decision).isInstanceOf(ChannelDecision.Accepted::class.java)
        val accepted = decision as ChannelDecision.Accepted
        assertThat(accepted.source).isEqualTo(NotifySource.WECHAT_GROUP)
        assertThat(accepted.sourceKey).isEqualTo("甜品团")
    }

    @Test
    fun wechat_categoryMsgWithoutDynamicChannel_isAccepted() {
        val decision = policy.decide(snapshot(channelId = null, category = "msg", title = "面包群"))

        assertThat(decision).isInstanceOf(ChannelDecision.Accepted::class.java)
        assertThat((decision as ChannelDecision.Accepted).source).isEqualTo(NotifySource.WECHAT_GROUP)
    }

    @Test
    fun wechat_voipChannel_isRejected() {
        val decision = policy.decide(
            snapshot(
                channelId = "voip_norify_channel_silent1751631527047",
                category = "call",
                title = "通话邀请",
                text = "语音通话",
            )
        )

        assertThat(decision).isInstanceOf(ChannelDecision.Rejected::class.java)
        assertThat((decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.VOIP_CALL_CHANNEL)
    }

    @Test
    fun wechat_callCategory_isRejectedEvenIfChannelLooksLikeMessage() {
        val decision = policy.decide(snapshot(channelId = "message_channel_1751631527047", category = "call"))

        assertThat((decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.VOIP_CALL_CHANNEL)
    }

    @Test
    fun wechat_otherReminderChannel_isRejected() {
        val decision = policy.decide(snapshot(channelId = "reminder_channel_id", category = null))

        assertThat((decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.NOT_MESSAGE_CHANNEL)
    }

    @Test
    fun wechat_serviceNotice_keyIsMiniProgramName() {
        val decision = policy.decide(
            snapshot(title = "服务通知", text = "某买菜小程序: 订单状态提醒")
        )

        assertThat(decision).isInstanceOf(ChannelDecision.Accepted::class.java)
        val accepted = decision as ChannelDecision.Accepted
        assertThat(accepted.source).isEqualTo(NotifySource.WECHAT_SERVICE_NOTICE)
        assertThat(accepted.sourceKey).isEqualTo("某买菜小程序")
    }

    @Test
    fun ignoredSource_isRejectedBeforeCapture() {
        val decision = policy.decide(
            snapshot(title = "吵闹的闲聊群"),
            NotificationPolicy(ignoredSources = listOf(" 吵闹的闲聊群 ")),
        )

        assertThat((decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.IGNORED_SOURCE)
    }

    @Test
    fun wework_isAcceptedByDefault() {
        val decision = policy.decide(
            snapshot(
                packageName = "com.tencent.wework",
                channelId = "chat1",
                category = "msg",
                title = "面包商家D",
                text = "新品九折团正在开团中",
            )
        )

        assertThat(decision).isInstanceOf(ChannelDecision.Accepted::class.java)
        assertThat((decision as ChannelDecision.Accepted).source).isEqualTo(NotifySource.WECOM_SERVICE)
    }

    @Test
    fun weidian_subscriptionChannel_isAcceptedByDefault() {
        val decision = policy.decide(
            snapshot(
                packageName = "com.koudai.weidian.buyer",
                channelId = "mipush|com.koudai.weidian.buyer|101688",
                category = null,
                title = "面包商家B",
                text = "面包商家B: 新品上架",
            )
        )

        assertThat(decision).isInstanceOf(ChannelDecision.Accepted::class.java)
        val accepted = decision as ChannelDecision.Accepted
        assertThat(accepted.source).isEqualTo(NotifySource.WEIDIAN)
        assertThat(accepted.sourceKey).isEqualTo("面包商家B")
    }

    @Test
    fun weidian_opsDefaultChannel_isRejected() {
        val decision = policy.decide(
            snapshot(
                packageName = "com.koudai.weidian.buyer",
                channelId = "mipush|com.koudai.weidian.buyer|default",
                title = "微店小游戏",
                text = "大包菜驾到！",
            )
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
                )
            )
            assertThat((decision as ChannelDecision.Rejected).reason)
                .isEqualTo(RejectReason.WEIDIAN_LOGISTICS)
        }
    }

    @Test
    fun weidian_anyNonOpsChannel_isListened() {
        val decision = policy.decide(
            snapshot(
                packageName = "com.koudai.weidian.buyer",
                channelId = "channel_push",
                title = "面包商家B",
                text = "面包商家B: 新品上架",
            )
        )

        assertThat(decision).isInstanceOf(ChannelDecision.Accepted::class.java)
    }

    @Test
    fun fulfillmentDeliveryNotice_isRejected() {
        val decision = policy.decide(snapshot(title = "甜品团", text = "商家X: @所有人 到了"))

        assertThat((decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.FULFILLMENT_NOTICE)
    }

    @Test
    fun unknownPackage_isRejected() {
        val decision = policy.decide(snapshot(packageName = "com.some.other.app"))

        assertThat((decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.UNKNOWN_PACKAGE)
    }

    @Test
    fun foldedPrefix_isRecognizedAndStripped() {
        assertThat(policy.isFolded(snapshot(text = "[3条]甜品商家A: 明天开团"))).isTrue()
        assertThat(policy.isFolded(snapshot(text = "甜品商家A: 明天开团"))).isFalse()
        assertThat(policy.stripFoldedPrefix("[3条]甜品商家A: 明天开团")).isEqualTo("甜品商家A: 明天开团")
    }

    @Test
    fun groupBuyPlatformOrderStatusNotice_isRejected() {
        val cases = listOf(
            "群接龙: 下单成功",
            "快团团: 订单已提交",
            "群接龙: 接龙成功",
            "快团团: 支付成功",
            "群接龙: 已付款",
            "快团团: 发货",
        )
        for (body in cases) {
            val decision = policy.decide(snapshot(title = "服务通知", text = body))
            assertThat((decision as ChannelDecision.Rejected).reason)
                .isEqualTo(RejectReason.ORDER_STATUS_NOTICE)
        }
    }

    @Test
    fun openGroupBuyCopies_areStillAccepted() {
        val cases = listOf(
            snapshot(title = "甜品团", text = "甜品商家A：明天 11:40 快来接龙"),
            snapshot(title = "面包群", text = "接龙开始了，栗子泥奶酪球"),
            snapshot(title = "服务通知", text = "快团团: 快来接龙"),
        )
        for (snap in cases) {
            assertThat(policy.decide(snap)).isInstanceOf(ChannelDecision.Accepted::class.java)
        }
    }

    @Test
    fun plainChatOrderPhrase_isNotRejectedByOrderStatusRule() {
        val decision = policy.decide(
            snapshot(title = "闲聊群", text = "我刚才下单成功了，大家别买"),
        )
        assertThat(decision).isInstanceOf(ChannelDecision.Accepted::class.java)
    }

    @Test
    fun sameOrderPhrase_differsBySource() {
        val platform = policy.decide(snapshot(title = "服务通知", text = "群接龙: 下单成功"))
        assertThat((platform as ChannelDecision.Rejected).reason)
            .isEqualTo(RejectReason.ORDER_STATUS_NOTICE)

        val chat = policy.decide(snapshot(title = "闲聊群", text = "我刚才下单成功了"))
        assertThat(chat).isInstanceOf(ChannelDecision.Accepted::class.java)
    }
}
