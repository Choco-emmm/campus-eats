package com.campuseats.parser

/**
 * 全局词表出厂种子（原内置默认词常量）。用户可在全局词表增删改；
 * 种子只在全新安装 / 一键恢复默认时使用，升级不把新增种子静默写回既有词表。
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

    fun builtInKeywords(category: LocalKeywordCategory): List<String> = when (category) {
        LocalKeywordCategory.OPEN -> builtInOpenActions
        LocalKeywordCategory.STOP -> builtInStopActions
        LocalKeywordCategory.BLOCK -> builtInNoiseActions
    }

    /** 紧邻开团动作词前的否定前缀（如「不开团」「暂停开团」「别下单」），命中时不视为正向开团动作。 */
    private val NEGATIVE_OPEN_PREFIXES: List<String> = listOf(
        "暂不", "暂停", "停止", "无法", "不能", "不再",
        "不", "没", "未", "别", "勿",
    )

    /**
     * 判断 [text] 中是否存在未被否定前缀紧邻修饰的 [keyword] 正向命中。
     * 例如「周二三不开团」返回 false，而「今天不开团，明天开团」在第二处命中时返回 true。
     */
    fun containsPositiveOpenKeyword(text: String, keyword: String): Boolean {
        if (keyword.isEmpty() || text.isEmpty()) return false
        var start = 0
        while (start <= text.length - keyword.length) {
            val idx = text.indexOf(keyword, startIndex = start)
            if (idx < 0) return false
            val prefix = text.substring(0, idx).trimEnd()
            val negated = NEGATIVE_OPEN_PREFIXES.any { prefix.endsWith(it) }
            if (!negated) return true
            start = idx + keyword.length
        }
        return false
    }

    /** 种子级兜底判定；正式判定走 [resolveKeywords] 产出的 [KeywordList]。 */
    fun hasOpenAction(text: String): Boolean =
        builtInOpenActions.any { containsPositiveOpenKeyword(text, it) }

    fun hasStopAction(text: String): Boolean = builtInStopActions.any { text.contains(it) }

    fun firstStopActionHit(text: String): String? = builtInStopActions.firstOrNull { text.contains(it) }

    fun isNoise(text: String): Boolean = builtInNoiseActions.any { text.contains(it) }
}
