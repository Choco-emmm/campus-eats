package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.core.DAY_MILLIS
import com.campuseats.parser.AiModule
import com.campuseats.parser.TokenUsage
import com.campuseats.storage.db.AiEgressAuditLogEntity
import com.campuseats.storage.db.AiEgressAuditLog
import com.campuseats.storage.db.AiEgressOutcome
import com.campuseats.storage.db.CampusEatsDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * AI 外发审计日志仓储（ADR-0015）：每次外部模型调用写一条 7 天滚动记录；
 * 写入或启动时清理超过保留期的记录，设置页可查看、可一键清空。
 */
class AiEgressAuditRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
) {
    private val dao = database.aiEgressAuditDao()

    fun observeLogs(): Flow<List<AiEgressAuditLog>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    /** 记录一次外发调用，并顺手清理超过 7 天的旧记录。 */
    suspend fun record(
        module: AiModule,
        sourceLabel: String?,
        redacted: Boolean,
        summary: String?,
        outcome: AiEgressOutcome,
        modelResult: String?,
        usage: TokenUsage,
    ) {
        dao.upsert(
            AiEgressAuditLogEntity(
                id = UUID.randomUUID().toString(),
                createdAtEpochMillis = clock.nowEpochMillis(),
                module = module.name,
                sourceLabel = sourceLabel,
                redacted = redacted,
                summary = summary,
                outcome = outcome.name,
                modelResult = modelResult,
                promptTokens = usage.promptTokens,
                completionTokens = usage.completionTokens,
                totalTokens = usage.totalTokens,
            ),
        )
        pruneExpired()
    }

    /** 清理所有早于 7 天前的审计记录。 */
    suspend fun pruneExpired() {
        val cutoff = clock.nowEpochMillis() - RETENTION_DAYS * DAY_MILLIS
        dao.deleteOlderThan(cutoff)
    }

    /** 一键清空全部审计记录。 */
    suspend fun clearAll() {
        dao.clearAll()
    }

    private fun AiEgressAuditLogEntity.toDomain(): AiEgressAuditLog = AiEgressAuditLog(
        id = id,
        createdAtEpochMillis = createdAtEpochMillis,
        module = runCatching { AiModule.valueOf(module) }.getOrDefault(AiModule.MANUAL_TEXT),
        sourceLabel = sourceLabel,
        redacted = redacted,
        summary = summary,
        outcome = runCatching { AiEgressOutcome.valueOf(outcome) }.getOrDefault(AiEgressOutcome.FAILURE),
        modelResult = modelResult,
        usage = TokenUsage(
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            totalTokens = totalTokens,
        ),
    )

    companion object {
        const val RETENTION_DAYS: Long = 7
    }
}
