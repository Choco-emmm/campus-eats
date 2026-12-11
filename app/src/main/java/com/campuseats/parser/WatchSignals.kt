package com.campuseats.parser

import com.campuseats.core.Clock

/** 发团来源类型：微信群与商家私聊 / 客服的放宽信号不同。 */
enum class WatchSourceType(val displayName: String) {
    GROUP_CHAT("微信群"),
    MERCHANT_DM("商家私聊 / 客服"),
}

/**
 * 仅对发团来源生效的动作信号识别（纯 Kotlin）。
 *
 * 信号判定只保留：`@所有人`、卡片 / 链接 / 图片 / 网址、时间表达、开团词与停接词；
 * 历史遗留的通用词层（活动 / 福利 / 详情 / 购买 / 排单）已下线，不再作为来源信号。
 * 词表一律由调用方按来源解析后传入（绑定群用群词表，未绑定用全局词表）。
 */
object WatchSignals {

    private val atAllMarkers = listOf("@所有人", "@全体成员", "有人@我", "[有人@我]", "@我")
    private val dmAttachmentMarkers = listOf("[小程序]", "[链接]", "[图片]", "小程序", "https://", "http://")

    fun hasGroupChatSignal(text: String, keywords: KeywordList): Boolean =
        atAllMarkers.any { text.contains(it) }

    /** 私聊只在出现可操作载体（卡片 / 链接 / 图片 / 网址 / 时间表达）时才算信号。 */
    fun hasMerchantDmSignal(text: String, clock: Clock, keywords: KeywordList): Boolean {
        if (dmAttachmentMarkers.any { text.contains(it, ignoreCase = true) }) return true
        if (keywords.hitOpen(text) != null || keywords.hitStop(text) != null) return true
        return GroupBuyTimeParser.parse(text, clock).isNotEmpty()
    }

    /** 该来源是否允许因为信号（而非开团词）进入解析。 */
    fun matches(type: WatchSourceType, text: String, clock: Clock, keywords: KeywordList): Boolean =
        when (type) {
            WatchSourceType.GROUP_CHAT -> hasGroupChatSignal(text, keywords)
            WatchSourceType.MERCHANT_DM -> hasMerchantDmSignal(text, clock, keywords)
        }
}
