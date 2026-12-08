package com.campuseats.parser

import com.campuseats.core.Clock

/** 「特别关注」来源类型：微信群与商家私聊 / 客服的放宽信号不同。 */
enum class WatchSourceType(val displayName: String) {
    GROUP_CHAT("微信群"),
    MERCHANT_DM("商家私聊 / 客服"),
}

/**
 * 仅对「特别关注」来源生效的动作信号识别（纯 Kotlin）。
 *
 * 普通来源仍走 `requireActionSignal`：只认开团词，`@所有人` / 小程序卡片单独出现不落库。
 */
object WatchSignals {

    /** 仅特别关注来源使用的补充开团词（高频通用词，不做全局内置，避免误报）。 */
    val watchOpenKeywords: List<String> = listOf("活动", "福利", "详情", "购买", "排单")

    private val atAllMarkers = listOf("@所有人", "@全体成员", "有人@我", "[有人@我]", "@我")
    private val dmAttachmentMarkers = listOf("[小程序]", "[链接]", "[图片]", "小程序", "https://", "http://")

    fun hasGroupChatSignal(text: String, rules: LocalCaptureRules): Boolean =
        atAllMarkers.any { text.contains(it) } ||
            (rules.watchIncludesGenericKeywords && watchOpenKeywords.any { text.contains(it) })

    /** 私聊只在出现可操作载体（卡片 / 链接 / 图片 / 网址 / 时间表达）时才算信号。 */
    fun hasMerchantDmSignal(text: String, clock: Clock, rules: LocalCaptureRules): Boolean {
        if (dmAttachmentMarkers.any { text.contains(it, ignoreCase = true) }) return true
        if (rules.watchIncludesGenericKeywords && watchOpenKeywords.any { text.contains(it) }) return true
        if (GroupBuyKeywords.hasOpenAction(text, rules) || GroupBuyKeywords.hasStopAction(text, rules)) return true
        return GroupBuyTimeParser.parse(text, clock).isNotEmpty()
    }

    /** 该来源是否允许因为信号（而非开团词）进入解析。 */
    fun matches(type: WatchSourceType, text: String, clock: Clock, rules: LocalCaptureRules): Boolean =
        when (type) {
            WatchSourceType.GROUP_CHAT -> hasGroupChatSignal(text, rules)
            WatchSourceType.MERCHANT_DM -> hasMerchantDmSignal(text, clock, rules)
        }
}
