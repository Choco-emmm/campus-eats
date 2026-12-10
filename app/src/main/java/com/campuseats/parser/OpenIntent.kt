package com.campuseats.parser

/**
 * 通知正文的判定证据（纯 Kotlin，零 Android 依赖）。
 *
 * 词表命中只是证据之一：开团词需要与 @所有人 / 明确日期 / 餐段 / 具体时刻 / 价格菜单片段 /
 * 卡片链接等信号一起计分，避免单个宽泛词（如裸「团」「活动」）被误判为开订。
 */
data class OpenEvidence(
    /** 命中的开团动作词；null 表示未命中生效开团词表。 */
    val openKeywordHit: String? = null,
    /** 是否出现 @所有人 / @全体成员 / @我 等提及标记。 */
    val atAll: Boolean = false,
    /** 是否给出明确日期表达式（含相对日期与星期）。 */
    val explicitDate: Boolean = false,
    /** 是否解析出具体时刻。 */
    val specificTime: Boolean = false,
    /** 是否出现午 / 晚等餐段线索。 */
    val mealBucket: Boolean = false,
    /** 是否出现价格或菜单片段。 */
    val priceOrMenu: Boolean = false,
    /** 是否携带小程序卡片 / 链接 / 图片载体。 */
    val cardOrLink: Boolean = false,
    /** 是否只出现宽泛通用词（活动 / 福利 / 详情 / 购买 / 排单）。 */
    val broadWord: Boolean = false,
    /** 是否出现正式预告信号（预告 / 预告价 / 选品清单 / 选品 / 上新预告）。 */
    val previewWord: Boolean = false,
    /** 是否为群友提问语气（问号 / 请问 / 有没有等）。 */
    val question: Boolean = false,
) {
    /** 可用于线索 / 捕获结果展示的非空触发依据文案。 */
    fun describe(): String {
        val clues = mutableListOf<String>()
        openKeywordHit?.let { clues += "开团词「$it」" }
        if (atAll) clues += "@所有人"
        if (explicitDate) clues += "明确日期"
        if (specificTime) clues += "具体时刻"
        if (mealBucket) clues += "餐段线索"
        if (priceOrMenu) clues += "价格/菜单片段"
        if (cardOrLink) clues += "卡片/链接载体"
        if (broadWord) clues += "宽泛通用词"
        if (previewWord) clues += "正式预告信号"
        if (question) clues += "提问语气"
        return if (clues.isEmpty()) "无明确信号" else clues.joinToString("、")
    }
}

/** 正文开订意图分类。 */
enum class OpenIntent {
    /** 正文明确开订（命中开团动作词且不是提问语气）。 */
    CONFIRMED_OPEN,

    /** 只有 @ / 卡片 / 链接 / 宽泛词 / 提问等弱信号，不构成开订结论。 */
    WEAK_SIGNAL,

    /** 无团购价值线索。 */
    NEUTRAL,
}

/**
 * 本地规则意图识别：把词表命中与其它正文信号合并为证据包，再给出意图分类。
 * 商家归属、场次定位与动作决策在编排层完成，本对象只产出事实与证据文案。
 */
object OpenIntentClassifier {

    private val atAllMarkers = listOf("@所有人", "@全体成员", "[有人@我]", "有人@我", "@我")
    private val attachmentMarkers = listOf("[小程序]", "[链接]", "[图片]", "小程序", "https://", "http://")
    private val questionMarkers = listOf("请问", "有没有", "大家", "谁要", "哪里买", "拼吗", "团吗", "还有吗")
    private val priceRegex = Regex("""\d+\s*(?:元|块|¥|￥)""")
    private val menuWords = listOf("菜单", "套餐", "口味", "品名", "配料", "奶酪球", "吐司", "贝果")
    private val previewMarkers = listOf("预告价", "上新预告", "预告", "选品清单", "选品")

    /**
     * 抽取正文证据。[slots] / [explicitDate] / [specificTime] 来自 L1 时间解析结果。
     */
    fun examine(
        text: String,
        rules: LocalCaptureRules = LocalCaptureRules.DEFAULT,
        slots: List<ParsedSlot> = emptyList(),
        explicitDate: Boolean = false,
        specificTime: Boolean = false,
    ): OpenEvidence {
        val cleaned = text.trim()
        return OpenEvidence(
            openKeywordHit = GroupBuyKeywords.firstOpenActionHit(cleaned, rules),
            atAll = atAllMarkers.any { cleaned.contains(it) },
            explicitDate = explicitDate,
            specificTime = specificTime,
            mealBucket = slots.any { it.bucket != TimeBucket.ALL_DAY },
            priceOrMenu = priceRegex.containsMatchIn(cleaned) ||
                menuWords.any { cleaned.contains(it) },
            cardOrLink = attachmentMarkers.any { cleaned.contains(it, ignoreCase = true) },
            broadWord = WatchSignals.watchOpenKeywords.any { cleaned.contains(it) },
            previewWord = previewMarkers.any { cleaned.contains(it) },
            question = cleaned.endsWith("？") || cleaned.endsWith("?") ||
                questionMarkers.any { cleaned.contains(it) },
        )
    }

    /**
     * 证据 → 意图分类：
     * - 命中开团词且不是提问 → [OpenIntent.CONFIRMED_OPEN]；
     * - 仅出现 @ / 卡片链接 / 日期时刻餐段 / 价格菜单等旁证，无开团词 → [OpenIntent.WEAK_SIGNAL]；
     * - 其余 → [OpenIntent.NEUTRAL]。
     */
    fun classify(evidence: OpenEvidence): OpenIntent = when {
        evidence.openKeywordHit != null && !evidence.question -> OpenIntent.CONFIRMED_OPEN
        evidence.atAll || evidence.cardOrLink || evidence.explicitDate ||
            evidence.specificTime || evidence.mealBucket || evidence.priceOrMenu ||
            evidence.broadWord || evidence.question -> OpenIntent.WEAK_SIGNAL
        else -> OpenIntent.NEUTRAL
    }
}
