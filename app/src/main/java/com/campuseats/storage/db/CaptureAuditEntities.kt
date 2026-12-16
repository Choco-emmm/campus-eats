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
 * #18 本地滚动捕获审计日志：记录每条进入监听管线的通知来源、渠道、是否清理、
 * 关联线索 / 活动 id 与拒绝原因；保留 7 天，支持一键清空（ADR-0002 防误清底线）。
 */
@Entity(
    tableName = "capture_audit_logs",
    indices = [Index(value = ["createdAtEpochMillis"])],
)
data class CaptureAuditLogEntity(
    @PrimaryKey val id: String,
    /** [com.campuseats.notify.NotifySource] 名称；未知平台拒绝时为 null。 */
    val sourceName: String?,
    val channelId: String?,
    val title: String?,
    val bodyPreview: String?,
    /** 编排结果简述：AutoPromoted / LeadCreated / ClosedExisting / Ignored / Rejected / Failed。 */
    val outcome: String,
    val cleaned: Boolean,
    val leadId: String?,
    val activityId: String?,
    val rejectReason: String?,
    /** 命中的词（可解释审计）；未命中为 null。 */
    val hitKeyword: String? = null,
    /** 命中词来源词表：GLOBAL / GROUP。 */
    val hitOrigin: String? = null,
    val createdAtEpochMillis: Long,
)

@Dao
interface CaptureAuditLogDao {

    @Query("SELECT * FROM capture_audit_logs WHERE activityId = :activityId AND outcome = 'AutoPromoted' ORDER BY createdAtEpochMillis DESC, rowid DESC LIMIT 1")
    suspend fun findLatestByActivityId(activityId: String): CaptureAuditLogEntity?

    @Query("SELECT * FROM capture_audit_logs ORDER BY createdAtEpochMillis DESC")
    fun observeAll(): Flow<List<CaptureAuditLogEntity>>

    @Query("SELECT * FROM capture_audit_logs ORDER BY createdAtEpochMillis DESC")
    suspend fun getAll(): List<CaptureAuditLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CaptureAuditLogEntity)

    @Query("DELETE FROM capture_audit_logs WHERE createdAtEpochMillis < :cutoffEpochMillis")
    suspend fun deleteOlderThan(cutoffEpochMillis: Long)

    @Query("DELETE FROM capture_audit_logs WHERE outcome = :outcome")
    suspend fun deleteByOutcome(outcome: String)

    @Query("DELETE FROM capture_audit_logs")
    suspend fun clearAll()
}
