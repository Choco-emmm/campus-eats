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
import com.campuseats.storage.SuspectedRuleCandidate
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.WatchSourceRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 商家学习反馈编排（ADR-0017 T4）。
 *
 * 职责边界（照 taste 服务分层，不另发明门控 / 合并规则）：
 * - 样本入队：编辑修正 / 核实补全 / 确认无误 / 误判删除 / 常规落库五类事件落 `merchant_learning_samples`；
 * - 门控：仅当该商家至少有一个启用中的 AI 托管发团来源时才自动提炼；纯本地规则商家保留样本、不消耗 Token；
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
    /** 高权重样本短防抖窗口：窗口内连发合并为一次提炼，毫秒。 */
    private val highWeightDebounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS,
) {

    /** 各商家提炼互斥锁：并发爆发只允许一笔模型请求进入临界区。 */
    private val distillLocks = mutableMapOf<String, Mutex>()

    /** 各商家上次高权重提炼时刻，用于短防抖窗口判定（进程内内存态，重启后允许立即触发）。 */
    private val lastHighWeightDistillAt = mutableMapOf<String, Long>()

    /** 提炼触发结果；未消费样本的去留由结果语义决定，界面只做轻提示。 */
    sealed interface DistillOutcome {
        /** 本次提炼成功，候选规律已合并进 AI 推测规律区。 */
        data object Success : DistillOutcome

        /** 普通样本尚未达到水位线（3 条），保留待后续。 */
        data object DeferredWatermark : DistillOutcome

        /** 高权重样本处于短防抖窗口内，保留待窗口结束后的下一次触发。 */
        data object DeferredDebounce : DistillOutcome

        /** BYOK 未配齐或客户端未装配：样本保留、不发请求、不消耗 Token。 */
        data object SkippedNotConfigured : DistillOutcome

        /** 商家没有启用中的 AI 托管发团来源：纯本地识别，不自动调用 AI 提炼。 */
        data object SkippedNoHostedSource : DistillOutcome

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
    ): DistillOutcome = enqueueAndDistill(
        merchantId = merchantId,
        eventType = LearningSampleEvent.USER_EDIT_CORRECTION,
        aiSnapshot = original,
        finalSummary = finalSummary,
        diffSummary = diffSummary,
        highWeight = true,
    )

    /** 待核实活动 / 线索核实后补全缺失信息：高权重快速提炼。 */
    suspend fun recordVerifyCompleted(
        merchantId: String,
        snapshot: ActivitySnapshot,
        finalSummary: String,
    ): DistillOutcome = enqueueAndDistill(
        merchantId = merchantId,
        eventType = LearningSampleEvent.VERIFY_COMPLETED,
        aiSnapshot = snapshot,
        finalSummary = finalSummary,
        diffSummary = null,
        highWeight = true,
    )

    /** 用户直接确认待核实内容无误（未做改动）：正向普通样本。 */
    suspend fun recordVerifyConfirmed(
        merchantId: String,
        snapshot: ActivitySnapshot,
        finalSummary: String,
    ): DistillOutcome = enqueueAndDistill(
        merchantId = merchantId,
        eventType = LearningSampleEvent.VERIFY_CONFIRMED,
        aiSnapshot = snapshot,
        finalSummary = finalSummary,
        diffSummary = null,
        highWeight = false,
    )

    /** AI 误判落团后被删除：负样本，高权重提炼，引导后续对同类消息执行 SKIP。 */
    suspend fun recordFalsePositiveDelete(
        merchantId: String,
        snapshot: ActivitySnapshot,
        finalSummary: String,
    ): DistillOutcome = enqueueAndDistill(
        merchantId = merchantId,
        eventType = LearningSampleEvent.FALSE_POSITIVE_DELETE,
        aiSnapshot = snapshot,
        finalSummary = finalSummary,
        diffSummary = null,
        highWeight = true,
    )

    /** 常规活动落库成功：普通佐证样本，供水位线静默提炼。 */
    suspend fun recordActivityLanded(
        merchantId: String,
        snapshot: ActivitySnapshot,
        finalSummary: String,
    ): DistillOutcome = enqueueAndDistill(
        merchantId = merchantId,
        eventType = LearningSampleEvent.ACTIVITY_LANDED,
        aiSnapshot = snapshot,
        finalSummary = finalSummary,
        diffSummary = null,
        highWeight = false,
    )

    /**
     * 门控评估入口：界面动作 / 落库后调用。未消费样本为空直接返回；
     * 无启用中 AI 托管来源保留样本；未配置模型保留样本；高权重走短防抖，普通样本走水位线。
     */
    suspend fun maybeDistill(merchantId: String): DistillOutcome {
        val pending = samples.listUnconsumed(merchantId)
        if (pending.isEmpty()) return DistillOutcome.NoPending
        if (!hasEnabledHostedSource(merchantId)) return DistillOutcome.SkippedNoHostedSource
        val config = currentConfig()
        if (!config.isConfigured || l2Client == null) return DistillOutcome.SkippedNotConfigured

        val highWeightPending = pending.any { it.highWeight }
        if (highWeightPending) {
            val now = clock.nowEpochMillis()
            val last = lastHighWeightDistillAt[merchantId] ?: 0L
            if (now - last < highWeightDebounceMillis) return DistillOutcome.DeferredDebounce
        } else if (pending.size < WATERMARK) {
            return DistillOutcome.DeferredWatermark
        }

        val lock = synchronized(distillLocks) { distillLocks.getOrPut(merchantId) { Mutex() } }
        return lock.withLock {
            // 临界区内复核：并发爆发时样本可能已被前一笔提炼消费。
            val fresh = samples.listUnconsumed(merchantId)
            if (fresh.isEmpty()) return@withLock DistillOutcome.NoPending
            val freshHighWeight = fresh.any { it.highWeight }
            if (freshHighWeight) {
                val now = clock.nowEpochMillis()
                val last = lastHighWeightDistillAt[merchantId] ?: 0L
                if (now - last < highWeightDebounceMillis) return@withLock DistillOutcome.DeferredDebounce
                // 发起模型请求前先预留防抖窗口，避免连发穿透成多笔请求。
                lastHighWeightDistillAt[merchantId] = now
            }
            runDistill(merchantId, fresh, freshHighWeight)
        }
    }

    private suspend fun enqueueAndDistill(
        merchantId: String,
        eventType: LearningSampleEvent,
        aiSnapshot: ActivitySnapshot,
        finalSummary: String?,
        diffSummary: String?,
        highWeight: Boolean,
    ): DistillOutcome {
        samples.enqueue(merchantId, eventType, aiSnapshot, finalSummary, diffSummary, highWeight)
        return maybeDistill(merchantId)
    }

    private suspend fun runDistill(
        merchantId: String,
        pending: List<MerchantLearningSample>,
        highWeightPending: Boolean,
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
            if (highWeightPending) lastHighWeightDistillAt[merchantId] = clock.nowEpochMillis()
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
        LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), clock.zoneId())
            .format(LOCAL_TIME_FORMAT)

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
        /** 普通样本水位线：未消费样本达到该条数才后台静默提炼。 */
        const val WATERMARK = 3

        /** 高权重样本默认短防抖窗口：3 秒。 */
        const val DEFAULT_DEBOUNCE_MILLIS = 3_000L

        /** 本地可读时刻格式：跨日样本仍能看出开 / 截团节奏，避免长毫秒串被误脱敏。 */
        val LOCAL_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

        val LEARNING_SYSTEM_PROMPT = """
            你是校园团购的商家规律归纳助手。仅根据用户反馈样本，客观总结该商家在开/截团节奏、惯用取餐点、出摊星期、口令与噪音特征上可复用的事实规律；只输出宽容 JSON，不要解释、不要 Markdown。
            只陈述观察到的事实（例如“通常傍晚 6 点开团”“周三不出摊”“取餐常在三饭”），不要写须、不得、不能、应跳过之类的要求或禁令，也不要评价字段识别是否正确。
            锁定规则（发团规律说明 / 预订窗口 / 常用取餐点）只读，不得改写或重复推导；已被用户划掉的规律不得复活。
            候选类别：OPEN_CUTOFF_PACE 开截团节奏；PICKUP_POINT 惯用取餐点；WEEKDAY 出摊星期；COMMAND_NOISE 口令与噪音特征。
            输出格式：{"rules":[{"category":"OPEN_CUTOFF_PACE","text":"可读规律短句"}]}
            """.trimIndent()
    }
}
