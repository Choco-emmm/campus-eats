package com.campuseats.parser

import com.campuseats.core.Clock

/** 发团来源类型：微信群与商家私聊 / 客服的放宽信号不同。 */
enum class WatchSourceType(val displayName: String) {
    GROUP_CHAT("微信群"),
    MERCHANT_DM("商家私聊 / 客服"),
}

/**
 * 来源级触发闸门：决定一条通知是否放行进入解析。
 *
 * [ANY_NOTIFICATION] 收到即触发，不依赖关键词或信号命中；
 * [CONDITIONAL] 仅当勾选的条件（@所有人 / 指定发送人 / 附件载体 / 触发词）任一命中才放行。
 */
enum class TriggerMode(val displayName: String) {
    ANY_NOTIFICATION("收到即触发"),
    CONDITIONAL("按条件触发"),
}

/**
 * 来源级解析方式：纯本地规则识别不产生外发；AI 托管才会把正文交给远端模型，该调用链后续单独落地。
 * 默认 [LOCAL_ONLY]，迁移后既有来源一律保持纯本地、零外发。
 */
enum class ParseMode(val displayName: String) {
    LOCAL_ONLY("纯本地识别"),
    AI_HOSTED("AI 托管"),
}

/** 按条件触发时可勾选的附件载体类型，用于从正文标记推断通知附带的内容。 */
enum class TriggerAttachmentKind(val displayName: String) {
    MINI_PROGRAM("小程序"),
    LINK("链接"),
    IMAGE("图片"),
}

/**
 * 仅对发团来源生效的动作信号识别（纯 Kotlin）。
 *
 * 信号判定只保留：`@所有人`、卡片 / 链接 / 图片 / 网址、时间表达、开团词与停接词；
 * 历史遗留的通用词层（活动 / 福利 / 详情 / 购买 / 排单）已下线，不再作为来源信号。
 * 词表一律由调用方按来源解析后传入（绑定群用群词表，未绑定用全局词表）。
 */
object WatchSignals {

    private val atAllMarkers = listOf("@所有人", "@全体成员", "有人@我", "[有人@我]", "@我")
    private val dmAttachmentMarkers = listOf("[小程序]", "[链接]", "[图片]", "小程序", "https://", "http://")

    fun hasGroupChatSignal(text: String, keywords: KeywordList): Boolean =
        atAllMarkers.any { text.contains(it) }

    /** 私聊只在出现可操作载体（卡片 / 链接 / 图片 / 网址 / 时间表达）时才算信号。 */
    fun hasMerchantDmSignal(text: String, clock: Clock, keywords: KeywordList): Boolean {
        if (dmAttachmentMarkers.any { text.contains(it, ignoreCase = true) }) return true
        if (keywords.hitOpen(text) != null || keywords.hitStop(text) != null) return true
        return GroupBuyTimeParser.parse(text, clock).isNotEmpty()
    }

    /** 该来源是否允许因为信号（而非开团词）进入解析。 */
    fun matches(type: WatchSourceType, text: String, clock: Clock, keywords: KeywordList): Boolean =
        when (type) {
            WatchSourceType.GROUP_CHAT -> hasGroupChatSignal(text, keywords)
            WatchSourceType.MERCHANT_DM -> hasMerchantDmSignal(text, clock, keywords)
        }

    /** 正文是否包含 @所有人 / @全体成员 等全员标记。 */
    fun isAtAll(text: String): Boolean = atAllMarkers.any { text.contains(it) }
}
