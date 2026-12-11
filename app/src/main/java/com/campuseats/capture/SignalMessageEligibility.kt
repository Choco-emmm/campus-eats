package com.campuseats.capture

/**
 * 「信号即开团」开关打开后，一条通知是否可作为成场依据的判定输入。
 *
 * 开关把触发条件放宽到「任何消息文本」，但以下明确排除项不算通知：不开场、不落活动。
 * 词表命中走既有单一入口（全局屏蔽词 / 本群屏蔽词），纯函数表驱动，便于逐项单测。
 */
data class SignalMessageContext(
    val text: String,
    /** 消息由用户自己发出；监听链路尚未回传该标记，默认 false，接线点后续补齐。 */
    val isOwnMessage: Boolean = false,
    /** 生效全局屏蔽词（内置 + 自定义，经规则入口解析）。 */
    val globalBlockedKeywords: List<String> = emptyList(),
    /** 本来源专属屏蔽词。 */
    val sourceIgnoredKeywords: List<String> = emptyList(),
)

/** 排除原因；顺序即判定优先级。 */
enum class SignalExclusionReason {
    /** 自己发出的消息。 */
    OWN_MESSAGE,
    /** 撤回消息。 */
    RETRACTED,
    /** 入群 / 退群 / 群公告等系统提示。 */
    SYSTEM_NOTICE,
    /** 红包 / 转账。 */
    RED_PACKET_OR_TRANSFER,
    /** 纯表情 / 符号，不含可识别文字。 */
    PURE_EMOJI,
    /** 命中全局屏蔽词。 */
    GLOBAL_BLOCKED_KEYWORD,
    /** 命中本来源专属屏蔽词。 */
    SOURCE_IGNORED_KEYWORD,
}

sealed interface SignalEligibility {
    data object Eligible : SignalEligibility
    data class Excluded(val reason: SignalExclusionReason) : SignalEligibility
}

/**
 * 信号通知资格判定：表驱动逐项排除；命中第一条排除原因即返回，不叠加。
 */
object SignalMessageEligibility {

    private val retractedMarkers = listOf(
        "撤回了一条消息", "消息已撤回", "你撤回了", "对方撤回了",
    )

    private val systemNoticeMarkers = listOf(
        "加入了群聊", "退出了群聊", "邀请你加入", "邀请加入群聊",
        "被移出群聊", "移出了群聊", "解散了群聊", "修改群名为", "群名称修改",
        "你已添加了", "不是朋友关系",
    )

    private val moneyTransferMarkers = listOf(
        "[红包]", "红包", "[转账]", "转账", "已收款", "领取了红包",
    )

    /** 表情 / 符号码位；剥离后不含汉字、字母、数字即视为纯表情。 */
    private fun isEmojiOrSymbol(codepoint: Int): Boolean =
        codepoint in 0x1F300..0x1FAFF ||
            codepoint in 0x1F1E6..0x1F1FF ||
            codepoint in 0x2600..0x27BF ||
            codepoint in 0x2190..0x21FF ||
            codepoint in 0x2B00..0x2BFF ||
            codepoint == 0xFE0F ||
            codepoint == 0x200D

    private fun containsReadableText(text: String): Boolean =
        text.codePoints().anyMatch { codepoint ->
            !isEmojiOrSymbol(codepoint) && Character.isLetterOrDigit(codepoint)
        }

    fun evaluate(context: SignalMessageContext): SignalEligibility {
        val text = context.text.trim()
        if (context.isOwnMessage) {
            return SignalEligibility.Excluded(SignalExclusionReason.OWN_MESSAGE)
        }
        if (retractedMarkers.any { text.contains(it, ignoreCase = true) }) {
            return SignalEligibility.Excluded(SignalExclusionReason.RETRACTED)
        }
        if (systemNoticeMarkers.any { text.contains(it, ignoreCase = true) } ||
            text.startsWith("群公告")
        ) {
            return SignalEligibility.Excluded(SignalExclusionReason.SYSTEM_NOTICE)
        }
        if (moneyTransferMarkers.any { text.contains(it, ignoreCase = true) }) {
            return SignalEligibility.Excluded(SignalExclusionReason.RED_PACKET_OR_TRANSFER)
        }
        if (!containsReadableText(text)) {
            return SignalEligibility.Excluded(SignalExclusionReason.PURE_EMOJI)
        }
        if (matchesAny(text, context.globalBlockedKeywords)) {
            return SignalEligibility.Excluded(SignalExclusionReason.GLOBAL_BLOCKED_KEYWORD)
        }
        if (matchesAny(text, context.sourceIgnoredKeywords)) {
            return SignalEligibility.Excluded(SignalExclusionReason.SOURCE_IGNORED_KEYWORD)
        }
        return SignalEligibility.Eligible
    }

    fun isEligible(context: SignalMessageContext): Boolean =
        evaluate(context) is SignalEligibility.Eligible

    private fun matchesAny(text: String, keywords: List<String>): Boolean =
        keywords.any { keyword ->
            keyword.isNotBlank() && text.contains(keyword.trim(), ignoreCase = true)
        }
}
