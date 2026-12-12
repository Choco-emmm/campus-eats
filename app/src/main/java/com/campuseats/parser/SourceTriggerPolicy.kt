package com.campuseats.parser

/**
 * 触发闸门评估所需的通知上下文：只保留正文、可解析的发送人昵称与附件载体类型，
 * 不保存任何私聊正文之外的隐私内容。
 */
data class TriggerContext(
    val body: String,
    val senderName: String?,
    val attachments: Set<TriggerAttachmentKind>,
)

/**
 * 来源级触发闸门（纯 Kotlin，无 Android 依赖）。
 *
 * 判定顺序：
 * 1. [TriggerMode.ANY_NOTIFICATION]：收到即放行，不依赖关键词 / 信号命中；
 * 2. [TriggerMode.CONDITIONAL]：勾选的条件任一命中即放行；一条都没勾选时静默丢弃——
 *    不解析、不建活动、不调 AI，纯本地与 AI 托管一视同仁。空条件只能由用户主动取消全部勾选产生。
 */
object SourceTriggerPolicy {

    private val prefixName = Regex("""^\s*([^\s:：,，]{2,12})[:：]""")
    private val linkMarkers = listOf("[链接]", "http://", "https://", "www.")
    private val miniProgramMarkers = listOf("[小程序]", "小程序")
    private val imageMarkers = listOf("[图片]")

    /**
     * 从正文开头「昵称：」前缀提取发送人昵称；没有可识别前缀时返回 null。
     * 仅用于按发送人条件匹配，不把正文整体当作昵称。
     */
    fun senderFromBody(body: String): String? =
        prefixName.find(body.trim())?.groupValues?.get(1)?.trim()?.ifBlank { null }

    /** 从正文标记推断通知附带的载体类型；无法从正文判断时返回空集。 */
    fun detectAttachments(body: String): Set<TriggerAttachmentKind> {
        val result = mutableSetOf<TriggerAttachmentKind>()
        if (linkMarkers.any { body.contains(it, ignoreCase = true) }) {
            result += TriggerAttachmentKind.LINK
        }
        if (miniProgramMarkers.any { body.contains(it, ignoreCase = true) }) {
            result += TriggerAttachmentKind.MINI_PROGRAM
        }
        if (imageMarkers.any { body.contains(it, ignoreCase = true) }) {
            result += TriggerAttachmentKind.IMAGE
        }
        return result
    }

    fun shouldTrigger(
        mode: TriggerMode,
        triggerAtAll: Boolean,
        triggerSenders: List<String>,
        triggerAttachments: List<TriggerAttachmentKind>,
        triggerKeywords: List<String>,
        context: TriggerContext,
    ): Boolean {
        if (mode == TriggerMode.ANY_NOTIFICATION) return true

        val configuredConditions = triggerAtAll ||
            triggerSenders.isNotEmpty() ||
            triggerAttachments.isNotEmpty() ||
            triggerKeywords.isNotEmpty()
        // 未勾选任何条件：显式关闭该来源，静默丢弃（不解析、不建活动、不调 AI）。
        if (!configuredConditions) return false

        if (triggerAtAll && WatchSignals.isAtAll(context.body)) return true

        val sender = context.senderName?.trim().orEmpty()
        if (triggerSenders.isNotEmpty() && sender.isNotEmpty()) {
            val hit = triggerSenders.any {
                it.trim().equals(sender, ignoreCase = true)
            }
            if (hit) return true
        }

        if (triggerAttachments.isNotEmpty()) {
            val hit = triggerAttachments.any { it in context.attachments }
            if (hit) return true
        }

        if (triggerKeywords.isNotEmpty()) {
            val hit = triggerKeywords.any { keyword ->
                keyword.trim().isNotEmpty() &&
                    context.body.contains(keyword.trim(), ignoreCase = true)
            }
            if (hit) return true
        }

        return false
    }
}
