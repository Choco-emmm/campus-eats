package com.campuseats.capture

import com.campuseats.core.Clock
import com.campuseats.notify.HostedBatchMessage
import com.campuseats.notify.HostedBatchRequest
import com.campuseats.notify.NotificationCaptureSink
import com.campuseats.notify.NotificationInboxEnqueuer
import com.campuseats.parser.ParseMode
import com.campuseats.storage.BoundSourceMatch
import com.campuseats.storage.CaptureAuditLogRepository
import com.campuseats.storage.DurableInboxEntry
import com.campuseats.storage.DurableInboxRepository
import com.campuseats.storage.InboxEnqueueRequest
import com.campuseats.storage.WatchSourceRepository
import kotlinx.coroutines.flow.Flow

/**
 * 持久化收件箱消费段编排：拉取到点条目 → 回喂既有捕获链路 → 成功落库 / 退避重试 / 超限降级本地兜底。
 *
 * 恢复语义：进程重启后 [recover] 把悬挂 `PROCESSING` 重置回 `PENDING` 并清理过期原文，
 * 未完成条目随首轮扫描自动续跑；断网 / 超时 / 429 按指数退避重试，超过上限标记 `FAILED`
 * 并无感降级本地规则识别兜底，不丢消息、不崩。
 */
class DurableInboxConsumerService(
    private val inbox: DurableInboxRepository,
    private val sink: NotificationCaptureSink,
    private val scheduler: DurableInboxScheduler,
    private val clock: Clock,
    private val auditRepository: CaptureAuditLogRepository,
    /** 发团来源绑定判定接缝：识别已绑定且开启 AI 托管的来源，走批次托管链路。 */
    private val watchSources: WatchSourceRepository? = null,
    private val maxRetries: Int = DEFAULT_MAX_RETRIES,
    private val backoffBaseMillis: Long = DEFAULT_BACKOFF_BASE_MILLIS,
    private val backoffMaxMillis: Long = DEFAULT_BACKOFF_MAX_MILLIS,
) : NotificationInboxEnqueuer {

    /** 采集段入队：写持久化队列并触发一次防抖扫描；不等网络 / 模型响应。 */
    override suspend fun enqueue(request: InboxEnqueueRequest) {
        inbox.enqueue(request)
        scheduler.scheduleScan(ENQUEUE_DEBOUNCE_MILLIS)
    }

    /** 进程启动恢复：悬挂条目回 `PENDING`、清理过期原文，触发首轮扫描。 */
    suspend fun recover() {
        inbox.recover()
        scheduler.recoverAndSchedule()
    }

    /** 暴露给日志页的收件箱观察流（待处理 / 重试 / 失败条目）。 */
    fun observeInbox(): Flow<List<DurableInboxEntry>> = inbox.observeAll()

    /** 单条重新解析：重置回 `PENDING` 并立即触发消费扫描。 */
    suspend fun resubmit(id: String) {
        inbox.resetPending(id)
        scheduler.scheduleScan(IMMEDIATE_SCAN_MILLIS)
    }

    /** 拉取到点批次：已绑定 AI 托管来源按来源聚合走批次托管链路，其余逐条回喂既有捕获链路；单条失败被隔离，不影响其余条目。 */
    suspend fun processDue() {
        val now = clock.nowEpochMillis()
        inbox.purgeExpired(now)
        val due = inbox.nextDue(now)
        val bySource = due.groupBy { it.sourceKey }
        bySource.values.forEach { entries ->
            val watch = watchSources?.resolveBound(entries.first().sourceKey)
                ?.let { (it as? BoundSourceMatch.Bound)?.source }
            if (watch != null && watch.parseMode == ParseMode.AI_HOSTED) {
                runHostedBatch(entries, now)
            } else {
                entries.forEach { runCatching { processOne(it) } }
            }
        }
    }

    /**
     * 托管批次落地：拼接来源近 30 分钟内最多 8 条未过期历史消息作为上下文，连同本次新消息
     * 一次性交给托管执行链路按顺序执行 `actions[]`。批次成功后整批标记完成；失败按既有
     * 退避 / 超限降级策略逐条隔离处理，不丢消息。
     */
    private suspend fun runHostedBatch(entries: List<DurableInboxEntry>, now: Long) {
        val sourceKey = entries.first().sourceKey
        val currentIds = entries.map { it.id }.toSet()
        val history = inbox.listRecentBySource(sourceKey, now)
            .filter { it.id !in currentIds }
            .map { it.toMessage() }
        val request = HostedBatchRequest(
            sourceKey = sourceKey,
            current = entries.map { it.toMessage() },
            history = history,
        )
        try {
            val outcome = sink.ingestHostedBatch(request)
            entries.forEach { writeAudit(it, outcome, rejectReason = null) }
            entries.forEach { inbox.markDone(it.id) }
        } catch (t: Throwable) {
            entries.forEach { handleFailure(it, t) }
        }
    }

    private suspend fun processOne(entry: DurableInboxEntry) {
        inbox.markProcessing(entry.id)
        try {
            val outcome = sink.ingestNotification(
                groupKey = entry.sourceKey,
                messageId = entry.id,
                text = entry.rawBody,
                epochMillis = entry.receivedAt,
                channelTarget = entry.channelTarget,
                isOwnMessage = entry.isOwnMessage,
            )
            when (outcome) {
                GroupBuyCaptureOutcome.Ignored -> {
                    inbox.markDone(entry.id)
                    return
                }
                GroupBuyCaptureOutcome.FulfillmentIgnored ->
                    writeAudit(entry, outcome, rejectReason = "纯履约到货 / 存柜通知")
                else -> writeAudit(entry, outcome, rejectReason = null)
            }
            inbox.markDone(entry.id)
        } catch (t: Throwable) {
            handleFailure(entry, t)
        }
    }

    private suspend fun handleFailure(entry: DurableInboxEntry, t: Throwable) {
        if (RetryPolicy.isRetryable(t) && entry.retryCount < maxRetries) {
            val retryCount = entry.retryCount + 1
            val nextAt = clock.nowEpochMillis() + backoffMillis(retryCount)
            inbox.markRetry(entry.id, retryCount, nextAt)
            return
        }
        // 超限或不可重试：标记 FAILED，降级本地规则兜底再跑一次，不丢消息。
        inbox.markFailed(entry.id)
        val fallbackOutcome = runCatching {
            sink.ingestNotification(
                groupKey = entry.sourceKey,
                messageId = entry.id,
                text = entry.rawBody,
                epochMillis = entry.receivedAt,
                channelTarget = entry.channelTarget,
                isOwnMessage = entry.isOwnMessage,
            )
        }.getOrNull()
        writeAudit(entry, fallbackOutcome, rejectReason = t.message)
    }

    private suspend fun writeAudit(
        entry: DurableInboxEntry,
        outcome: GroupBuyCaptureOutcome?,
        rejectReason: String?,
    ) {
        val leadId = (outcome as? GroupBuyCaptureOutcome.LeadCreated)?.lead?.id
        val activityId = when (outcome) {
            is GroupBuyCaptureOutcome.AutoPromoted -> outcome.activities.firstOrNull()?.id
            is GroupBuyCaptureOutcome.ClosedExisting -> outcome.activities.firstOrNull()?.id
            is GroupBuyCaptureOutcome.CutoffUpdated -> outcome.activity.id
            else -> null
        }
        val hit = when (outcome) {
            is GroupBuyCaptureOutcome.LeadCreated -> outcome.hit
            is GroupBuyCaptureOutcome.AutoPromoted -> outcome.hit
            else -> null
        }
        val outcomeLabel = when (outcome) {
            null -> FAILED_OUTCOME
            GroupBuyCaptureOutcome.FulfillmentIgnored -> "Ignored"
            else -> outcome::class.simpleName ?: UNKNOWN_OUTCOME
        }
        auditRepository.record(
            sourceName = null,
            channelId = null,
            title = entry.sourceKey,
            bodyPreview = entry.rawBody,
            outcome = outcomeLabel,
            cleaned = false,
            leadId = leadId,
            activityId = activityId,
            rejectReason = rejectReason,
            hitKeyword = hit?.keyword,
            hitOrigin = hit?.origin?.name,
        )
    }

    /** 指数退避：base · 2^(retryCount-1)，封顶 [backoffMaxMillis]。 */
    private fun backoffMillis(retryCount: Int): Long {
        val shift = (retryCount - 1).coerceIn(0, 10)
        return (backoffBaseMillis * (1L shl shift)).coerceAtMost(backoffMaxMillis)
    }

    private fun DurableInboxEntry.toMessage(): HostedBatchMessage = HostedBatchMessage(
        id = id,
        text = rawBody,
        epochMillis = receivedAt,
        channelTarget = channelTarget,
        isOwnMessage = isOwnMessage,
    )

    companion object {
        const val DEFAULT_MAX_RETRIES = 3
        const val DEFAULT_BACKOFF_BASE_MILLIS = 5_000L
        const val DEFAULT_BACKOFF_MAX_MILLIS = 5 * 60_000L
        const val ENQUEUE_DEBOUNCE_MILLIS = 1_000L
        const val IMMEDIATE_SCAN_MILLIS = 0L
        const val FAILED_OUTCOME = "Failed"
        const val UNKNOWN_OUTCOME = "Unknown"
    }
}
