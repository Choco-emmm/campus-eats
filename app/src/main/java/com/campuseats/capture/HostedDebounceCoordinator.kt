package com.campuseats.capture

import com.campuseats.core.Clock
import com.campuseats.storage.WatchSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 一条托管批次在入队时绑定的来源快照：批次到点后按该快照自身的来源配置处理，
 * 多来源同时到点时互不串用配置（解析方式、商家、取餐点）。
 */
data class HostedSourceContext(
    val watch: WatchSource,
    val channelTarget: String?,
    val isOwnMessage: Boolean,
)

/** 已到点待落地的托管批次：来源键 + 入队快照 + 合并前的连发消息。 */
data class HostedBatchEntry(
    val sourceKey: String,
    val context: HostedSourceContext,
    val messages: List<String>,
)

/**
 * 来源级短静默防抖合批的纯状态协调器：只负责缓冲同来源连发消息、计算静默 / 强制截止时刻，
 * 不持有调度协程。到点触发由注入的 [HostedBatchScheduler] 排程；批次动作在调用方协程内执行，
 * 便于单测用虚拟时钟 / 假调度器驱动，不做真实等待。
 *
 * 口径：同来源 [debounceMillis] 无新消息即合批触发；持续来消息最迟 [maxWaitMillis] 强制触发。
 */
class HostedDebounceCoordinator(
    private val clock: Clock,
    private val debounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS,
    private val maxWaitMillis: Long = DEFAULT_MAX_WAIT_MILLIS,
) {
    private val mutex = Mutex()
    private val pending = mutableMapOf<String, PendingBatch>()

    private class PendingBatch(
        val context: HostedSourceContext,
        val firstMillis: Long,
        var lastMillis: Long,
        val messages: MutableList<String>,
    )

    /** 纳入一条来源消息；返回下一次应触发的延迟（毫秒），供调度端口重排。 */
    suspend fun offer(
        sourceKey: String,
        message: String,
        context: HostedSourceContext,
        now: Long,
    ): Long = mutex.withLock {
        val existing = pending[sourceKey]
        if (existing != null) {
            existing.messages += message
            existing.lastMillis = now
        } else {
            pending[sourceKey] = PendingBatch(context, now, now, mutableListOf(message))
        }
        requireNotNull(computeDelay(pending[sourceKey]!!, now))
    }

    /** 距离下一次静默 / 强制截止的剩余毫秒；无待处理批次返回 null。 */
    suspend fun nextDelayMillis(sourceKey: String, now: Long): Long? = mutex.withLock {
        pending[sourceKey]?.let { computeDelay(it, now) }
    }

    private fun computeDelay(batch: PendingBatch, now: Long): Long? {
        val silenceAt = batch.lastMillis + debounceMillis
        val deadlineAt = batch.firstMillis + maxWaitMillis
        val wakeAt = minOf(silenceAt, deadlineAt)
        return (wakeAt - now).coerceAtLeast(0)
    }

    /** 取出并移除所有已到点批次（静默到期或最迟强制到期）；未到点保留在缓冲中。 */
    suspend fun takeDue(now: Long): List<HostedBatchEntry> = mutex.withLock {
        val due = pending.entries.filter { (_, batch) ->
            now >= batch.lastMillis + debounceMillis || now >= batch.firstMillis + maxWaitMillis
        }
        due.map { (key, batch) ->
            pending.remove(key)
            HostedBatchEntry(key, batch.context, batch.messages.toList())
        }
    }

    /** 当前待处理来源数，仅供测试观测。 */
    suspend fun pendingCount(): Int = mutex.withLock { pending.size }

    companion object {
        const val DEFAULT_DEBOUNCE_MILLIS = 15_000L
        const val DEFAULT_MAX_WAIT_MILLIS = 30_000L
    }
}
