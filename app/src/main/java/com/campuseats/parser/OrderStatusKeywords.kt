package com.campuseats.parser

/**
 * 履约送达 / 订单物流关键词单一来源（ADR-0002）：
 * L1 噪声过滤与通知渠道策略共用同一份词表，避免两处规则漂移。
 * 纯 Kotlin，零 Android 依赖。
 */
internal object OrderStatusKeywords {

    /** 履约送达通知（到了 / 取餐了 / 已送达…），不是新开团动作。 */
    val FULFILLMENT: List<String> = listOf("到了", "取餐了", "已送达", "送达了")

    /** 订单 / 物流状态（付款成功 / 派送中 / 已签收 / 已发货 / 物流）。 */
    val LOGISTICS: List<String> = listOf("付款成功", "派送中", "已签收", "已发货", "物流")

    /** 下单 / 提交 / 接龙 / 支付 / 付款 / 发货等订单回执模板短语，非新开团动作。 */
    val ORDER_CONFIRMATION: List<String> = listOf(
        "下单成功", "订单已提交", "接龙成功", "支付成功", "已付款", "发货",
    )
}
