package com.campuseats.storage.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 持久化通知短期收件箱（ADR-0017 两段式落团管线）：命中白名单的通知在采集段毫秒级入队，
 * 消费段由可恢复调度拉取执行。状态机 `PENDING → PROCESSING → DONE / FAILED`；
 * 已绑定来源原文保留 7 天，其他来源保留 48 小时，过期后原文删除，仅保留既有脱敏审计摘要。
 */
@Entity(
    tableName = "durable_inbox",
    indices = [
        Index(value = ["sourceKey"]),
        Index(value = ["status"]),
        Index(value = ["expiresAt"]),
    ],
)
data class DurableInboxEntity(
    @PrimaryKey val id: String,
    /** 发团来源会话键（群 / 客服 / 小程序标识），与既有捕获链路 `groupKey` 同口径。 */
    val sourceKey: String,
    /** 入队时唯一绑定的商家 id，未绑定或重名为 null。 */
    val merchantId: String?,
    /** 通知原始正文；TTL 到期后随整行删除。 */
    val rawBody: String,
    val receivedAt: Long,
    /** 见 [com.campuseats.storage.InboxStatus] 枚举名。 */
    val status: String,
    val retryCount: Int,
    /** 下次允许重试的时刻；无排队等待为 null。 */
    val nextRetryAt: Long?,
    /** 原文过期时刻。 */
    val expiresAt: Long,
    /** 渠道目标（小程序 / 群链接原始标识），可空。 */
    val channelTarget: String?,
    /** 消息由用户自己发出；监听链路回传前默认 false。 */
    val isOwnMessage: Boolean,
)

data class InboxBinding(val sourceName: String, val merchantId: String)

@Dao
interface DurableInboxDao {

    @Query("SELECT sourceName, merchantId FROM watch_sources")
    suspend fun listBindings(): List<InboxBinding>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DurableInboxEntity)

    @Query(
        "SELECT * FROM durable_inbox WHERE merchantId = :merchantId " +
            "AND receivedAt BETWEEN :since AND :now AND expiresAt > :now " +
            "ORDER BY receivedAt DESC, id DESC",
    )
    suspend fun recentForMerchant(merchantId: String, since: Long, now: Long): List<DurableInboxEntity>

    @Query("SELECT * FROM durable_inbox WHERE id = :id")
    suspend fun findById(id: String): DurableInboxEntity?

    /**
     * 拉取到点待消费条目：`PENDING` / `PROCESSING` 且退避时刻已到、尚未过期。
     * `PROCESSING` 用于进程崩溃恢复后续跑：重启时由仓储把悬挂的 `PROCESSING` 重置回 `PENDING`。
     */
    @Query(
        "SELECT * FROM durable_inbox " +
            "WHERE status IN ('PENDING', 'PROCESSING') " +
            "AND (nextRetryAt IS NULL OR nextRetryAt <= :now) " +
            "AND expiresAt > :now " +
            "ORDER BY receivedAt ASC LIMIT :limit",
    )
    suspend fun nextDue(now: Long, limit: Int): List<DurableInboxEntity>

    /**
     * 来源级滑动上下文窗口：取该来源 `receivedAt >= sinceEpochMillis` 且尚未过期的条目，
     * 按时间正序返回最多 [limit] 条；供托管批次拼接「历史上下文 + 本次新消息」。
     */
    @Query(
        "SELECT * FROM durable_inbox WHERE sourceKey = :sourceKey " +
            "AND receivedAt >= :sinceEpochMillis AND expiresAt > :nowEpochMillis " +
            "ORDER BY receivedAt ASC LIMIT :limit",
    )
    suspend fun listRecentBySource(
        sourceKey: String,
        sinceEpochMillis: Long,
        nowEpochMillis: Long,
        limit: Int,
    ): List<DurableInboxEntity>

    @Query("SELECT * FROM durable_inbox ORDER BY receivedAt DESC")
    fun observeAll(): Flow<List<DurableInboxEntity>>

    @Query("SELECT * FROM durable_inbox ORDER BY receivedAt DESC")
    suspend fun getAll(): List<DurableInboxEntity>

    @Query(
        "UPDATE durable_inbox SET status = :status, retryCount = :retryCount, " +
            "nextRetryAt = :nextRetryAt WHERE id = :id",
    )
    suspend fun updateStatus(id: String, status: String, retryCount: Int, nextRetryAt: Long?)

    /** 单条重新解析 / 首轮入队：回到 `PENDING`，清空重试计数与退避时刻。 */
    @Query("UPDATE durable_inbox SET status = 'PENDING', retryCount = 0, nextRetryAt = NULL WHERE id = :id")
    suspend fun resetPending(id: String)

    /** 进程重启恢复：上次崩溃时悬挂在 `PROCESSING` 的条目回到 `PENDING` 待续跑。 */
    @Query("UPDATE durable_inbox SET status = 'PENDING', retryCount = 0, nextRetryAt = NULL WHERE status = 'PROCESSING'")
    suspend fun resetInterruptedProcessing()

    /**
     * 已绑定来源的全部入库行（按接收时间倒序），供仓储按归一化来源名分组裁剪。
     * SQL 无法复用 Kotlin 的「去空白 + 转小写」口径，分组必须回到仓储层做。
     */
    @Query(
        "SELECT id, sourceKey FROM durable_inbox WHERE merchantId IS NOT NULL " +
            "ORDER BY receivedAt DESC, id DESC",
    )
    suspend fun boundRows(): List<BoundInboxRow>

    @Query("DELETE FROM durable_inbox WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    /** 过期原文清理：整行删除（含原始正文）；既有脱敏审计摘要不在本表，不受影响。 */
    @Query("DELETE FROM durable_inbox WHERE expiresAt <= :now")
    suspend fun deleteExpired(now: Long)
}

/** 已绑定来源的轻量行视图：只取裁剪所需的 id 与来源名。 */
data class BoundInboxRow(val id: String, val sourceKey: String)
