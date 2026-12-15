package com.campuseats.capture

import com.campuseats.core.Clock
import com.campuseats.parser.AiModule
import com.campuseats.parser.ByokConfig
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.ParseInput
import com.campuseats.parser.ParseMode
import com.campuseats.parser.SecretStore
import com.campuseats.storage.ActivitySnapshot
import com.campuseats.storage.LearningSampleEvent
import com.campuseats.storage.MerchantLearningSample
import com.campuseats.storage.MerchantLearningSampleRepository
import com.campuseats.storage.TimeSource
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.formatLocalTimeShort
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 商家学习反馈编排（ADR-0017 T4）。
 *
 * 职责边界（照 taste 服务分层，不另发明门控 / 合并规则）：
 * - 只接受明确纠偏，旧版常规落库、直接确认样本不再提炼。
 * - 未配置模型 / 离线：样本原样保留、不置消费标记、不消耗 Token、不报错；
 * - 提炼结果只能经 [MerchantOperatingProfileService.mergeCandidates] 写入：锁定规则永不被改写，
 *   `IGNORED` 永不复活；合并 / 去重 / 屏蔽防复活由仓储确定性完成。
 */
class MerchantLearningService(
    private val samples: MerchantLearningSampleRepository,
    private val operatingProfile: MerchantOperatingProfileService,
    private val preferences: UserPreferencesRepository,
    private val secretStore: SecretStore,
    private val l2Client: L2ParserClient?,
    private val clock: Clock,
    private val watchSources: WatchSourceRepository,
    /** 主动识图 / 主动文本导入的活动：时刻虽为 AI，但不是托管通知纠偏，不进入学习。 */
    private val isActiveImportActivity: suspend (String) -> Boolean = { false },
    /** 高权重样本短防抖窗口：窗口内连发合并为一次提炼，毫秒。 */
    private val highWeightDebounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS,
) {

    /** 各商家提炼互斥锁：并发爆发只允许一笔模型请求进入临界区。 */
    private val distillLocks = mutableMapOf<String, Mutex>()

    /** 各商家上次高权重提炼时刻，用于短防抖窗口判定（进程内内存态，重启后允许立即触发）。 */
    private val lastHighWeightDistillAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** 提炼触发结果；未消费样本的去留由结果语义决定，界面只做轻提示。 */
    sealed interface DistillOutcome {
        /** 本次提炼成功，候选规律已合并进 AI 推测规律区。 */
        data object Success : DistillOutcome

        /** 高权重样本处于短防抖窗口内，保留待窗口结束后的下一次触发。 */
        data object DeferredDebounce : DistillOutcome

        /** BYOK 未配齐或客户端未装配：样本保留、不发请求、不消耗 Token。 */
        data object SkippedNotConfigured : DistillOutcome

        /** 缺少 AI 识别依据或已无启用中的 AI 托管来源。 */
        data object SkippedNoHostedSource : DistillOutcome

        /** 主动识图 / 主动文本导入的活动：不属于 AI 托管通知纠偏，不入队、不外发。 */
        data object SkippedActiveImport : DistillOutcome

        /** 无未消费样本，无需提炼。 */
        data object NoPending : DistillOutcome

        /** 模型失败 / 返回不可解析：既有规律保留，样本仍未消费。 */
        data class Failed(val cause: Throwable) : DistillOutcome
    }

    /** 编辑修正 AI 活动：记录「AI 原始值 → 用户最终值」差值，高权重快速提炼。 */
    suspend fun recordEditCorrection(
        merchantId: String,
        original: ActivitySnapshot,
        finalSummary: String,
        diffSummary: String,
        activityId: String? = null,
    ): DistillOutcome = enqueueAndDistill(
        merchantId = merchantId,
        eventType = LearningSampleEvent.USER_EDIT_CORRECTION,
        aiSnapshot = original,
        finalSummary = finalSummary,
        diffSummary = diffSummary,
        activityId = activityId,
    )

    /** 待核实活动 / 线索核实后补全缺失信息：高权重快速提炼。 */
    suspend fun recordVerifyCompleted(
        merchantId: String,
        snapshot: ActivitySnapshot,
        finalSummary: String,
        activityId: String? = null,
    ): DistillOutcome = enqueueAndDistill(
        merchantId = merchantId,
        eventType = LearningSampleEvent.VERIFY_COMPLETED,
        aiSnapshot = snapshot,
        finalSummary = finalSummary,
        diffSummary = null,
        activityId = activityId,
    )

    /** AI 误判落团后被删除：负样本，高权重提炼，引导后续对同类消息执行 SKIP。 */
    suspend fun recordFalsePositiveDelete(
        merchantId: String,
        snapshot: ActivitySnapshot,
        finalSummary: String,
        activityId: String? = null,
    ): DistillOutcome = enqueueAndDistill(
        merchantId = merchantId,
        eventType = LearningSampleEvent.FALSE_POSITIVE_DELETE,
        aiSnapshot = snapshot,
        finalSummary = finalSummary,
        diffSummary = null,
        activityId = activityId,
    )

    suspend fun maybeDistill(merchantId: String): DistillOutcome {
        val lock = synchronized(distillLocks) { distillLocks.getOrPut(merchantId) { Mutex() } }
        return lock.withLock {
            if (!hasEnabledHostedSource(merchantId)) return@withLock DistillOutcome.SkippedNoHostedSource
            // 旧版队列还可能包含普通落库、直接确认及纯本地纠偏。
            val pending = samples.listUnconsumed(merchantId).filter { sample ->
                sample.aiSnapshot.timeSource == TimeSource.AI.name && when (sample.eventType) {
                    LearningSampleEvent.USER_EDIT_CORRECTION,
                    LearningSampleEvent.VERIFY_COMPLETED,
                    LearningSampleEvent.FALSE_POSITIVE_DELETE -> true
                    LearningSampleEvent.ACTIVITY_LANDED,
                    LearningSampleEvent.VERIFY_CONFIRMED -> false
                }
            }
            if (pending.isEmpty()) return@withLock DistillOutcome.NoPending
            if (!currentConfig().isConfigured || l2Client == null) return@withLock DistillOutcome.SkippedNotConfigured

            val now = clock.nowEpochMillis()
            val last = lastHighWeightDistillAt[merchantId]
            if (last != null && now - last < highWeightDebounceMillis) return@withLock DistillOutcome.DeferredDebounce
            // 请求前占用防抖窗口，即使模型失败也不连发。
            lastHighWeightDistillAt[merchantId] = now
            runDistill(merchantId, pending)
        }
    }

    private suspend fun enqueueAndDistill(
        merchantId: String,
        eventType: LearningSampleEvent,
        aiSnapshot: ActivitySnapshot,
        finalSummary: String?,
        diffSummary: String?,
        activityId: String?,
    ): DistillOutcome {
        if (aiSnapshot.timeSource != TimeSource.AI.name || !hasEnabledHostedSource(merchantId)) {
            return DistillOutcome.SkippedNoHostedSource
        }
        if (activityId != null && isActiveImportActivity(activityId)) {
            return DistillOutcome.SkippedActiveImport
        }
        samples.enqueue(merchantId, eventType, aiSnapshot, finalSummary, diffSummary, highWeight = true)
        return maybeDistill(merchantId)
    }

    private suspend fun runDistill(
        merchantId: String,
        pending: List<MerchantLearningSample>,
    ): DistillOutcome {
        val profile = runCatching { operatingProfile.profile(merchantId) }.getOrNull()
        val contextText = operatingProfile.buildContextText(merchantId)
        val digest = pending.joinToString("\n") { sampleLine(it) }
        val userText = buildString {
            append("已知商家与既有规律：\n")
            append(contextText)
            append("\n\n反馈样本（按时间先后）：\n")
            append(digest)
            append("\n\n请从上述样本归纳该商家可复用的客观发团事实规律；只输出宽容 JSON。")
        }

        val result = l2Client!!.parse(
            ParseInput(
                systemPrompt = LEARNING_SYSTEM_PROMPT,
                text = userText,
                module = AiModule.MERCHANT_LEARNING,
                sourceLabel = profile?.merchant?.name,
            ),
        )
        return result.mapCatching { content ->
            val candidates = MerchantLearningResponseParser.parse(content)
            if (candidates.isEmpty()) {
                return@mapCatching DistillOutcome.Failed(IllegalStateException("规律提炼返回为空或不可解析"))
            }
            // 唯一写入出口：锁定规则不改写、IGNORED 不复活由合并器护栏保证。
            operatingProfile.mergeCandidates(merchantId, candidates)
            samples.markConsumed(merchantId, pending.map { it.id })
            lastHighWeightDistillAt[merchantId] = clock.nowEpochMillis()
            DistillOutcome.Success
        }.getOrElse { DistillOutcome.Failed(it) }
    }

    private fun sampleLine(sample: MerchantLearningSample): String {
        val snap = sample.aiSnapshot
        val parts = mutableListOf<String>()
        snap.summary?.takeIf { it.isNotBlank() }?.let { parts += "AI 摘要：$it" }
        snap.openAtEpochMillis?.let { parts += "开团：${formatLocalTime(it)}" }
        snap.cutoffAtEpochMillis?.let { parts += "截单：${formatLocalTime(it)}" }
        snap.pickupAtEpochMillis?.let { parts += "取餐：${formatLocalTime(it)}" }
        snap.pickupPointRaw?.let { parts += "取餐点：$it" }
        snap.mealSlot?.let { parts += "餐段：$it" }
        val snapshotText = if (parts.isEmpty()) "无结构化快照" else parts.joinToString("；")
        val finalText = sample.finalSummary?.takeIf { it.isNotBlank() } ?: "（无最终值摘要）"
        val diffText = sample.diffSummary?.takeIf { it.isNotBlank() }
        return "- 【${sample.eventType.displayName}】$snapshotText；用户最终值：$finalText" +
            (diffText?.let { "；差值：$it" } ?: "")
    }

    private fun formatLocalTime(epochMillis: Long): String =
        formatLocalTimeShort(epochMillis, clock.zoneId()).orEmpty()

    private suspend fun hasEnabledHostedSource(merchantId: String): Boolean =
        watchSources.listForMerchant(merchantId).any {
            it.enabled && it.parseMode == ParseMode.AI_HOSTED
        }

    private suspend fun currentConfig(): ByokConfig {
        val prefs = preferences.observePreferences().first()
        return ByokConfig(
            baseUrl = prefs.l2BaseUrl.trim(),
            modelName = prefs.l2ModelName.trim(),
            apiKey = secretStore.read(),
        )
    }

    private companion object {
        /** 高权重样本默认短防抖窗口：3 秒。 */
        const val DEFAULT_DEBOUNCE_MILLIS = 3_000L

        val LEARNING_SYSTEM_PROMPT = """
            你是校园团购的商家规律归纳助手。仅根据用户反馈样本，客观总结该商家在开/截团节奏、惯用取餐点、出摊星期、口令与噪音特征上可复用的事实规律；只输出宽容 JSON，不要解释、不要 Markdown。
            只陈述观察到的事实（例如“通常傍晚 6 点开团”“周三不出摊”“取餐常在三饭”），不要写须、不得、不能、应跳过之类的要求或禁令，也不要评价字段识别是否正确。
            锁定规则（发团规律说明 / 预订窗口 / 常用取餐点）只读，不得改写或重复推导；已被用户划掉的规律不得复活。
            候选类别：OPEN_CUTOFF_PACE 开截团节奏；PICKUP_POINT 惯用取餐点；WEEKDAY 出摊星期；COMMAND_NOISE 口令与噪音特征。
            输出格式：{"rules":[{"category":"OPEN_CUTOFF_PACE","text":"可读规律短句"}]}
            """.trimIndent()
    }
}
