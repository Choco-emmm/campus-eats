package com.campuseats.parser

/**
 * 开团动作词 / 停接状态词 / 噪声词分类（纯 Kotlin，零 Android 依赖）。
 *
 * 内置词表本身保持只读常量；用户可在 [LocalCaptureRules] 里停用任意内置词、追加自定义词，
 * 生效词表由 [effectiveKeywords] 计算：`(内置默认 - 已停用内置) ∪ 自定义新增`。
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
        // 食安通知与团购广告：与开团无关，命中即静默丢弃（ADR-0007）。
        "已消毒", "食品安全", "食品留样", "留样", "餐具", "后厨",
        "好评返现", "刷单", "招募代理", "招代理", "团购达人", "抽奖", "点赞",
    ) + OrderStatusKeywords.FULFILLMENT + OrderStatusKeywords.LOGISTICS

    /** 该类的内置默认词（只读常量，供管理页展示与恢复）。 */
    fun builtInKeywords(category: LocalKeywordCategory): List<String> = when (category) {
        LocalKeywordCategory.OPEN -> builtInOpenActions
        LocalKeywordCategory.STOP -> builtInStopActions
        LocalKeywordCategory.BLOCK -> builtInNoiseActions
    }

    /** 该类当前生效词表：内置默认去掉已停用项，再拼上自定义新增词（去空白、保序去重）。 */
    fun effectiveKeywords(
        category: LocalKeywordCategory,
        rules: LocalCaptureRules = LocalCaptureRules.DEFAULT,
    ): List<String> = mergeKeywords(
        builtIn = builtInKeywords(category),
        disabledBuiltIn = rules.disabledBuiltInKeywords(category),
        extra = rules.extraKeywords(category),
    )

    fun hasOpenAction(text: String, rules: LocalCaptureRules = LocalCaptureRules.DEFAULT): Boolean =
        firstOpenActionHit(text, rules) != null

    /** 返回正文命中的第一个生效开团词；未命中返回 null。供证据文案与意图分类复用。 */
    fun firstOpenActionHit(
        text: String,
        rules: LocalCaptureRules = LocalCaptureRules.DEFAULT,
    ): String? = effectiveKeywords(LocalKeywordCategory.OPEN, rules)
        .firstOrNull { it.isNotEmpty() && text.contains(it) }

    fun hasStopAction(text: String, rules: LocalCaptureRules = LocalCaptureRules.DEFAULT): Boolean =
        firstStopActionHit(text, rules) != null

    /** 返回正文命中的第一个生效停接词；未命中返回 null。供停接触发依据文案回显。 */
    fun firstStopActionHit(text: String, rules: LocalCaptureRules = LocalCaptureRules.DEFAULT): String? =
        effectiveKeywords(LocalKeywordCategory.STOP, rules)
            .firstOrNull { it.isNotEmpty() && text.contains(it) }

    /** 生效屏蔽词命中：整条消息按噪声丢弃。 */
    fun isNoise(text: String, rules: LocalCaptureRules = LocalCaptureRules.DEFAULT): Boolean =
        effectiveKeywords(LocalKeywordCategory.BLOCK, rules).any { it.isNotEmpty() && text.contains(it) }

    private fun mergeKeywords(
        builtIn: List<String>,
        disabledBuiltIn: List<String>,
        extra: List<String>,
    ): List<String> {
        val disabled = disabledBuiltIn.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        // 停用只作用于内置词；用户显式加回同名自定义词时仍然生效。
        val keptBuiltIn = builtIn
            .map { it.trim() }
            .filter { it.isNotEmpty() && it !in disabled }
        val custom = extra.map { it.trim() }.filter { it.isNotEmpty() }
        return (keptBuiltIn + custom).distinct()
    }
}
