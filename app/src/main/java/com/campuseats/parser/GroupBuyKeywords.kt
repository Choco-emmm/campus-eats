package com.campuseats.parser

/**
 * 开团动作词 / 停接状态词 / 噪声词分类（纯 Kotlin，零 Android 依赖）。
 * 词表对齐 `docs/samples/device-capture-samples.md` 实测版式。
 */
internal object GroupBuyKeywords {

    /** 开团动作词：出现才满足「明确动作」的自动晋升条件。 */
    val OPEN_ACTION = listOf(
        "开团", "开啦", "正在开团", "参团", "跟团", "下单", "接龙",
        "上新", "开售", "报名", "团啦",
    )

    /** 停接 / 截单 / 满员状态词：命中后联动关闭当日未结束活动，而非误建新活动。 */
    val STOP_ACTION = listOf(
        "停接", "截单", "满员", "截团", "已满", "报满", "结束", "停了", "没有了", "报不上了",
    )

    /** 群内噪声 / 平台运营消息：不进入捕获线索。履约 / 物流词表见 [OrderStatusKeywords] 单一来源。 */
    private val NOISE = listOf(
        "[转账]", "已收款", "邀请", "加入了群聊", "不是朋友关系", "服务通知",
        "大包菜驾到", "订单状态提醒",
    ) + OrderStatusKeywords.FULFILLMENT + OrderStatusKeywords.LOGISTICS

    fun hasOpenAction(text: String): Boolean = OPEN_ACTION.any { text.contains(it) }

    fun hasStopAction(text: String): Boolean = STOP_ACTION.any { text.contains(it) }

    fun isNoise(text: String): Boolean = NOISE.any { text.contains(it) }
}
