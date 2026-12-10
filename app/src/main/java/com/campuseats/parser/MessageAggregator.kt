package com.campuseats.parser

/**
 * 同一白名单群 90 秒滑动窗口连续消息聚合（样本形态 B）：
 * 无时间的小程序卡片与紧随其后的 `@所有人` 时间正文合并为单一载荷再解析，避免拆成两条残缺记录。
 * 纯 Kotlin，零 Android 依赖；时钟经消息时间戳注入，便于 JVM 确定性测试。
 */
class MessageAggregator(
    private val windowMillis: Long = DEFAULT_WINDOW_MILLIS,
) {
    data class IncomingMessage(
        val groupKey: String,
        val messageId: String,
        val text: String,
        val epochMillis: Long,
        val imageUri: String? = null,
    )

    data class AggregatedPayload(
        val groupKey: String,
        val text: String,
        val messageIds: List<String>,
        val firstMillis: Long,
        val lastMillis: Long,
        val imageUri: String?,
        val merged: Boolean,
    )

    private val pending = mutableMapOf<String, AggregatedPayload>()

    /**
     * 纳入一条消息。与同群上一条在窗口内则合并；否则另起一条载荷。
     * 返回当前应参与解析的聚合载荷。
     */
    fun ingest(message: IncomingMessage): AggregatedPayload {
        val previous = pending[message.groupKey]
        if (previous != null && message.epochMillis - previous.lastMillis <= windowMillis) {
            val merged = previous.copy(
                text = listOf(previous.text, message.text)
                    .filter { it.isNotBlank() }
                    .joinToString(separator = "\n"),
                messageIds = previous.messageIds + message.messageId,
                lastMillis = message.epochMillis,
                imageUri = message.imageUri ?: previous.imageUri,
                merged = true,
            )
            pending[message.groupKey] = merged
            return merged
        }
        val fresh = AggregatedPayload(
            groupKey = message.groupKey,
            text = message.text,
            messageIds = listOf(message.messageId),
            firstMillis = message.epochMillis,
            lastMillis = message.epochMillis,
            imageUri = message.imageUri,
            merged = false,
        )
        pending[message.groupKey] = fresh
        return fresh
    }

    /** 丢弃某来源挂起的载荷：被判定为噪声的消息不得把正文并入窗口内后续开团消息。 */
    fun evict(groupKey: String) {
        pending.remove(groupKey)
    }

    /** 清理窗口外仍挂起的载荷（后台轮询 / 服务重启兜底用）。 */
    fun drainExpired(now: Long): List<AggregatedPayload> {
        val expired = pending.entries
            .filter { now - it.value.lastMillis > windowMillis }
            .map { it.value }
        expired.forEach { pending.remove(it.groupKey) }
        return expired
    }

    companion object {
        const val DEFAULT_WINDOW_MILLIS = 90_000L
    }
}
