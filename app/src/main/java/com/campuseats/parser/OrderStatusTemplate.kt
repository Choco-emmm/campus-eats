package com.campuseats.parser

/**
 * 团购小程序（群接龙 / 快团团等）订单状态通知模板识别（纯 Kotlin，零 Android 依赖）。
 *
 * 与全局屏蔽词不同：本识别要求「平台来源标识」与「订单确认模板短语」同时命中，
 * 普通群聊 / 私聊里出现同类字样不会被本规则误杀；短语单一来源见 [OrderStatusKeywords]。
 */
object OrderStatusTemplate {

    /** 团购小程序来源标识（服务通知小程序名 / 群名前缀）。 */
    val platformSourceMarkers: List<String> = listOf("群接龙", "快团团", "我要接龙")

    /** 订单确认 / 状态回执模板短语。 */
    val orderConfirmationPhrases: List<String> = OrderStatusKeywords.ORDER_CONFIRMATION

    /** 来源标识是否命中团购小程序（小程序名或群名前缀）。 */
    fun matchesPlatformSource(sourceKey: String?): Boolean {
        val key = sourceKey?.trim().orEmpty()
        return key.isNotEmpty() && platformSourceMarkers.any { key.contains(it) }
    }

    /** 正文是否命中订单确认模板短语。 */
    fun matchesOrderConfirmationBody(text: String?): Boolean {
        val body = text?.trim().orEmpty()
        return orderConfirmationPhrases.any { body.contains(it) }
    }

    /**
     * 是否为团购小程序的订单状态通知：平台来源 + 订单确认模板同时成立。
     * 正文前缀同样携带平台标识时（如 `群接龙: 下单成功`）也纳入来源判定，避免来源名提取失败时漏判。
     */
    fun isOrderStatusNotification(sourceKey: String?, text: String?): Boolean {
        val body = text?.trim().orEmpty()
        val sourceIdentified = matchesPlatformSource(sourceKey) ||
            platformSourceMarkers.any { body.contains(it) }
        return sourceIdentified && matchesOrderConfirmationBody(body)
    }
}