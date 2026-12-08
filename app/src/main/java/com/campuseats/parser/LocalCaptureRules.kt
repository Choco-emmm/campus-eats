package com.campuseats.parser

/**
 * 本地规则识别的可调词表：内置默认词只读，用户自定义词按需叠加。
 *
 * @param extraOpenKeywords 用户补充的开团触发词（如「出炉」「补货」「预售」）。
 * @param extraIgnoreKeywords 用户自定义屏蔽词：命中的消息即使含开团词也按噪声丢弃。
 */
data class LocalCaptureRules(
    val extraOpenKeywords: List<String> = emptyList(),
    val extraIgnoreKeywords: List<String> = emptyList(),
    /** 特别关注来源是否额外启用「活动 / 福利 / 详情 / 购买 / 排单」这组通用词。 */
    val watchIncludesGenericKeywords: Boolean = true,
) {
    companion object {
        val DEFAULT = LocalCaptureRules()
    }
}
