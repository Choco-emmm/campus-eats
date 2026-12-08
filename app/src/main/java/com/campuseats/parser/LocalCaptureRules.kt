package com.campuseats.parser

/** 本地识别词表的三类词：开团动作词 / 停接状态词 / 屏蔽词。 */
enum class LocalKeywordCategory(val displayName: String) {
    /** 命中即视为「明确开团动作」。 */
    OPEN("开团词"),

    /** 命中即联动关闭当日未结束活动。 */
    STOP("停接词"),

    /** 命中即整条消息按噪声丢弃。 */
    BLOCK("屏蔽词"),
}

/**
 * 本地规则识别的可调词表：内置默认词可单独停用，用户自定义词按需叠加。
 *
 * 三类词各自维护「自定义新增词」与「已停用的内置词」，生效词表为
 * `(内置默认 - 已停用内置) ∪ 自定义新增`，因此后续版本新增内置词时不会被用户配置覆盖。
 *
 * @param extraOpenKeywords 用户补充的开团触发词（如「出炉」「补货」「预售」）。
 * @param extraStopKeywords 用户补充的停接 / 截单词。
 * @param extraIgnoreKeywords 用户自定义屏蔽词：命中的消息即使含开团词也按噪声丢弃。
 * @param disabledBuiltInOpen 被用户停用的内置开团词。
 * @param disabledBuiltInStop 被用户停用的内置停接词。
 * @param disabledBuiltInNoise 被用户停用的内置屏蔽（噪声）词。
 * @param watchIncludesGenericKeywords 特别关注来源是否额外启用「活动 / 福利 / 详情 / 购买 / 排单」这组通用词。
 */
data class LocalCaptureRules(
    val extraOpenKeywords: List<String> = emptyList(),
    val extraStopKeywords: List<String> = emptyList(),
    val extraIgnoreKeywords: List<String> = emptyList(),
    val disabledBuiltInOpen: List<String> = emptyList(),
    val disabledBuiltInStop: List<String> = emptyList(),
    val disabledBuiltInNoise: List<String> = emptyList(),
    val watchIncludesGenericKeywords: Boolean = true,
) {
    /** 该类词的用户自定义新增词。 */
    fun extraKeywords(category: LocalKeywordCategory): List<String> = when (category) {
        LocalKeywordCategory.OPEN -> extraOpenKeywords
        LocalKeywordCategory.STOP -> extraStopKeywords
        LocalKeywordCategory.BLOCK -> extraIgnoreKeywords
    }

    /** 该类词被用户停用的内置词。 */
    fun disabledBuiltInKeywords(category: LocalKeywordCategory): List<String> = when (category) {
        LocalKeywordCategory.OPEN -> disabledBuiltInOpen
        LocalKeywordCategory.STOP -> disabledBuiltInStop
        LocalKeywordCategory.BLOCK -> disabledBuiltInNoise
    }

    companion object {
        val DEFAULT = LocalCaptureRules()
    }
}
