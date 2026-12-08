package com.campuseats.parser

/**
 * 开团动作词 / 停接状态词 / 噪声词分类（纯 Kotlin，零 Android 依赖）。
 *
 * 内置词表只读；用户自定义的开团触发词与屏蔽词通过 [LocalCaptureRules] 叠加，
 * 不改写内置默认，重置时只需清空自定义词表。
 */
object GroupBuyKeywords {

    /** 内置开团动作词：出现才满足「明确动作」的自动晋升条件。 */
    val builtInOpenActions: List<String> = listOf(
        "开团", "开啦", "正在开团", "参团", "跟团", "下单", "接龙",
        "上新", "开售", "报名", "团啦",
    )

    /** 内置停接 / 截单 / 满员状态词：命中后联动关闭当日未结束活动，而非误建新活动。 */
    val builtInStopActions: List<String> = listOf(
        "停接", "截单", "满员", "截团", "已满", "报满", "结束", "停了", "没有了", "报不上了",
    )

    /** 内置群内噪声 / 平台运营消息；履约 / 物流词表见 [OrderStatusKeywords] 单一来源。 */
    val builtInNoiseActions: List<String> = listOf(
        "[转账]", "已收款", "邀请", "加入了群聊", "不是朋友关系", "服务通知",
        "大包菜驾到", "订单状态提醒",
    ) + OrderStatusKeywords.FULFILLMENT + OrderStatusKeywords.LOGISTICS

    fun hasOpenAction(text: String, rules: LocalCaptureRules = LocalCaptureRules.DEFAULT): Boolean =
        (builtInOpenActions + rules.extraOpenKeywords).any { it.isNotEmpty() && text.contains(it) }

    fun hasStopAction(text: String): Boolean =
        builtInStopActions.any { text.contains(it) }

    /** 内置噪声词或用户自定义屏蔽词命中：整条消息按噪声丢弃。 */
    fun isNoise(text: String, rules: LocalCaptureRules = LocalCaptureRules.DEFAULT): Boolean =
        builtInNoiseActions.any { text.contains(it) } ||
            rules.extraIgnoreKeywords.any { it.isNotEmpty() && text.contains(it) }
}
