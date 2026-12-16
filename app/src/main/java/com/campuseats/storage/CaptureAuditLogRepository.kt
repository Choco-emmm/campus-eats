package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.parser.Redactor
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.CaptureAuditLogEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * 一条本地捕获审计记录。
 */
data class CaptureAuditLog(
    val id: String,
    val sourceName: String?,
    val channelId: String?,
    val title: String?,
    val bodyPreview: String?,
    val outcome: String,
    val cleaned: Boolean,
    val leadId: String?,
    val activityId: String?,
    val rejectReason: String?,
    val hitKeyword: String? = null,
    val hitOrigin: String? = null,
    val createdAtEpochMillis: Long,
)

/**
 * 审计日志仓库：写入即按 `Clock` 滚动清理超过 7 天的记录；提供一键清空。
 * 清理规则基于可注入的 [Clock]，单测可推进时间验证过期淘汰。
 */
class CaptureAuditLogRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
) {
    private val dao = database.captureAuditLogDao()

    /** 只追溯自动开团，后续截单和结团日志不是创建来源。 */
    suspend fun findLatestByActivityId(activityId: String): CaptureAuditLog? =
        dao.findLatestByActivityId(activityId)
            ?.takeIf { it.createdAtEpochMillis >= clock.nowEpochMillis() - RETENTION_DAYS * DAY_MILLIS }
            ?.toDomain()

    /**
     * 捕获日志只展示真正落库的结果；旧版本写入的 `Rejected` 行不再展示，
     * 避免升级后把已被策略丢弃的私聊正文重新翻出来（随 7 天保留窗口自然过期）。
     */
    fun observeLogs(): Flow<List<CaptureAuditLog>> = dao.observeAll().map { rows ->
        rows.filter { it.outcome != LEGACY_REJECTED_OUTCOME }.map { it.toDomain() }
    }

    suspend fun record(
        sourceName: String?,
        channelId: String?,
        title: String?,
        bodyPreview: String?,
        outcome: String,
        cleaned: Boolean,
        leadId: String? = null,
        activityId: String? = null,
        rejectReason: String? = null,
        hitKeyword: String? = null,
        hitOrigin: String? = null,
    ): CaptureAuditLog {
        val now = clock.nowEpochMillis()
        val entity = CaptureAuditLogEntity(
            id = UUID.randomUUID().toString(),
            sourceName = sourceName,
            channelId = channelId,
            title = title?.trim()?.takeIf { it.isNotEmpty() },
            // 审计摘要在写入时即脱敏（手机号 / 订单号 / 收货地址 / 宿舍号等），
            // 48h 收件箱原文清理后，审计表只保留不可还原的脱敏摘要。
            bodyPreview = bodyPreview
                ?.let { Redactor.redact(it).redactedText.trim() }
                ?.take(BODY_PREVIEW_MAX_LENGTH),
            outcome = outcome,
            cleaned = cleaned,
            leadId = leadId,
            activityId = activityId,
            rejectReason = rejectReason,
            hitKeyword = hitKeyword,
            hitOrigin = hitOrigin,
            createdAtEpochMillis = now,
        )
        dao.upsert(entity)
        pruneExpired()
        return entity.toDomain()
    }

    /** 删除早于 7 天保留窗口的审计记录。 */
    suspend fun pruneExpired() {
        val cutoff = clock.nowEpochMillis() - RETENTION_DAYS * DAY_MILLIS
        dao.deleteOlderThan(cutoff)
    }

    /**
     * 清理旧版本写入的 `Rejected` 行：这些行可能含普通私聊正文，
     * 与「私聊不落日志」的隐私边界冲突，升级后应尽快从本机抹掉。
     */
    suspend fun purgeLegacyRejections() {
        dao.deleteByOutcome(LEGACY_REJECTED_OUTCOME)
    }

    suspend fun clearAll() {
        dao.clearAll()
    }

    private fun CaptureAuditLogEntity.toDomain(): CaptureAuditLog = CaptureAuditLog(
        id = id,
        sourceName = sourceName,
        channelId = channelId,
        title = title,
        bodyPreview = bodyPreview,
        outcome = outcome,
        cleaned = cleaned,
        leadId = leadId,
        activityId = activityId,
        rejectReason = rejectReason,
        hitKeyword = hitKeyword,
        hitOrigin = hitOrigin,
        createdAtEpochMillis = createdAtEpochMillis,
    )

    companion object {
        const val RETENTION_DAYS = 7
        private const val DAY_MILLIS = 24 * 60 * 60_000L
        private const val BODY_PREVIEW_MAX_LENGTH = 120
        private const val LEGACY_REJECTED_OUTCOME = "Rejected"
    }
}
