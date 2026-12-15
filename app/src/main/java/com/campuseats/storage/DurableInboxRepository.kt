package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.core.DAY_MILLIS
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.DurableInboxEntity
import com.campuseats.storage.db.DurableInboxDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/** 持久化收件箱条目状态机：`PENDING → PROCESSING → DONE / FAILED`。 */
enum class InboxStatus {
    PENDING,
    PROCESSING,
    DONE,
    FAILED,
}

/** 入队请求：采集段从通知快照提取的原始载荷，消费段原样回喂既有捕获链路。 */
data class InboxEnqueueRequest(
    val sourceKey: String,
    val messageId: String,
    val text: String,
    val epochMillis: Long,
    val channelTarget: String? = null,
    val isOwnMessage: Boolean = false,
)

/** 持久化收件箱条目的领域视图。 */
data class DurableInboxEntry(
    val id: String,
    val sourceKey: String,
    val merchantId: String?,
    val rawBody: String,
    val receivedAt: Long,
    val status: InboxStatus,
    val retryCount: Int,
    val nextRetryAt: Long?,
    val expiresAt: Long,
    val channelTarget: String?,
    val isOwnMessage: Boolean,
)

/**
 * 持久化短期队列仓储：入队 / 到点拉取 / 状态回写 / 退避重试 / 按来源清理原文。
 * 仓储只做持久化与状态机，不触碰网络、模型与系统调度；失败分类与退避策略在消费段编排。
 */
class DurableInboxRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
) {
    private val dao: DurableInboxDao = database.durableInboxDao()

    /** 仅唯一绑定的来源延长保留期。停用自动解析不解除绑定。 */
    suspend fun enqueue(request: InboxEnqueueRequest): DurableInboxEntry {
        val now = clock.nowEpochMillis()
        val receivedAt = request.epochMillis.takeIf { it > 0 } ?: now
        val key = BoundSourceMatcher.normalizeName(request.sourceKey)
        val merchantId = dao.listBindings().singleOrNull {
            key.isNotEmpty() && BoundSourceMatcher.normalizeName(it.sourceName) == key
        }?.merchantId
        val entity = DurableInboxEntity(
            id = UUID.randomUUID().toString(),
            sourceKey = request.sourceKey,
            merchantId = merchantId,
            rawBody = request.text,
            receivedAt = receivedAt,
            status = InboxStatus.PENDING.name,
            retryCount = 0,
            nextRetryAt = null,
            expiresAt = receivedAt + if (merchantId != null) BOUND_TTL_MILLIS else INBOX_TTL_MILLIS,
            channelTarget = request.channelTarget,
            isOwnMessage = request.isOwnMessage,
        )
        dao.upsert(entity)
        return entity.toDomain()
    }

    /** 拉取到点待消费条目（含崩溃恢复后续跑的悬挂条目）。 */
    suspend fun nextDue(now: Long, limit: Int = BATCH_LIMIT): List<DurableInboxEntry> =
        dao.nextDue(now, limit).map { it.toDomain() }

    suspend fun findById(id: String): DurableInboxEntry? =
        dao.findById(id)?.toDomain()

    /**
     * 来源级滑动上下文窗口：该来源最近 [windowMillis] 内尚未过期、按时间正序的最多 [limit] 条。
     * 消费段拼托管上下文时排除本次批次自身条目后作为「历史上下文」注入。
     */
    suspend fun listRecentBySource(
        sourceKey: String,
        now: Long,
        windowMillis: Long = CONTEXT_WINDOW_MILLIS,
        limit: Int = CONTEXT_MAX_MESSAGES,
    ): List<DurableInboxEntry> =
        dao.listRecentBySource(sourceKey, now - windowMillis, now, limit).map { it.toDomain() }

    /** 只读采集。重新核对当前绑定，避免已解绑或改绑的群继续出现在智能配置中。 */
    suspend fun listRecentForMerchant(merchantId: String): List<DurableInboxEntry> {
        val now = clock.nowEpochMillis()
        val keys = dao.listBindings().filter { it.merchantId == merchantId }
            .map { BoundSourceMatcher.normalizeName(it.sourceName) }.toSet()
        if (keys.isEmpty()) return emptyList()
        // 清理前也只采集各来源最新 80 条。
        val counts = mutableMapOf<String, Int>()
        return dao.recentForMerchant(merchantId, now - BOUND_TTL_MILLIS, now)
            .filter { row ->
                val key = BoundSourceMatcher.normalizeName(row.sourceKey)
                key in keys && counts.merge(key, 1, Int::plus)!! <= SOURCE_LIMIT
            }
            .asReversed().map { it.toDomain() }
    }

    fun observeRecentCounts(merchantId: String): Flow<Map<String, Int>> =
        database.invalidationTracker.createFlow("durable_inbox", "watch_sources").map {
            listRecentForMerchant(merchantId).filter { it.rawBody.isNotBlank() }
                .groupingBy { BoundSourceMatcher.normalizeName(it.sourceKey) }.eachCount()
        }

    suspend fun countRecentForMerchant(merchantId: String): Int =
        listRecentForMerchant(merchantId).size

    suspend fun markProcessing(id: String) {
        dao.updateStatus(id, InboxStatus.PROCESSING.name, 0, null)
    }

    suspend fun markDone(id: String) {
        dao.updateStatus(id, InboxStatus.DONE.name, 0, null)
    }

    suspend fun markFailed(id: String) {
        dao.updateStatus(id, InboxStatus.FAILED.name, 0, null)
    }

    /** 退避重试：记录已重试次数与下次允许重试时刻。 */
    suspend fun markRetry(id: String, retryCount: Int, nextRetryAt: Long) {
        dao.updateStatus(id, InboxStatus.PENDING.name, retryCount, nextRetryAt)
    }

    /** 单条重新解析：回到 `PENDING`，清空重试计数与退避时刻。 */
    suspend fun resetPending(id: String) {
        dao.resetPending(id)
    }

    /** 进程启动恢复：悬挂 `PROCESSING` 回 `PENDING`，并清理过期原文。 */
    suspend fun recover() {
        dao.resetInterruptedProcessing()
        purgeExpired(clock.nowEpochMillis())
    }

    /** 删除 `expiresAt <= now` 的过期条目（整行含原文）。 */
    suspend fun purgeExpired(now: Long) {
        dao.deleteExpired(now)
        trimBoundSources()
    }

    /**
     * 单源 80 条上限：按绑定/读取同一套归一化来源名分组，避免 `Bobo` 与 `BOBO`
     * 这类大小写 / 空白变体各自占一份额度。行已按接收时间倒序，超出的旧行直接删除。
     */
    private suspend fun trimBoundSources() {
        val overflow = mutableListOf<String>()
        val seen = mutableMapOf<String, Int>()
        dao.boundRows().forEach { row ->
            val key = BoundSourceMatcher.normalizeName(row.sourceKey)
            if (key.isEmpty()) return@forEach
            if (seen.merge(key, 1, Int::plus)!! > SOURCE_LIMIT) overflow += row.id
        }
        overflow.chunked(500).forEach { dao.deleteByIds(it) }
    }

    fun observeAll(): Flow<List<DurableInboxEntry>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    private fun DurableInboxEntity.toDomain(): DurableInboxEntry = DurableInboxEntry(
        id = id,
        sourceKey = sourceKey,
        merchantId = merchantId,
        rawBody = rawBody,
        receivedAt = receivedAt,
        status = InboxStatus.valueOf(status),
        retryCount = retryCount,
        nextRetryAt = nextRetryAt,
        expiresAt = expiresAt,
        channelTarget = channelTarget,
        isOwnMessage = isOwnMessage,
    )

    companion object {
        private const val SOURCE_LIMIT = 80
        private const val BOUND_TTL_MILLIS = 7 * DAY_MILLIS
        /** 未绑定或归属不明的通知原文只保留 48 小时。 */
        const val INBOX_TTL_MILLIS: Long = 2 * DAY_MILLIS
        const val BATCH_LIMIT = 20

        /** 托管滑动上下文窗口：近 30 分钟内历史通知参与拼上下文。 */
        const val CONTEXT_WINDOW_MILLIS: Long = 30 * 60_000L

        /** 单次托管上下文最多纳入的历史通知条数。 */
        const val CONTEXT_MAX_MESSAGES = 8
    }
}
