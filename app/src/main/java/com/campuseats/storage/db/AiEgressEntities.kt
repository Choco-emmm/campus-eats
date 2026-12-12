package com.campuseats.storage.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import com.campuseats.parser.TokenUsage
import kotlinx.coroutines.flow.Flow

/**
 * 一次发往外部模型的审计记录（ADR-0015）：7 天滚动，记录时间、功能模块、来源标识、
 * 是否脱敏、外发文本摘要、模型判定结果与本次 Token 消耗。
 */
@Entity(
    tableName = "ai_egress_audit_logs",
    indices = [Index(value = ["createdAtEpochMillis"])],
)
data class AiEgressAuditLogEntity(
    @PrimaryKey val id: String,
    val createdAtEpochMillis: Long,
    /** [com.campuseats.parser.AiModule] 的枚举名。 */
    val module: String,
    val sourceLabel: String?,
    val redacted: Boolean,
    /** 外发文本摘要；图片直传只记占位说明。 */
    val summary: String?,
    /** [com.campuseats.storage.AiEgressOutcome] 的枚举名。 */
    val outcome: String,
    /** 模型判定结果 / 响应摘要，失败时记异常简述。 */
    val modelResult: String?,
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int,
)

@Dao
interface AiEgressAuditDao {

    @Query("SELECT * FROM ai_egress_audit_logs ORDER BY createdAtEpochMillis DESC")
    fun observeAll(): Flow<List<AiEgressAuditLogEntity>>

    @Query("SELECT * FROM ai_egress_audit_logs ORDER BY createdAtEpochMillis DESC")
    suspend fun getAll(): List<AiEgressAuditLogEntity>

    @Insert
    suspend fun upsert(entity: AiEgressAuditLogEntity)

    @Query("DELETE FROM ai_egress_audit_logs WHERE createdAtEpochMillis < :cutoffEpochMillis")
    suspend fun deleteOlderThan(cutoffEpochMillis: Long)

    @Query("DELETE FROM ai_egress_audit_logs")
    suspend fun clearAll()
}

/** 按次累计的 Token 用量记录（ADR-0015），按功能维度聚合今日 / 本月；不随 7 天审计窗口清理。 */
@Entity(
    tableName = "ai_token_usage_records",
    indices = [Index(value = ["epochMillis"]), Index(value = ["module"])],
)
data class AiTokenUsageEntity(
    @PrimaryKey val id: String,
    val epochMillis: Long,
    /** [com.campuseats.parser.AiModule] 的枚举名。 */
    val module: String,
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int,
)

@Dao
interface AiTokenUsageDao {

    @Insert
    suspend fun insert(entity: AiTokenUsageEntity)

    @Query("SELECT * FROM ai_token_usage_records WHERE epochMillis >= :fromEpochMillis AND epochMillis < :toEpochMillis")
    suspend fun recordsBetween(
        fromEpochMillis: Long,
        toEpochMillis: Long,
    ): List<AiTokenUsageEntity>
}

/** 审计记录的模型判定结果口径。 */
enum class AiEgressOutcome {
    /** 外部模型调用成功并返回内容。 */
    SUCCESS,

    /** 传输 / 解析失败，主流程按降级路径处理。 */
    FAILURE,
}

/** 审计日志的领域视图。 */
data class AiEgressAuditLog(
    val id: String,
    val createdAtEpochMillis: Long,
    val module: com.campuseats.parser.AiModule,
    val sourceLabel: String?,
    val redacted: Boolean,
    val summary: String?,
    val outcome: AiEgressOutcome,
    val modelResult: String?,
    val usage: TokenUsage,
)
