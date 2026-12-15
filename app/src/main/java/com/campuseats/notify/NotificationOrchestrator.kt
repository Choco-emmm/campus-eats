package com.campuseats.notify

import com.campuseats.capture.GroupBuyCaptureOutcome
import com.campuseats.storage.CaptureAuditLogRepository
import com.campuseats.storage.InboxEnqueueRequest
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * 一条通知经过监听管线后的处理结果。
 */
data class NotificationHandleResult(
    val decision: ChannelDecision,
    val outcome: GroupBuyCaptureOutcome?,
)

/**
 * 通知监听编排：渠道策略判定 → 本地规则识别入库 → 捕获日志。
 *
 * 隐私边界：
 * 1. 非目标应用、用户屏蔽来源与不可监听渠道直接静默丢弃，不留任何日志；
 * 2. 命中开团 / 接龙 / 截单特征的消息才落「捕获线索」，普通私聊连同正文一起丢弃；
 * 3. 健康卡只存通知时间、来源 App、正文长度与存在性标志，标题 / 正文 / 群名不落盘；
 * 4. 应用永不调用系统接口清除用户通知（ADR-0002 已收敛为「绝不清通知」）。
 */
class NotificationCaptureOrchestrator(
    private val sink: NotificationCaptureSink,
    private val auditRepository: CaptureAuditLogRepository,
    private val preferences: UserPreferencesRepository,
    private val policy: NotificationChannelPolicy = NotificationChannelPolicy(),
    private val wakeLockPort: WakeLockPort = NoOpWakeLockPort,
    private val healthRecorder: NotificationHealthRecorder = NotificationHealthRecorder(preferences),
    /** 持久化收件箱入队接缝；注入后采集段只入队并释放唤醒锁，不等网络 / 模型响应。 */
    private val inboxEnqueuer: NotificationInboxEnqueuer? = null,
) {

    /**
     * 来源级被过滤通知计数（进程内存态）：键为来源 App 包名，与健康卡 [NotificationHealthStatus.sourceAppPackage]
     * 同一口径；不含标题 / 正文 / 群名，仅供诊断过滤效果。
     */
    private val filteredNoiseByPackage = mutableMapOf<String, Int>()

    suspend fun handle(snapshot: NotificationSnapshot): NotificationHandleResult {
        wakeLockPort.acquire(WAKE_LOCK_TIMEOUT_MILLIS)
        return try {
            handleLocked(snapshot)
        } finally {
            wakeLockPort.release()
        }
    }

    private suspend fun handleLocked(snapshot: NotificationSnapshot): NotificationHandleResult {
        // 健康卡只记元数据（时间 / 来源 App / 正文长度 / 存在性标志），不记标题、正文、群名。
        healthRecorder.record(snapshot)
        val prefs = preferences.observePreferences().first()
        val decision = policy.decide(snapshot, prefs.toNotificationPolicy())

        val accepted = decision as? ChannelDecision.Accepted
        if (accepted == null) {
            recordFilteredNoise(snapshot.packageName)
            return NotificationHandleResult(decision, outcome = null)
        }

        // 标题是会话名（群名 / 客服名 / 小程序名），只用于来源标识；
        // 解析入库只取通知正文，避免会话名污染候选商家名提取。
        // 扩展长文本更完整时优先采用，避免折叠摘要截断完整开团详情。
        val bodyText = policy.stripFoldedPrefix(snapshot.resolvableBody)
        inboxEnqueuer?.let { enqueuer ->
            // 两段式管线采集段：白名单判定通过后毫秒级入队，立即释放唤醒锁；
            // 解析入库由消费段调度完成，本路径不等待网络或大模型响应。
            try {
                enqueuer.enqueue(
                    InboxEnqueueRequest(
                        sourceKey = accepted.sourceKey,
                        messageId = snapshot.key,
                        text = bodyText,
                        epochMillis = snapshot.postTimeMillis,
                        channelTarget = accepted.channelTarget,
                    )
                )
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                // 写库 / 入队异常：只留失败审计标记，不落正文，也不触碰系统通知。
                runCatching {
                    auditRepository.record(
                        sourceName = accepted.source.name,
                        channelId = snapshot.channelId,
                        title = accepted.sourceKey,
                        bodyPreview = null,
                        outcome = FAILED_OUTCOME,
                        cleaned = false,
                        rejectReason = t.message,
                    )
                }
                return NotificationHandleResult(decision, outcome = null)
            }
            return NotificationHandleResult(decision, outcome = null)
        }
        val outcome = try {
            sink.ingestNotification(
                groupKey = accepted.sourceKey,
                messageId = snapshot.key,
                text = bodyText,
                epochMillis = snapshot.postTimeMillis,
                channelTarget = accepted.channelTarget,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            // 写库 / 解析异常：只留失败标记，不落正文，也不触碰系统通知。
            runCatching {
                auditRepository.record(
                    sourceName = accepted.source.name,
                    channelId = snapshot.channelId,
                    title = accepted.sourceKey,
                    bodyPreview = null,
                    outcome = FAILED_OUTCOME,
                    cleaned = false,
                    rejectReason = t.message,
                )
            }
            return NotificationHandleResult(decision, outcome = null)
        }

        // 未命中开团 / 接龙 / 截单特征：静默丢弃，不写线索也不写捕获日志。
        if (outcome == GroupBuyCaptureOutcome.Ignored) {
            recordFilteredNoise(snapshot.packageName)
            return NotificationHandleResult(decision, outcome)
        }
        // 纯履约到货 / 存柜通知：忽略且不新建活动，捕获审计记为已忽略。
        if (outcome == GroupBuyCaptureOutcome.FulfillmentIgnored) {
            auditRepository.record(
                sourceName = accepted.source.name,
                channelId = snapshot.channelId,
                title = accepted.sourceKey,
                bodyPreview = snapshot.text,
                outcome = "Ignored",
                cleaned = false,
                rejectReason = "纯履约到货 / 存柜通知",
            )
            return NotificationHandleResult(decision, outcome)
        }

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
        auditRepository.record(
            sourceName = accepted.source.name,
            channelId = snapshot.channelId,
            title = accepted.sourceKey,
            bodyPreview = snapshot.text,
            outcome = outcome::class.simpleName ?: UNKNOWN_OUTCOME,
            cleaned = false,
            leadId = leadId,
            activityId = activityId,
            hitKeyword = hit?.keyword,
            hitOrigin = hit?.origin?.name,
        )
        return NotificationHandleResult(decision, outcome)
    }

    /** 来源级被过滤通知计数快照（只读）：键为来源 App 包名；诊断过滤效果用，不含标题 / 正文 / 会话名。 */
    fun filteredNoiseCounts(): Map<String, Int> = filteredNoiseByPackage.toMap()

    private fun recordFilteredNoise(packageName: String?) {
        val key = packageName?.trim().orEmpty().ifEmpty { UNKNOWN_NOISE_SOURCE }
        filteredNoiseByPackage[key] = (filteredNoiseByPackage[key] ?: 0) + 1
    }

    companion object {
        const val FAILED_OUTCOME = "Failed"
        const val UNKNOWN_OUTCOME = "Unknown"
        const val WAKE_LOCK_TIMEOUT_MILLIS = 10_000L
        private const val UNKNOWN_NOISE_SOURCE = "unknown"
    }
}
