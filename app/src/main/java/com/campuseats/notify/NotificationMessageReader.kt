package com.campuseats.notify

import android.app.Notification

/**
 * 通知正文读取的纯 Kotlin 兼容层（零业务规则，可 JVM 直跑）。
 *
 * 系统通知的 `EXTRA_MESSAGES` 在不同 ROM 上可能是 `Parcelable[]`、`ArrayList`、
 * 单条消息对象或纯文本；读取时不做强转数组，类型不符的元素直接跳过，
 * 绝不因为单条消息类型异常丢掉整条通知。
 */
internal object NotificationMessageReader {

    /**
     * 把 extras 里的消息原始值兼容拆成文本列表：
     * 数组 / 列表逐项展开；单条值包成单元素列表；null 为空列表。
     * 非文本、非消息对象的元素跳过，不抛异常。
     */
    fun readMessageTexts(raw: Any?): List<String> {
        val elements: List<Any?> = when (raw) {
            is Array<*> -> raw.toList()
            is List<*> -> raw
            null -> emptyList()
            else -> listOf(raw)
        }
        return elements.mapNotNull { element ->
            when (element) {
                is CharSequence -> element.toString()
                is Notification.MessagingStyle.Message -> element.getText()?.toString()
                else -> null
            }?.takeIf { it.trim().isNotEmpty() }
        }
    }

    /**
     * 合并正文来源：折叠长文本、消息列表与多行文本按序拼接；空白部分丢弃，
     * 全部为空时返回 null。基础摘要保留在快照的 `text` 字段，不在此处重复拼接。
     */
    fun mergeExpandedText(
        bigText: String?,
        messages: List<String>,
        textLines: List<String>,
    ): String? {
        val parts = listOfNotNull(bigText) + messages + textLines
        val merged = parts.map { it.trim() }.filter { it.isNotEmpty() }
        return merged.ifEmpty { null }?.joinToString("\n")
    }
}
