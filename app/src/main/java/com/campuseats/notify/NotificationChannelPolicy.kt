package com.campuseats.notify

import com.campuseats.parser.OrderStatusKeywords

/**
 * 渠道拒绝原因（Spec #18）。每条都对应一条「绝不清通知」红线。
 */
enum class RejectReason {
    /** 非已收录的监听平台。 */
    UNKNOWN_PACKAGE,

    /** `voip_*` 音视频通话通道 / `call` 类别：绝对忽略且禁清。 */
    VOIP_CALL_CHANNEL,

    /** 不属于可监听的消息渠道（如微信其他通知渠道、微店未开启的推送渠道）。 */
    NOT_MESSAGE_CHANNEL,

    /** 会话 / 小程序 / 商家名不在用户白名单内。 */
    NOT_WHITELISTED,

    /** 微店平台运营消息渠道（`mipush|...|default`）。 */
    WEIDIAN_OPS_MESSAGE,

    /** 微店订单 / 物流状态消息（付款成功 / 派送中 / 已签收等）。 */
    WEIDIAN_LOGISTICS,

    /** 履约送达通知（到了 / 取餐了 / 已送达），非新开团。 */
    FULFILLMENT_NOTICE,
}

/**
 * 渠道匹配结果：[ChannelDecision.Accepted] 表示来源、渠道与会话均命中白名单，
 * 可进入解析入库管线；[ChannelDecision.Rejected] 表示按红线忽略，绝不清理。
 */
sealed interface ChannelDecision {
    data class Accepted(
        val source: NotifySource,
        /** 白名单命中的名称（群名 / 客服名 / 小程序名 / 商家名），同时作为单群强制清理折叠的键。 */
        val matchedName: String,
        val channelTarget: String? = null,
    ) : ChannelDecision

    data class Rejected(val reason: RejectReason) : ChannelDecision
}

/**
 * 渠道匹配纯策略（Spec #18 验收标准 2 / 3 / 4）。
 *
 * 全部规则集中在本对象，零 Android 依赖、可在 JVM 直接测试：
 * - 微信按动态前缀 `message_channel_*` 或 `category == "msg"` 命中，`voip_*` / `call` 绝对排除；
 * - 微店默认排除运营渠道与订单 / 物流关键词，推送消息渠道需显式开启；
 * - 履约通知、非白名单会话不落线索；
 * - `[N条]` 多条折叠前缀识别供防误清红线使用。
 */
class NotificationChannelPolicy {

    /** 识别微信折叠通知前缀，如 `[3条]张三: ...`。 */
    private val foldedPrefix = Regex("""^\s*\[\s*\d+\s*条\]""")

    fun decide(snapshot: NotificationSnapshot, whitelist: NotificationWhitelist): ChannelDecision {
        return when (snapshot.packageName) {
            WECHAT_PACKAGE -> decideWechat(snapshot, whitelist)
            WEWORK_PACKAGE -> decideWecom(snapshot, whitelist)
            WEIDIAN_PACKAGE -> decideWeidian(snapshot, whitelist)
            else -> ChannelDecision.Rejected(RejectReason.UNKNOWN_PACKAGE)
        }
    }

    /** 是否为微信 `[N条]` 多条折叠通知（默认只抓不清，除非该群显式开启强制清理）。 */
    fun isFolded(snapshot: NotificationSnapshot): Boolean =
        foldedPrefix.containsMatchIn(snapshot.text ?: "")

    /** 剥离正文开头的 `[N条]` 折叠前缀，避免前缀污染候选商家名提取。 */
    fun stripFoldedPrefix(text: String): String =
        foldedPrefix.replaceFirst(text.trim(), "").trim()

    /** 是否为履约送达通知（防误清红线之一）。 */
    fun isFulfillment(snapshot: NotificationSnapshot): Boolean =
        FULFILLMENT_KEYWORDS.any { snapshot.displayText.contains(it) }

    private fun decideWechat(
        snapshot: NotificationSnapshot,
        whitelist: NotificationWhitelist,
    ): ChannelDecision {
        val channelId = snapshot.channelId.orEmpty()
        val category = snapshot.category.orEmpty()
        if (channelId.startsWith("voip_") ||
            category.equals("call", ignoreCase = true) ||
            category.equals("voip", ignoreCase = true)
        ) {
            return ChannelDecision.Rejected(RejectReason.VOIP_CALL_CHANNEL)
        }

        val isMessageChannel = channelId.startsWith("message_channel_") ||
            category.equals("msg", ignoreCase = true)
        if (!isMessageChannel) {
            return ChannelDecision.Rejected(RejectReason.NOT_MESSAGE_CHANNEL)
        }

        val title = snapshot.title?.trim().orEmpty()
        if (title == WECHAT_SERVICE_NOTICE_TITLE) {
            val miniProgram = prefixName(snapshot.text)
            val matched = match(miniProgram, whitelist.wechatServiceNoticeMiniPrograms)
                ?: return ChannelDecision.Rejected(RejectReason.NOT_WHITELISTED)
            return ChannelDecision.Accepted(NotifySource.WECHAT_SERVICE_NOTICE, matched)
        }

        val matched = match(title, whitelist.wechatGroupNames)
            ?: return ChannelDecision.Rejected(RejectReason.NOT_WHITELISTED)
        if (isFulfillment(snapshot)) {
            return ChannelDecision.Rejected(RejectReason.FULFILLMENT_NOTICE)
        }
        return ChannelDecision.Accepted(NotifySource.WECHAT_GROUP, matched)
    }

    private fun decideWecom(
        snapshot: NotificationSnapshot,
        whitelist: NotificationWhitelist,
    ): ChannelDecision {
        val matched = match(snapshot.title, whitelist.wecomServiceNames)
            ?: return ChannelDecision.Rejected(RejectReason.NOT_WHITELISTED)
        if (isFulfillment(snapshot)) {
            return ChannelDecision.Rejected(RejectReason.FULFILLMENT_NOTICE)
        }
        return ChannelDecision.Accepted(NotifySource.WECOM_SERVICE, matched)
    }

    private fun decideWeidian(
        snapshot: NotificationSnapshot,
        whitelist: NotificationWhitelist,
    ): ChannelDecision {
        val channelId = snapshot.channelId.orEmpty()
        if (channelId.endsWith("|default")) {
            return ChannelDecision.Rejected(RejectReason.WEIDIAN_OPS_MESSAGE)
        }
        if (channelId == WEIDIAN_PUSH_CHANNEL && !whitelist.weidianPushChannelEnabled) {
            return ChannelDecision.Rejected(RejectReason.NOT_MESSAGE_CHANNEL)
        }
        if (LOGISTICS_KEYWORDS.any { snapshot.displayText.contains(it) }) {
            return ChannelDecision.Rejected(RejectReason.WEIDIAN_LOGISTICS)
        }

        val candidate = prefixName(snapshot.text) ?: snapshot.title?.trim().orEmpty()
        val matched = match(candidate, whitelist.weidianMerchantNames)
            ?: match(snapshot.title, whitelist.weidianMerchantNames)
            ?: return ChannelDecision.Rejected(RejectReason.NOT_WHITELISTED)
        return ChannelDecision.Accepted(NotifySource.WEIDIAN, matched)
    }

    /** 取 `<名称>: <正文>` 冒号前的名称段；无冒号时返回 null。 */
    private fun prefixName(text: String?): String? {
        val raw = text?.trim().orEmpty()
        val idx = raw.indexOfFirst { it == ':' || it == '：' }
        return if (idx > 0) raw.substring(0, idx).trim().ifBlank { null } else null
    }

    private fun match(candidate: String?, whitelist: List<String>): String? {
        val normalizedCandidate = normalize(candidate)
        if (normalizedCandidate.isEmpty()) return null
        return whitelist.firstOrNull { normalize(it) == normalizedCandidate }
    }

    private fun normalize(raw: String?): String =
        raw?.trim()?.lowercase()?.replace(Regex("\\s+"), "").orEmpty()

    companion object {
        const val WECHAT_PACKAGE = "com.tencent.mm"
        const val WEWORK_PACKAGE = "com.tencent.wework"
        const val WEIDIAN_PACKAGE = "com.koudai.weidian.buyer"

        private const val WECHAT_SERVICE_NOTICE_TITLE = "服务通知"
        private const val WEIDIAN_PUSH_CHANNEL = "channel_push"

        /** 履约送达关键词（与 L1 噪声过滤共用 [OrderStatusKeywords.FULFILLMENT] 单一来源）。 */
        private val FULFILLMENT_KEYWORDS = OrderStatusKeywords.FULFILLMENT

        /** 微店订单 / 物流状态关键词（共用 [OrderStatusKeywords.LOGISTICS] 单一来源）。 */
        private val LOGISTICS_KEYWORDS = OrderStatusKeywords.LOGISTICS
    }
}
