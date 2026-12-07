package com.campuseats.notify

import com.campuseats.capture.GroupBuyCaptureOutcome
import com.campuseats.core.Clock
import com.campuseats.storage.CaptureAuditLogRepository
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.flow.first

/**
 * 一条通知经过监听管线后的处理结果。
 */
data class NotificationHandleResult(
    val decision: ChannelDecision,
    val outcome: GroupBuyCaptureOutcome?,
    /** 是否已调用端口清理该通知（仅在全部防误清红线通过后为 true）。 */
    val cleaned: Boolean,
)

/**
 * 通知监听编排（Spec #18）：渠道策略判定 → 入库管线 → 审计落盘 → 防误清红线 → 按需清理。
 *
 * 红线顺序（不可颠倒）：
 * 1. 先 [NotificationCaptureSink.ingestNotification] 落盘（线索 / 活动 / 停接联动）；
 * 2. 写本地 7 天滚动审计日志；
 * 3. 全部红线通过后才经 [NotificationGateway.cancel] 清理通知；
 * 任一环节失败 / 异常一律不清。
 */
class NotificationCaptureOrchestrator(
    private val sink: NotificationCaptureSink,
    private val auditRepository: CaptureAuditLogRepository,
    private val preferences: UserPreferencesRepository,
    private val gateway: NotificationGateway,
    private val clock: Clock,
    private val policy: NotificationChannelPolicy = NotificationChannelPolicy(),
) {

    suspend fun handle(snapshot: NotificationSnapshot): NotificationHandleResult {
        val prefs = preferences.observePreferences().first()
        val decision = policy.decide(snapshot, prefs.toNotificationWhitelist())

        when (decision) {
            is ChannelDecision.Rejected -> {
                auditRepository.record(
                    sourceName = null,
                    channelId = snapshot.channelId,
                    title = snapshot.title,
                    bodyPreview = snapshot.text,
                    outcome = REJECTED_OUTCOME,
                    cleaned = false,
                    rejectReason = decision.reason.name,
                )
                return NotificationHandleResult(decision, outcome = null, cleaned = false)
            }

            is ChannelDecision.Accepted -> {
                val groupKey = decision.matchedName.ifBlank { snapshot.title ?: snapshot.key }
                // 标题是会话名（群名 / 客服名 / 小程序名），只用于白名单与审计；
                // 解析入库只取通知正文，避免会话名污染候选商家名提取。
                val rawBody = snapshot.text?.trim().orEmpty().ifEmpty { snapshot.title.orEmpty() }
                val bodyText = policy.stripFoldedPrefix(rawBody)
                val outcome = try {
                    sink.ingestNotification(
                        groupKey = groupKey,
                        messageId = snapshot.key,
                        text = bodyText,
                        epochMillis = snapshot.postTimeMillis,
                        channelTarget = decision.channelTarget,
                    )
                } catch (t: Throwable) {
                    // 写库 / 解析异常：绝不清；尽力落一条失败审计。
                    runCatching {
                        auditRepository.record(
                            sourceName = decision.source.name,
                            channelId = snapshot.channelId,
                            title = snapshot.title,
                            bodyPreview = snapshot.text,
                            outcome = FAILED_OUTCOME,
                            cleaned = false,
                            rejectReason = t.message,
                        )
                    }
                    return NotificationHandleResult(decision, outcome = null, cleaned = false)
                }

                val persisted = outcome is GroupBuyCaptureOutcome.AutoPromoted ||
                    outcome is GroupBuyCaptureOutcome.LeadCreated ||
                    outcome is GroupBuyCaptureOutcome.ClosedExisting
                val leadId = (outcome as? GroupBuyCaptureOutcome.LeadCreated)?.lead?.id
                val activityId = when (outcome) {
                    is GroupBuyCaptureOutcome.AutoPromoted -> outcome.activities.firstOrNull()?.id
                    is GroupBuyCaptureOutcome.ClosedExisting -> outcome.activities.firstOrNull()?.id
                    else -> null
                }

                val cleaned = shouldClean(decision, snapshot, persisted, prefs)
                // 审计日志先落盘（含清理决策与关联线索 / 活动 id），成功后再执行清理。
                auditRepository.record(
                    sourceName = decision.source.name,
                    channelId = snapshot.channelId,
                    title = snapshot.title,
                    bodyPreview = snapshot.text,
                    outcome = outcome::class.simpleName ?: UNKNOWN_OUTCOME,
                    cleaned = cleaned,
                    leadId = leadId,
                    activityId = activityId,
                )
                if (cleaned) {
                    gateway.cancel(snapshot.packageName, snapshot.tag, snapshot.id)
                }
                return NotificationHandleResult(decision, outcome, cleaned)
            }
        }
    }

    /**
     * 防误清红线，全部满足才允许清理：
     * - 来源已开启自动清理；
     * - 通知已确认写入 Room（晋升活动 / 线索 / 停接联动）；
     * - 非履约送达通知；
     * - 非 `[N条]` 折叠通知，或该群显式开启了「强制清理折叠通知」。
     */
    private fun shouldClean(
        decision: ChannelDecision.Accepted,
        snapshot: NotificationSnapshot,
        persisted: Boolean,
        prefs: com.campuseats.storage.UserPreferences,
    ): Boolean {
        if (!persisted) return false
        if (!prefs.autoCleanFor(decision.source)) return false
        if (policy.isFulfillment(snapshot)) return false
        if (policy.isFolded(snapshot) && decision.matchedName !in prefs.forceCleanFoldedGroups) return false
        return true
    }

    private companion object {
        const val REJECTED_OUTCOME = "Rejected"
        const val FAILED_OUTCOME = "Failed"
        const val UNKNOWN_OUTCOME = "Unknown"
    }
}
