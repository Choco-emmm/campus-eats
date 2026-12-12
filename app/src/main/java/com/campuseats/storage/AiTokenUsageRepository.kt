package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.parser.AiModule
import com.campuseats.parser.TokenUsage
import com.campuseats.storage.db.AiTokenUsageEntity
import com.campuseats.storage.db.CampusEatsDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.util.UUID

/**
 * 本地 Token 用量统计仓储（ADR-0015）：按次累计 `usage`，按「今日 / 本月」× 功能维度聚合；
 * 缺 `usage` 记 0。用量记录不随 7 天审计窗口清理。
 */
class AiTokenUsageRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
) {
    private val dao = database.aiTokenUsageDao()

    suspend fun record(
        module: AiModule,
        usage: TokenUsage,
        epochMillis: Long = clock.nowEpochMillis(),
    ) {
        dao.insert(
            AiTokenUsageEntity(
                id = UUID.randomUUID().toString(),
                epochMillis = epochMillis,
                module = module.name,
                promptTokens = usage.promptTokens,
                completionTokens = usage.completionTokens,
                totalTokens = usage.totalTokens,
            ),
        )
    }

    /** 今日各功能维度的 Token 累计。 */
    fun observeTodayByModule(): Flow<Map<AiModule, TokenUsage>> = flow {
        val today = clock.today()
        val zone = clock.zoneId()
        val from = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        emit(aggregate(dao.recordsBetween(from, to)))
    }

    /** 本月各功能维度的 Token 累计。 */
    fun observeMonthByModule(): Flow<Map<AiModule, TokenUsage>> = flow {
        val today = clock.today()
        val zone = clock.zoneId()
        val from = today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = today.plusMonths(1).withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        emit(aggregate(dao.recordsBetween(from, to)))
    }

    private fun aggregate(rows: List<AiTokenUsageEntity>): Map<AiModule, TokenUsage> = rows
        .groupBy { row -> runCatching { AiModule.valueOf(row.module) }.getOrDefault(AiModule.MANUAL_TEXT) }
        .mapValues { (_, moduleRows) ->
            TokenUsage(
                promptTokens = moduleRows.sumOf { it.promptTokens },
                completionTokens = moduleRows.sumOf { it.completionTokens },
                totalTokens = moduleRows.sumOf { it.totalTokens },
            )
        }
}
