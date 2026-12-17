package com.campuseats.capture

import com.campuseats.core.Clock
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionRecognitionPolicy
import com.campuseats.core.VisionSupport
import com.campuseats.notify.HostedBatchMessage
import com.campuseats.notify.HostedBatchRequest
import com.campuseats.notify.NotificationCaptureSink
import com.campuseats.parser.AiModule
import com.campuseats.parser.CaptureAction
import com.campuseats.parser.FulfillmentNoticeDetector
import com.campuseats.parser.HostedAction
import com.campuseats.parser.HostedActionType
import com.campuseats.parser.HostedActionParser
import com.campuseats.parser.HostedConfidence
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.ParseInput
import com.campuseats.parser.ParseMode
import com.campuseats.parser.Redactor
import com.campuseats.parser.GenericShellTemplates
import com.campuseats.parser.GroupBuyKeywords
import com.campuseats.parser.GroupBuyL1Parser
import com.campuseats.parser.WatchSignals
import com.campuseats.parser.KeywordHit
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.LocalKeywordCategory
import com.campuseats.parser.MerchantMatch
import com.campuseats.parser.MerchantMatcher
import com.campuseats.parser.MessageAggregator
import com.campuseats.parser.MessageLineDedupe
import com.campuseats.parser.OrderStatusTemplate
import com.campuseats.parser.ParsedSlot
import com.campuseats.parser.PickupPointMatcher
import com.campuseats.parser.StopClosureEligibility
import com.campuseats.parser.OpenEvidence
import com.campuseats.parser.OpenIntentClassifier
import com.campuseats.parser.SourceTriggerPolicy
import com.campuseats.parser.TriggerContext
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.resolveKeywords
import com.campuseats.parser.TimeBucket
import com.campuseats.parser.L1ParseResult
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.ActivityStage
import com.campuseats.storage.ActivityStageRules
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.BoundSourceMatch
import com.campuseats.storage.BoundSourceMatcher
import com.campuseats.storage.effectiveKeywordList
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.BookingState
import com.campuseats.storage.TimeSource
import com.campuseats.storage.BookingWindowResolver
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.MealBookingWindow
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.toLeadSlot
import com.campuseats.storage.toMealSlot
import com.campuseats.storage.MealSession
import com.campuseats.storage.MealSlotTimeGuard
import com.campuseats.storage.MerchantMatchTier
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.PickupPointRepository
import com.campuseats.storage.WatchSource
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.HostedRerunMarker
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.ChannelEntryDraft
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate

/**
 * 自动捕获编排结果。
 */
sealed interface GroupBuyCaptureOutcome {
    /** 满足自动晋升门槛，已生成 / 合并正式开团活动；[reason] 为可展示的触发依据。 */
    data class AutoPromoted(
        val activities: List<GroupBuyActivity>,
        val reason: String? = null,
        val hit: KeywordHit? = null,
    ) : GroupBuyCaptureOutcome

    /** 未达晋升门槛，落入捕获线索收件箱待核实；[reason] 为触发依据或待确认原因；[silent] 表示不提醒。 */
    data class LeadCreated(
        val lead: CaptureLead,
        val reason: String? = null,
        val silent: Boolean = false,
        /** 停接线索不可唯一定位的原因；普通开团线索为 null。供线索分类展示，不持久化。 */
        val reasonCode: StopClosureLocatability? = null,
        val hit: KeywordHit? = null,
    ) : GroupBuyCaptureOutcome

    /** 停接联动：已把当日未结束活动标为已停接，未新建活动。 */
    data class ClosedExisting(val activities: List<GroupBuyActivity>) : GroupBuyCaptureOutcome

    /** 截单倒计时：唯一定位到场次并更新截单时间，场次仍在接单；已重排该场提醒。 */
    data class CutoffUpdated(
        val activity: GroupBuyActivity,
        val reason: String? = null,
    ) : GroupBuyCaptureOutcome

    /** 噪声 / 空文本 / 弱信号，静默忽略。 */
    data object Ignored : GroupBuyCaptureOutcome

    /** 纯履约到货 / 存柜通知：已忽略且未创建任何开团活动，捕获审计记为已忽略。 */
    data object FulfillmentIgnored : GroupBuyCaptureOutcome
}

/** 截屏识别编排结果；[fallbackHint] 为 AI 不可用后回退离线识别的用户可见提示；[windowSuggestion] 为 #241 预订窗口轻量建议。 */
data class GroupBuyCaptureResult(
    val outcome: GroupBuyCaptureOutcome,
    val fallbackHint: String? = null,
    val windowSuggestion: BookingWindowSuggestion? = null,
)

/**
 * 托管动作结构化输出契约：模型只回宽容 JSON，动作枚举与回填字段固定，禁止解释与 Markdown。
 * 单次响应可在 `actions[]` 中按顺序给出多条动作（先关旧场、再开午晚两场）。
 */
private val HOSTED_ACTION_PROMPT = """
你是团购公告的结构化决策助手。根据群消息、历史上下文与已知商家信息判断本次消息应执行的动作，只输出宽容 JSON，不要解释、不要 Markdown。
动作枚举：CREATE 新建活动；MERGE_UPDATE 合并更新到指定既有活动；STOP_CLOSE 关闭指定既有活动；SKIP 跳过不处理。
单次响应可在 actions 数组中按顺序给出多条动作，例如先关闭旧场次，再新建明日午场与晚场。
每条动作字段：
{
  "action": "CREATE | MERGE_UPDATE | STOP_CLOSE | SKIP",
  "targetActivityId": "MERGE_UPDATE / STOP_CLOSE 指向的既有活动 id，没有则空字符串",
  "confidence": "HIGH | LOW",
  "supplyMode": "CAMPUS_GROUP_MEAL | ONLINE_BAKERY | DELIVERY | RETAIL_BRAND",
  "openAt": "yyyy-M-d HH:mm 或空",
  "cutoffAt": "yyyy-M-d HH:mm 或空",
  "pickupAt": "yyyy-M-d HH:mm 或空",
  "pickupPointId": "命中的常用取餐点 id，没有则空",
  "pickupPointRaw": "原文取餐点描述",
  "summary": "面向用户的简短活动内容（如「周一午餐接龙」「新品司康开团」），严禁写入推理过程、动作名称、锁定规则说明或「未明确取餐点」等元描述，不要加「AI 推测·待核实：」前缀"
}
校园团餐消息本身就是已发接龙或开团、原文没有明确未来开订时刻时，openAt 使用消息收到时刻，不要照抄预订窗口的常规开订时刻。线上团购预告和明确的未来开订时间按原文保留。
只要开订或截单时间已明确（含依据商家预订窗口推算），即使消息未写取餐点或取餐时间，confidence 仍标 HIGH；仅在开订与截单都无法推算，或无法确认该消息是否为开团通知时标 LOW；只能依据消息、历史上下文与已知事实，不要编造价格、时间或商家名；无法判定就 SKIP。
若今日某场次已在「今日已截团/已结束活动」中，且本次是无日期的新开团通知，请结合商家的「预订窗口」与「发团规律说明」判断归入明日对应场次还是当日加开场次（动作 CREATE）；若仅为纯取餐提醒/到货通知则输出 SKIP。
未来截单预告（通知中给出晚于当前时刻的截单/截团/截止时刻）：返回 MERGE_UPDATE，在目标既有活动上更新 cutoffAt；这类消息仍在接单，绝不返回 STOP_CLOSE。
纯到货 / 存柜 / 取餐通知（无开团动作、无价格商品、无截单时刻）：返回 SKIP，不新建活动。
线上团购（快递发货形态）没有午 / 晚餐段概念，餐段留空，不要为其推断餐段。
""".trimIndent()

/** 托管解析总尝试次数：初始一次 + 最多两次瞬断退避重试。 */
private const val MAX_HOSTED_ATTEMPTS = 3

/**
 * 通知监听 / 截屏 OCR → L1 解析 → 三级商家匹配 → 晋升门槛 / 软去重 / 停接联动的业务编排。
 *
 * 纯规则与持久化都经仓库接缝；OCR 只经 [OcrEngine] 接缝，单测注入 `FakeOcrEngine`。
 * L2 / BYOK、通知监听与闹钟不在本工单范围。
 */
class GroupBuyCaptureService(
    private val ocrEngine: OcrEngine,
    private val merchants: MerchantRepository,
    private val leadRepository: CaptureLeadRepository,
    private val groupBuyRepository: GroupBuyRepository,
    private val clock: Clock,
    private val matcher: MerchantMatcher = MerchantMatcher(),
    private val parser: GroupBuyL1Parser = GroupBuyL1Parser(),
    private val aggregator: MessageAggregator = MessageAggregator(),
    private val dismissalPort: GroupBuyDismissalPort = NoOpGroupBuyDismissalPort,
    /** 活动保存后的提醒同步接缝：截单更新 / 关单后重排或撤销对应闹钟。 */
    private val activitySavedPort: GroupBuyActivitySavePort = NoOpGroupBuyActivitySavePort,
    /** 全局词表；群词表在绑定时复制自该快照，此后全局改动不跟随。 */
    private val globalKeywordsProvider: suspend () -> StoredKeywordList = { StoredKeywordList.seed() },
    /** 发往 AI 前是否在本机脱敏（读取全局设置）；关闭时后台 AI 托管原文直发并如实记审计标记。 */
    private val redactBeforeSendProvider: suspend () -> Boolean = { true },
    /** 「发团来源」；为空时退化为普通通知门槛。 */
    private val watchSources: WatchSourceRepository? = null,
    /** 高优先级捕获横幅；默认关闭，测试注入 Fake。 */
    private val alerts: CaptureAlertPort = NoOpCaptureAlertPort,
    /** 用户是否开启捕获横幅（通知设置开关）。 */
    private val alertsEnabled: suspend () -> Boolean = { true },
    private val resolveVision: (suspend () -> VisionEnvironment)? = null,
    private val l2Client: L2ParserClient? = null,
    private val imageDataUrlProvider: suspend (String) -> String? = { null },
    /** 商家运行画像（锁定规则 + ACTIVE 推测规律）双区上下文；未注入时不附加画像段。 */
    private val operatingProfile: MerchantOperatingProfileService? = null,
    /** 常用取餐点仓库；用于正文显式取餐点匹配与上下文点位名称解析（ADR-0019）。 */
    private val pickupPoints: PickupPointRepository? = null,
    /** 已屏蔽的未绑定群名集合；命中群的通知静默丢弃，已绑定发团来源不受影响。 */
    private val mutedUnboundGroupsProvider: suspend () -> Set<String> = { emptySet() },
    /** 待重跑上下文持久化接缝；未注入时不暂存降级标记。 */
    private val hostedRerunStore: UserPreferencesRepository? = null,
    /** 托管重试退避延迟接缝；默认零延迟，测试可注入确定性退避。 */
    private val hostedRetryDelay: suspend (attempt: Int) -> Unit = { },
) : NotificationCaptureSink {

    /** 同来源 30 秒内的重复横幅合并，避免群消息连发刷屏。 */
    private val lastAlertAtBySource = mutableMapOf<String, Long>()

    /** 截屏快捷导入：按三档策略直传 AI 或走离线 OCR，识别文本后进入与通知消息相同的解析 / 入库管线。 */
    suspend fun analyzeScreenshot(imageUri: String): Result<GroupBuyCaptureResult> {
        val env = resolveVision?.invoke()
            ?: VisionEnvironment(VisionMode.OFFLINE_ONLY, configured = false, VisionSupport.UNKNOWN, isOnline = false)
        val decision = VisionRecognitionPolicy.decide(env.mode, env.configured, env.support, env.isOnline)
        return when (decision) {
            is VisionDecision.EntryDisabled ->
                Result.failure(VisionEntryDisabledException(decision.reason))

            VisionDecision.OfflineOcr -> runOcr(imageUri)

            is VisionDecision.DirectUpload -> {
                val ai = parseImage(imageUri)
                if (ai.isSuccess) return ai
                if (!decision.fallbackToOffline) return ai
                runOcr(imageUri).map { it.copy(fallbackHint = AI_FALLBACK_HINT) }
            }
        }
    }

    private suspend fun runOcr(imageUri: String): Result<GroupBuyCaptureResult> {
        val recognized = ocrEngine.recognizeText(imageUri)
        val text = recognized.getOrElse { return Result.failure(it) }
        val outcome = process(
            text = text,
            source = CaptureLeadSource.SCREENSHOT_OCR,
            channelTarget = null,
            imageUri = imageUri,
            requireActionSignal = false,
            activeImport = true,
        )
        val suggestion = evaluateSuggestionForOutcome(outcome, fromActiveVision = false)
        return Result.success(
            GroupBuyCaptureResult(
                outcome = outcome,
                windowSuggestion = suggestion,
            ),
        )
    }

    private suspend fun parseImage(imageUri: String, merchantId: String? = null): Result<GroupBuyCaptureResult> {
        val client = l2Client ?: return Result.failure(IllegalStateException("AI 客户端未装配"))
        val dataUrl = imageDataUrlProvider(imageUri)
            ?: return Result.failure(IllegalStateException("图片读取失败"))
        val visionContext = buildVisionMerchantContext(merchantId)
        val text = runCatching {
            val result = client.parse(
                ParseInput(
                    systemPrompt = GROUPBUY_SYSTEM_PROMPT,
                    imageUri = dataUrl,
                    text = visionContext,
                    module = AiModule.VISION,
                ),
            )
            result.getOrThrow()
        }.getOrElse { return Result.failure(it) }
        val outcome = process(
            text = text,
            source = CaptureLeadSource.SCREENSHOT_OCR,
            channelTarget = null,
            imageUri = imageUri,
            requireActionSignal = false,
            activeImport = true,
        )
        val suggestion = evaluateSuggestionForOutcome(outcome, fromActiveVision = true)
        return Result.success(
            GroupBuyCaptureResult(
                outcome = outcome,
                windowSuggestion = suggestion,
            ),
        )
    }

    /** 评估活动落盘后是否需要弹出预订窗口轻量建议（#241）。 */
    suspend fun evaluateSuggestionForOutcome(
        outcome: GroupBuyCaptureOutcome,
        fromActiveVision: Boolean,
    ): BookingWindowSuggestion? {
        val promoted = (outcome as? GroupBuyCaptureOutcome.AutoPromoted)?.activities?.firstOrNull() ?: return null
        val merchantId = promoted.merchantId ?: return null
        val merchant = merchants.getMerchant(merchantId) ?: return null
        val recent = groupBuyRepository.observeActivities().first().filter { it.merchantId == merchantId }
        return BookingWindowSuggestionEvaluator.evaluate(
            merchant = merchant,
            landedActivity = promoted,
            recentMerchantActivities = recent,
            fromActiveVision = fromActiveVision,
            zoneId = clock.zoneId(),
        )
    }

    /** 主动 AI 识图外发上下文：注入商家的预订窗口摘要与发团规律说明，绝不注入商家私人备注。 */
    internal suspend fun buildVisionMerchantContext(merchantId: String? = null): String {
        val targets = if (merchantId != null) {
            listOfNotNull(merchants.getMerchant(merchantId))
        } else {
            merchants.observeMerchants().first().filter { profile ->
                profile.merchant.bookingWindowRules.isNotEmpty() ||
                    !profile.merchant.ruleNote.isNullOrBlank() ||
                    profile.merchant.defaultPickupPointIds.isNotEmpty()
            }.take(10)
        }
        if (targets.isEmpty()) return ""
        val pointNamesById = pickupPoints?.listAll().orEmpty().associate { it.id to it.name }
        return buildString {
            appendLine("【已知商家预订窗口与发团规律（仅供参考，不覆盖图内明确时间）】")
            targets.forEach { profile ->
                val summary = formatMerchantRuleSummary(profile, pointNamesById)
                if (summary.isNotEmpty()) {
                    appendLine("- ${profile.merchant.name}：$summary")
                }
            }
        }.trim()
    }

    /**
     * 通知消息入口：同一来源 90 秒滑动窗口内的连续载荷先聚合，再合并解析。
     *
     * 通知链路上必须命中开团 / 接龙 / 截单特征才允许落线索，避免普通私聊被持久化。
     */
    override suspend fun ingestNotification(
        groupKey: String,
        messageId: String,
        text: String,
        epochMillis: Long,
        channelTarget: String?,
        isOwnMessage: Boolean,
    ): GroupBuyCaptureOutcome {
        // 团购小程序订单状态回执（下单 / 提交 / 支付 / 付款 / 发货）：平台来源与订单模板
        // 同时命中才静默丢弃；普通群聊 / 私聊同类字样不走此闸门，也不进全局屏蔽词表。
        // 闸门先于聚合：噪声正文不进入滑动窗口，也不并入后续开团正文；同时清掉同来源挂起的旧载荷。
        if (OrderStatusTemplate.isOrderStatusNotification(groupKey, text)) {
            aggregator.evict(groupKey)
            return GroupBuyCaptureOutcome.Ignored
        }
        val bound = watchSources?.resolveBound(groupKey) ?: BoundSourceMatch.Unbound
        val watch = (bound as? BoundSourceMatch.Bound)?.source
        // 已屏蔽的未绑定群：在未绑定来源入口闸门之前直接静默丢弃，不落线索、不写捕获日志；
        // 已绑定为发团来源的群即使同名也不命中此名单。
        if (watch == null && isMutedUnboundGroup(groupKey)) {
            aggregator.evict(groupKey)
            return GroupBuyCaptureOutcome.Ignored
        }
        // 隐私边界：未绑定来源的通知，只有本条正文命中开团 / 接龙 / 截单（停接 / 倒计时）
        // 特征，或带 @所有人 这类明确召集信号，才进入捕获链路；纯闲聊不进滑动聚合窗口、不落线索、
        // 不写捕获日志。判定复用既有 L1 动作解析与生效词表，不另造一套词表，也不复用来源级条件配置
        //（未绑定来源没有来源行）；未绑定来源这条路径不触达任何 AI 客户端。
        if (watch == null) {
            val entryKeywords = resolveKeywords(globalKeywordsProvider(), null)
            val entryAction = parser.parse(text, clock, entryKeywords, null).action
            if (entryAction == CaptureAction.NEUTRAL && !WatchSignals.isAtAll(text)) {
                return GroupBuyCaptureOutcome.Ignored
            }
        }
        val payload = aggregator.ingest(
            MessageAggregator.IncomingMessage(
                groupKey = groupKey,
                messageId = messageId,
                text = text,
                epochMillis = epochMillis,
            )
        )
        if (OrderStatusTemplate.isOrderStatusNotification(groupKey, payload.text)) {
            aggregator.evict(groupKey)
            return GroupBuyCaptureOutcome.Ignored
        }
        // 发团来源可配置屏蔽词（群词表 block + 历史 ignoredKeywords）：命中即静默丢弃，不再进入关键词与模型识别。
        if (watch != null && watch.effectiveKeywordList().block.any { keyword ->
                keyword.isNotBlank() && payload.text.contains(keyword, ignoreCase = true)
            }
        ) {
            return GroupBuyCaptureOutcome.Ignored
        }
        // 来源级触发闸门：按来源的触发方式判定是否放行进入解析。ANY_NOTIFICATION 收到即放行；
        // CONDITIONAL 仅勾选条件任一命中才放行，全不命中静默丢弃（本地拦截群友闲聊）。
        // 闸门只决定是否进入解析，解析之后的下游动作保持现状。
        if (watch != null) {
            val triggerContext = TriggerContext(
                body = payload.text,
                senderName = SourceTriggerPolicy.senderFromBody(payload.text),
                attachments = SourceTriggerPolicy.detectAttachments(payload.text),
            )
            val passed = SourceTriggerPolicy.shouldTrigger(
                mode = watch.triggerMode,
                triggerAtAll = watch.triggerAtAll,
                triggerSenders = watch.triggerSenders,
                triggerAttachments = watch.triggerAttachments,
                triggerKeywords = watch.unifiedTriggerKeywords,
                context = triggerContext,
            )
            if (!passed) return GroupBuyCaptureOutcome.Ignored
        }
        // 来源级 AI 托管统一走持久化收件箱消费段：采集段入队，消费段 `ingestHostedBatch`
        // 组装滑动上下文执行 `actions[]` 多动作；这里不再保留内存防抖合批路径，避免同一来源
        // 被内存防抖与持久化队列两条路径重复消费。本方法收到的托管消息仅为失败兜底，降级本地规则。
        return process(
            text = payload.text,
            source = CaptureLeadSource.NOTIFICATION,
            channelTarget = channelTarget,
            imageUri = null,
            requireActionSignal = true,
            watchType = watch?.sourceType,
            watchMerchantId = watch?.merchantId,
            watchSignalCreates = watch?.triggerMode == TriggerMode.ANY_NOTIFICATION || watch?.signalCreatesActivity == true,
            sourceKey = groupKey,
            watchKeywords = watch?.effectiveKeywordList(),
            isOwnMessage = isOwnMessage,
            stopClosureContextText = text,
            watchId = watch?.id,
        )
    }

    /** 群名归一化后与静默名单比较；空白 / 大小写差异不能绕开屏蔽。 */
    private suspend fun isMutedUnboundGroup(groupKey: String): Boolean {
        val target = BoundSourceMatcher.normalizeName(groupKey)
        if (target.isEmpty()) return false
        return mutedUnboundGroupsProvider().any { BoundSourceMatcher.normalizeName(it) == target }
    }

    private suspend fun process(
        text: String,
        source: CaptureLeadSource,
        channelTarget: String?,
        imageUri: String?,
        requireActionSignal: Boolean,
        watchType: WatchSourceType? = null,
        watchMerchantId: String? = null,
        watchSignalCreates: Boolean = false,
        sourceKey: String? = null,
        watchKeywords: StoredKeywordList? = null,
        isOwnMessage: Boolean = false,
        /** 主动识图 / 主动文本导入：彻底跳过停接判定，落开团活动或待确认草稿。 */
        activeImport: Boolean = false,
        /**
         * 停接资格判定所依据的当前消息原文；通知链路传入本次收到的消息，
         * 避免滑动窗口内此前开团正文的挂起内容把开团词 / 时间结构并入纯状态停接短句。
         * 为空时按整条解析正文判定。
         */
        stopClosureContextText: String? = null,
        watchId: String? = null,
    ): GroupBuyCaptureOutcome {
        val keywords = resolveKeywords(globalKeywordsProvider(), watchKeywords)
        var result = parser.parse(text, clock, keywords, watchType)
        if (result.isNoise) return GroupBuyCaptureOutcome.Ignored

        // 「信号即开团」排除项：撤回 / 系统提示 / 纯表情 / 红包转账 / 自己发出 / 命中屏蔽词，
        // 不开场、不落活动；屏蔽词取自生效词表（全局 + 本群，含历史 ignoredKeywords）。
        val blockedEntries = keywords.entries(LocalKeywordCategory.BLOCK)
        val eligibility = SignalMessageEligibility.evaluate(
            SignalMessageContext(
                text = text,
                isOwnMessage = isOwnMessage,
                globalBlockedKeywords = blockedEntries
                    .filter { it.origin == com.campuseats.parser.KeywordOrigin.GLOBAL }
                    .map { it.keyword },
                sourceIgnoredKeywords = blockedEntries
                    .filter { it.origin == com.campuseats.parser.KeywordOrigin.GROUP }
                    .map { it.keyword },
            ),
        )
        if (eligibility is SignalEligibility.Excluded) {
            return GroupBuyCaptureOutcome.Ignored
        }
        // 纯履约到货 / 存柜通知：无开团动作、价格商品与截单时刻，直接忽略，不新建开团活动。
        if (FulfillmentNoticeDetector.isPureFulfillment(text, clock)) {
            return GroupBuyCaptureOutcome.FulfillmentIgnored
        }
        val openHit = keywords.hitOpen(text)
        val hasOpenKeyword = openHit != null

        val evidence = OpenIntentClassifier.examine(
            text = text,
            keywords = keywords,
            slots = result.slots,
            explicitDate = result.explicitDate,
            specificTime = result.specificTime,
        )
        // 主动导入不做停接判定；通知链路里带开团词 / 价格商品 / 时间结构 / 时间字段标签的消息
        // 也不算纯状态停接短句。两类都不进入停接联动，停接词不作为线索命中类别落库。
        val eligibilityText = stopClosureContextText ?: text
        val contextParse = parser.parse(eligibilityText, clock, keywords, watchType)
        val contextEvidence = OpenIntentClassifier.examine(
            eligibilityText, keywords, contextParse.slots,
            contextParse.explicitDate, contextParse.specificTime,
        )
        val stopClosureEligible = result.action == CaptureAction.STOP_CLOSED &&
            StopClosureEligibility.isPureStatusStop(eligibilityText, contextEvidence, contextParse.slots)
        if ((activeImport || !stopClosureEligible) && result.action == CaptureAction.STOP_CLOSED) {
            result = result.copy(
                action = if (openHit != null) CaptureAction.OPEN else CaptureAction.NEUTRAL,
                matchedHit = openHit,
            )
        }
        // 纯状态停接里携带严格未来截单预告的，不走关单 / 停接线索，改走截单更新链路。
        if (result.action == CaptureAction.STOP_CLOSED && result.futureCutoff != null) {
            result = result.copy(action = CaptureAction.FUTURE_CUTOFF, matchedHit = null)
        }

        // 正式预告携带明确场次时，允许穿过「无开团动作」的早退门，后续按预告门控判定。
        val previewSignalPassesGate = evidence.previewWord && evidence.explicitDate
        // 正文是否携带可定位场次 / 商品的实质证据（日期、时刻、餐段、价格菜单片段）；
        // 只有 @ 提示、卡片链接等载体旁证不算有效上下文。
        val hasBodyEvidence = evidence.explicitDate || evidence.specificTime ||
            evidence.mealBucket || evidence.priceOrMenu
        if (requireActionSignal && !previewSignalPassesGate) {
            when {
                // 未绑定来源：纯寒暄 / 无动作词片段先不落线索，等窗口内正文合并后再解析。
                // 例外是 @所有人 这类明确召集：即便本条没有动作词也允许落线索（#210 入口闸门口径）。
                watchType == null -> if (result.action == CaptureAction.NEUTRAL && !evidence.atAll) {
                    return GroupBuyCaptureOutcome.Ignored
                }
                // 已绑定来源：只发 @ 提示、通用小程序卡片或宽泛弱词、且未开「信号即开团」时，
                // 暂缓等待正文；无有效上下文不建活动、不落线索、不推送开订提醒。
                // 停接 / 倒计时走各自专属产线，不参与开订弱信号闸门。
                !hasOpenKeyword && !watchSignalCreates && !hasBodyEvidence &&
                    result.action != CaptureAction.STOP_CLOSED &&
                    result.action != CaptureAction.COUNTDOWN_CUTOFF &&
                    result.action != CaptureAction.FUTURE_CUTOFF ->
                    return GroupBuyCaptureOutcome.Ignored
            }
        }
        // 群友提问语气（即使夹带开团词）只作弱信号：不建活动、不提醒、不落线索。
        if (evidence.question && result.action != CaptureAction.STOP_CLOSED) {
            return GroupBuyCaptureOutcome.Ignored
        }

        val allMerchants = merchants.observeMerchants().first()
        val match = matcher.match(result.candidateMerchantName, channelTarget, allMerchants)
        // 缺发言人 / 只写客服名的绑定来源：正文没提取到候选名、且动作不是纯寒暄（NEUTRAL）时，
        // 用已绑定会话归属的商家兜底归属；纯闲聊仍按片段丢弃。
        // 精确命中（渠道绑定 / 名称别名）优先；弱模糊候选不覆盖已知绑定，兜底也不自动把客服名写成别名。
        val watchProfile = watchMerchantId?.let { merchants.observeMerchant(it).first() }
        val preciseMatch = match?.takeIf { it.tier != MerchantMatchTier.FUZZY }
        val watchProfileFallback = watchProfile?.takeIf {
            // 信号即开团路径允许纯闲聊兜底归属绑定商家；其余路径仍要求动作非 NEUTRAL。
            result.action != CaptureAction.NEUTRAL || watchSignalCreates
        }?.let { profile ->
            MerchantMatch(profile, MerchantMatchTier.CHANNEL_BINDING, sourceKey ?: profile.merchant.name)
        }
        val effectiveMatch: MerchantMatch? = preciseMatch ?: watchProfileFallback ?: match

        // 空壳上新模板：无匹配 / 候选商家、无时间槽位且正文只剩通用模板文案时直接丢弃，
        // 不落捕获线索（ADR-0008 通知降噪）；携带商家名 / 开团词 / 时间槽位的推送不受影响。
        if (effectiveMatch == null &&
            result.candidateMerchantName.isNullOrBlank() &&
            result.slots.isEmpty() &&
            GenericShellTemplates.isGenericShellBody(text)
        ) {
            return GroupBuyCaptureOutcome.Ignored
        }

        // 残缺片段（无场次、无动作、未命中商家，如无时间的小程序卡片）先不落线索，
        // 等窗口内的正文消息合并后再解析，避免拆成两条残缺记录。
        if (result.slots.isEmpty() && result.action == CaptureAction.NEUTRAL && effectiveMatch == null) {
            return GroupBuyCaptureOutcome.Ignored
        }

        if (result.action == CaptureAction.COUNTDOWN_CUTOFF) {
            return handleCountdownCutoff(
                text, source, imageUri, effectiveMatch, allMerchants, result, sourceKey,
            )
        }

        if (result.action == CaptureAction.FUTURE_CUTOFF) {
            return handleFutureCutoff(
                text, source, imageUri, effectiveMatch, allMerchants, result, sourceKey,
            )
        }

        if (result.action == CaptureAction.STOP_CLOSED) {
            return handleStopClosure(
                text, source, imageUri, effectiveMatch, allMerchants, result, evidence,
            )
        }

        val previewSlot = futurePreviewSlot(result.slots)
        val previewPromotable = effectiveMatch != null &&
            supportsActivity(effectiveMatch) &&
            effectiveMatch.autoPromotable &&
            evidence.previewWord &&
            previewSlot != null &&
            (isOnlineSupply(effectiveMatch) || evidence.priceOrMenu)

        if (previewPromotable) {
            val target = effectiveMatch!!
            val activity = groupBuyRepository.upsertPreviewCaptured(
                buildPreviewDraft(target, previewSlot!!, text)
            )
            if (activity != null) {
                leadRepository.markAutoCaptured(activity)
                notifyAlert(
                    sourceKey = sourceKey,
                    title = "预告捕获 · ${target.profile.merchant.name}",
                    body = activity.summary.ifBlank { "已登记正式预告，到点可订" },
                    activityId = activity.id,
                )
                return GroupBuyCaptureOutcome.AutoPromoted(
                    activities = listOf(activity),
                    reason = previewReason(target, evidence),
                    hit = evidence.openKeywordHit ?: result.matchedHit,
                )
            }
        }

        // 已绑定发团来源：命中触发且非噪声后，不再被「场次可定位 / 槽位数 / 含糊归属」挡回线索。
        // 默认层要求命中生效开团词；「信号即开团」开关层不要求关键词。未绑定来源即使正文精确命中
        // 商家也只静默留线索；供给形态不支持活动、模糊命中或商家依旧不一致的只留线索。
        val merchantConsistent = watchMerchantId == null ||
            effectiveMatch?.profile?.merchant?.id == watchMerchantId
        val keywordPromotable = watchType != null &&
            effectiveMatch != null &&
            supportsActivity(effectiveMatch) &&
            effectiveMatch.autoPromotable &&
            hasOpenKeyword &&
            merchantConsistent
        val signalPromotable = watchSignalCreates &&
            watchType != null &&
            effectiveMatch != null &&
            supportsActivity(effectiveMatch) &&
            effectiveMatch.autoPromotable &&
            merchantConsistent
        // 具体时刻锚定的强证据层：不再要求明确日期 / 单槽位 / 场次可定位；
        // 日期缺失时草稿回退当日、餐段按 13:00 边界推断，多槽位各自归场。
        val evidencePromotable = watchType != null &&
            effectiveMatch != null &&
            supportsActivity(effectiveMatch) &&
            effectiveMatch.autoPromotable &&
            merchantConsistent &&
            result.specificTime
        val boundPromotable = keywordPromotable || signalPromotable || evidencePromotable

        if (boundPromotable) {
            val target = effectiveMatch!!
            // 多餐段按「日期 + 餐段」（线上团购只按日期）分组，每组各建 / 各并一条；
            // 同组内多个候选由仓储合并补缺、估算→精确单向升级、截单取最早。
            val drafts = watchDrafts(
                match = target,
                slots = result.slots,
                rawText = text,
                signalFallback = signalPromotable,
                watchId = watchId,
            )
            val activities = drafts.mapNotNull { draft ->
                groupBuyRepository.upsertWatchCaptured(draft)
            }
            if (activities.isNotEmpty()) {
                // 同身份、同用餐日的待核实线索随成场转为已自动捕获，离开收件箱但保留回溯证据。
                activities.forEach { leadRepository.markAutoCaptured(it) }
                // 同场补说明 / 重复通知只更新同场摘要、不新增活动；提醒横幅按 30 秒冷却去重。
                notifyAlert(
                    sourceKey = sourceKey,
                    title = "开团捕获 · ${target.profile.merchant.name}",
                    body = activitySummary(activities),
                    activityId = activities.first().id,
                )
                return GroupBuyCaptureOutcome.AutoPromoted(
                    activities = activities,
                    reason = activityReason(target, evidence) + hitClue(openHit),
                    hit = evidence.openKeywordHit ?: result.matchedHit,
                )
            }
        }

        // 未绑定来源（即使正文精确命中商家）静默留线索，由既有核实流程确认归属后再绑定来源。
        val silent = watchType == null || effectiveMatch == null || !effectiveMatch.autoPromotable
        val beforeLeadIds = leadRepository.observePendingLeads().first().map { it.id }.toSet()
        val lead = persistLead(
            text, result.candidateMerchantName, source, imageUri, effectiveMatch, allMerchants, result.slots,
            result.matchedHit,
        )
        val isNewLead = lead.id !in beforeLeadIds
        val reason = when {
            silent ->
                "未绑定到已收录商家：暂归线索收件箱，可就地绑定发团来源；商家别名需手动确认后写入"
            else -> evidence.describe()
        }
        val reasonWithHits = reason + hitClue(openHit)
        // 未绑定 / 模糊命中的明确开团消息静默留线索；绑定商家的待确认线索只在新建时提示一次。
        if (!silent && isNewLead) {
            notifyAlert(
                sourceKey = sourceKey,
                title = "新捕获线索",
                body = lead.candidateMerchantName?.let { "$it：${text.lineSequence().firstOrNull().orEmpty().take(30)}" }
                    ?: text.lineSequence().firstOrNull().orEmpty().take(30),
                activityId = null,
            )
        }
        return GroupBuyCaptureOutcome.LeadCreated(
            lead,
            reason = reasonWithHits,
            silent = silent,
            hit = result.matchedHit,
        )
    }

    /**
     * 持久化收件箱消费段入口：已绑定 AI 托管来源的批次在此组装滑动上下文并执行 `actions[]` 多动作。
     * 批次落地构造只含结构化事实的外发载荷，经 [L2ParserClient]（AuditedL2Transport 出口，
     * 自动写审计与 Token 统计）取回结构化动作并落到既有落盘路径；断网 / 未配齐 / 模型报错 /
     * 结构化结果不可用 → 无感降级本地规则兜底，通知不丢。
     */
    override suspend fun ingestHostedBatch(request: HostedBatchRequest): GroupBuyCaptureOutcome {
        val bound = watchSources?.resolveBound(request.sourceKey) ?: return GroupBuyCaptureOutcome.Ignored
        val watch = (bound as? BoundSourceMatch.Bound)?.source ?: return GroupBuyCaptureOutcome.Ignored
        if (watch.parseMode != ParseMode.AI_HOSTED) return GroupBuyCaptureOutcome.Ignored
        return executeHostedBatch(watch, request.sourceKey, request.current, request.history)
    }

    private suspend fun executeHostedBatch(
        watch: WatchSource,
        sourceKey: String,
        current: List<HostedBatchMessage>,
        history: List<HostedBatchMessage>,
    ): GroupBuyCaptureOutcome {
        val watchType = watch.sourceType
        val watchMerchantId = watch.merchantId
        val watchSignalCreates = watch.signalCreatesActivity
        val watchKeywords = watch.effectiveKeywordList()
        val sourceName = watch.sourceName
        val channelTarget = current.firstOrNull()?.channelTarget
        val isOwnMessage = current.any { it.isOwnMessage }

        val mergedCurrent = mergeBatchText(current)
        val fallback: suspend () -> GroupBuyCaptureOutcome = {
            process(
                text = mergedCurrent,
                source = CaptureLeadSource.NOTIFICATION,
                channelTarget = channelTarget,
                imageUri = null,
                requireActionSignal = true,
                watchType = watchType,
                watchMerchantId = watchMerchantId,
                watchSignalCreates = watchSignalCreates,
                sourceKey = sourceKey,
                watchKeywords = watchKeywords,
                isOwnMessage = isOwnMessage,
                stopClosureContextText = mergedCurrent,
                watchId = watch.id,
            )
        }
        val profile = watchMerchantId?.let { merchants.getMerchant(it) }
        val l2 = l2Client
        if (profile == null || l2 == null) {
            return fallback()
        }

        val redactEnabled = redactBeforeSendProvider()
        val outboundCurrent = if (redactEnabled) Redactor.redact(mergedCurrent).redactedText else mergedCurrent
        val outboundHistory = if (redactEnabled) {
            history.joinToString("\n") { Redactor.redact(it.text).redactedText }
        } else {
            history.joinToString("\n") { it.text }
        }
        val allPoints = pickupPoints?.listAll().orEmpty()
        val pointNamesById = allPoints.associate { it.id to it.name }
        val supportedPointIds = watchSources?.listSupportedPointIds(watch.id).orEmpty()
            .ifEmpty { profile.merchant.defaultPickupPointIds }
        val supportedPoints = watchSources?.listSupportedPoints(watch.id).orEmpty().ifEmpty {
            supportedPointIds.mapNotNull { id -> allPoints.firstOrNull { it.id == id } }
        }
        val openActivities = groupBuyRepository.locateOpenActivities(profile.merchant.id, null, null, null)
            .filterNot { ActivityStageRules.derive(it, clock.nowEpochMillis(), clock.zoneId()) == ActivityStage.ENDED }
        val todayClosedActivities = groupBuyRepository.listTodayClosedOrCutoffActivities(profile.merchant.id)
        val profileContext = operatingProfile?.buildContextText(profile.merchant.id).orEmpty()

        val inferredHistorySlot = inferHostedHistorySlot(
            mergedCurrent = mergedCurrent,
            watch = watch,
            rules = profile.merchant.bookingWindowRules,
            supportsMealSlot = profile.merchant.supplyMode.supportsMealSlot,
        )
        val recentConfirmedActivities = if (inferredHistorySlot != null) {
            groupBuyRepository.listRecentConfirmedByMerchantAndSlot(profile.merchant.id, inferredHistorySlot, 3)
        } else {
            groupBuyRepository.listRecentConfirmedByMerchant(profile.merchant.id, 3)
        }
        val candidatePointIds = supportedPoints.map { it.id }.toSet()
        val lastPickedPointId = groupBuyRepository.resolveLastPickedPointId(
            merchantId = profile.merchant.id,
            watchSourceId = watch.id,
            candidateIds = candidatePointIds,
        )
        val lastPickupPointName = lastPickedPointId?.let { id ->
            supportedPoints.firstOrNull { it.id == id }?.name ?: pointNamesById[id]
        }

        val contextText = buildHostedContext(
            profile = profile,
            supportedPoints = supportedPoints,
            openActivities = openActivities,
            todayClosedActivities = todayClosedActivities,
            redactedHistory = outboundHistory,
            redactedBody = outboundCurrent,
            profileContext = profileContext,
            recentConfirmedActivities = recentConfirmedActivities,
            lastPickupPointName = lastPickupPointName,
            pointNamesById = pointNamesById,
        )
        // 私人备注只经 Guard 在出口兜底剔除；不进上下文拼装（ADR-0012 / ADR-0019）。
        val privateNotes = listOfNotNull(profile.merchant.notes?.trim()).filter { it.isNotEmpty() }

        val result = runHostedParse(
            l2 = l2,
            contextText = contextText,
            privateNotes = privateNotes,
            redactEnabled = redactEnabled,
            sourceLabel = sourceName,
        )
        val actions = result.getOrNull()?.let { HostedActionParser.parseActions(it, clock) }.orEmpty()
        if (result.isFailure || actions.isEmpty()) {
            val fallbackOutcome = fallback()
            persistHostedRerunMarker(
                watch = watch,
                sourceKey = sourceKey,
                rawBatchText = mergedCurrent,
                outcome = fallbackOutcome,
            )
            return fallbackOutcome
        }
        return applyHostedActions(
            actions = actions,
            profile = profile,
            mergedText = mergedCurrent,
            receivedAt = current.maxOfOrNull { it.epochMillis } ?: clock.nowEpochMillis(),
            sourceKey = sourceKey,
            openActivities = openActivities,
            fallback = fallback,
            effectiveDefaultPointIds = supportedPointIds,
            allPoints = allPoints,
        )
    }

    /**
     * 托管单轮解析：可重试的瞬时网络异常按注入退避延迟重试（初始一次 + 最多两次额外尝试）；
     * 认证 / 配额 / 未配置等不可重试错误立即返回。每次真实请求都经 L2 出口如实记审计与 Token 统计，
     * 重试不合并调用，也不绕过传输层。
     */
    private suspend fun runHostedParse(
        l2: L2ParserClient,
        contextText: String,
        privateNotes: List<String>,
        redactEnabled: Boolean,
        sourceLabel: String?,
    ): Result<String> {
        var lastFailure: Throwable? = null
        repeat(MAX_HOSTED_ATTEMPTS) { attempt ->
            val result = l2.parse(
                ParseInput(
                    systemPrompt = HOSTED_ACTION_PROMPT,
                    text = contextText,
                    module = AiModule.NOTIFY_HOSTED,
                    sourceLabel = sourceLabel,
                    redacted = redactEnabled,
                    privateNotes = privateNotes,
                ),
            )
            if (result.isSuccess) return result
            lastFailure = result.exceptionOrNull()
            val retryable = lastFailure?.let { RetryPolicy.isRetryable(it) } ?: false
            if (!retryable || attempt == MAX_HOSTED_ATTEMPTS - 1) {
                return Result.failure(lastFailure ?: IllegalStateException("AI 解析失败"))
            }
            hostedRetryDelay(attempt + 1)
        }
        return Result.failure(lastFailure ?: IllegalStateException("AI 解析失败"))
    }

    /**
     * 托管瞬断全部重试失败后，把本地规则安全兜底落到的活动记为待重跑；
     * 落停接线索 / 忽略 / 已关单的结果不产生重跑标记。
     */
    private suspend fun persistHostedRerunMarker(
        watch: WatchSource,
        sourceKey: String,
        rawBatchText: String,
        outcome: GroupBuyCaptureOutcome,
    ) {
        val store = hostedRerunStore ?: return
        val activityId = when (outcome) {
            is GroupBuyCaptureOutcome.AutoPromoted -> outcome.activities.firstOrNull()?.id
            is GroupBuyCaptureOutcome.CutoffUpdated -> outcome.activity.id
            else -> null
        }
        if (activityId == null) return
        store.saveHostedRerun(
            HostedRerunMarker(
                activityId = activityId,
                sourceKey = sourceKey,
                sourceName = watch.sourceName,
                rawBatchText = rawBatchText.trim(),
                capturedAtEpochMillis = clock.nowEpochMillis(),
            ),
        )
    }

    /**
     * 单场活动一键重跑 AI 托管：从已暂存的降级上下文重建批次请求，复用同一托管落地链路；
     * 成功落地后清除待重跑标记，仍失败则保留标记并回传结果供界面温和提示稍后重试。
     */
    suspend fun retryHostedActivity(activityId: String): GroupBuyCaptureOutcome {
        val store = hostedRerunStore ?: return GroupBuyCaptureOutcome.Ignored
        val marker = store.getHostedRerun(activityId) ?: return GroupBuyCaptureOutcome.Ignored
        val request = HostedBatchRequest(
            sourceKey = marker.sourceKey,
            current = listOf(
                HostedBatchMessage(
                    id = activityId,
                    text = marker.rawBatchText,
                    epochMillis = marker.capturedAtEpochMillis,
                    channelTarget = null,
                    isOwnMessage = false,
                ),
            ),
            history = emptyList(),
        )
        val outcome = ingestHostedBatch(request)
        if (outcome is GroupBuyCaptureOutcome.AutoPromoted ||
            outcome is GroupBuyCaptureOutcome.CutoffUpdated
        ) {
            store.clearHostedRerun(activityId)
        }
        return outcome
    }

    private suspend fun inferHostedHistorySlot(
        mergedCurrent: String,
        watch: WatchSource,
        rules: List<BookingWindowRule>,
        supportsMealSlot: Boolean,
    ): CampusMealSlot? {
        if (!supportsMealSlot) return null
        val keywords = resolveKeywords(globalKeywordsProvider(), watch.effectiveKeywordList())
        val parsed = parser.parse(mergedCurrent, clock, keywords, watch.sourceType)
        val explicitSlot = parsed.slots.firstNotNullOfOrNull { it.bucket.toMealSlot() }
        if (explicitSlot != null) return explicitSlot
        val configuredRules = rules.filter { it.isConfigured }
        if (configuredRules.isEmpty()) return null
        val windowMatch = BookingWindowResolver.resolve(clock.nowEpochMillis(), clock.zoneId(), configuredRules)
        return windowMatch?.slot ?: configuredRules.singleOrNull()?.slot
    }

    /** 合并批次内连发消息：按行指纹去重，保留互补的菜单 / 卡片 / 取餐点片段。 */
    private fun mergeBatchText(messages: List<HostedBatchMessage>): String =
        messages.map { it.text }
            .reduceOrNull { acc, item -> MessageLineDedupe.mergeDistinct(acc, item) ?: acc }
            .orEmpty()

    /**
     * 组装托管上下文（ADR-0019）：商家基本信息 + 预订窗口（含常规取餐时刻与默认取餐点）与发团规律 +
     * 来源常用取餐点 + 上次选点记忆 + 画像规律 + 进行中活动 + 今日已截团摘要 + 同店近期已确认活动；私人备注绝不出现。
     */
    internal fun buildHostedContext(
        profile: MerchantProfile,
        supportedPoints: List<PickupPoint>,
        openActivities: List<GroupBuyActivity>,
        todayClosedActivities: List<GroupBuyActivity>,
        redactedHistory: String,
        redactedBody: String,
        profileContext: String = "",
        recentConfirmedActivities: List<GroupBuyActivity> = emptyList(),
        lastPickupPointName: String? = null,
        pointNamesById: Map<String, String> = supportedPoints.associate { it.id to it.name },
    ): String {
        val zone = clock.zoneId()
        val pointNames = supportedPoints.map { it.name }.filter { it.isNotBlank() }
        val activityLines = openActivities.map { activity ->
            val date = activity.mealDateEpochDay
                ?.let { LocalDate.ofEpochDay(it) }
                ?.toString() ?: "日期待补"
            val slot = activity.mealSlot?.displayName.orEmpty()
            val summary = activity.summary.ifBlank { "未填摘要" }
            "· [${activity.id}] $date $slot：$summary"
        }
        val closedLines = todayClosedActivities.map { activity ->
            val slot = activity.mealSlot?.displayName.orEmpty()
            val cutoffStr = activity.cutoffAtEpochMillis?.let { formatHHmm(it, zone) } ?: "已关闭"
            val summary = activity.summary.ifBlank { "未填摘要" }
            "· [${activity.id}] 今日$slot（截单 $cutoffStr）：$summary"
        }
        val recentLines = recentConfirmedActivities.take(3).map { activity ->
            val date = activity.mealDateEpochDay?.let { LocalDate.ofEpochDay(it).toString() } ?: "日期待补"
            val slot = activity.mealSlot?.displayName.orEmpty()
            val timeParts = buildList {
                activity.openAtEpochMillis?.let { add("开订 ${formatHHmm(it, zone)}") }
                activity.cutoffAtEpochMillis?.let { add("截单 ${formatHHmm(it, zone)}") }
                activity.pickupAtEpochMillis?.let { add("取餐 ${formatHHmm(it, zone)}") }
            }
            val timesText = if (timeParts.isEmpty()) "时间待补" else timeParts.joinToString(" ")
            val recentPointNames = activity.offeredPickupPointIds
                .mapNotNull { id -> pointNamesById[id]?.takeIf { it.isNotBlank() } }
            val pointsText = if (recentPointNames.isEmpty()) "" else " 取餐点：${recentPointNames.joinToString("、")}"
            val slotSegment = if (slot.isNotEmpty()) " $slot" else ""
            "· $date$slotSegment：$timesText$pointsText"
        }
        val ruleSummary = formatMerchantRuleSummary(profile, pointNamesById)
        return buildString {
            append("已知商家：").append(profile.merchant.name)
            append("（").append(profile.merchant.supplyMode.displayName).append("）\n")
            if (ruleSummary.isNotEmpty()) {
                append("商家预订窗口与发团规律：").append(ruleSummary).append("\n")
            }
            append("常用取餐点：").append(if (pointNames.isEmpty()) "无" else pointNames.joinToString("、")).append("\n")
            if (!lastPickupPointName.isNullOrBlank()) {
                append("上次常选取餐点：").append(lastPickupPointName).append("\n")
            }
            if (profileContext.isNotEmpty()) {
                append(profileContext).append("\n")
            }
            append("进行中活动：").append(if (activityLines.isEmpty()) "无" else "\n" + activityLines.joinToString("\n"))
            if (closedLines.isNotEmpty()) {
                append("\n今日已截团/已结束活动：\n").append(closedLines.joinToString("\n"))
            }
            if (recentLines.isNotEmpty()) {
                append("\n同店近期已确认活动（仅供参考）：\n").append(recentLines.joinToString("\n"))
            }
            if (redactedHistory.isNotBlank()) {
                append("\n历史上下文（此前通知，仅供参考）：\n").append(redactedHistory)
            }
            append("\n本次待处理新消息：\n").append(redactedBody)
        }
    }

    private fun formatHHmm(epochMillis: Long, zone: java.time.ZoneId): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalTime()
            .let { t -> "%02d:%02d".format(t.hour, t.minute) }

    internal fun formatMerchantRuleSummary(
        profile: MerchantProfile,
        pointNamesById: Map<String, String> = emptyMap(),
    ): String {
        val parts = mutableListOf<String>()
        val rules = profile.merchant.bookingWindowRules.filter { it.isConfigured }
        if (rules.isNotEmpty()) {
            val winText = rules.joinToString("；") { r ->
                val open = MealBookingWindow.formatMinute(r.openMinuteOfDay)
                val cutoff = MealBookingWindow.formatMinute(r.cutoffMinuteOfDay)
                val pickup = MealBookingWindow.formatMinute(r.pickupMinuteOfDay)
                val offset = when (r.openDayOffset) {
                    0 -> "当日"
                    1 -> "前一天"
                    else -> "提前${r.openDayOffset}天"
                }
                val repeat = when (r.repeat) {
                    BookingRepeat.DAILY -> "每天"
                    BookingRepeat.WEEKLY -> "每周"
                    BookingRepeat.MONTHLY -> "每月"
                }
                val timing = buildString {
                    append(repeat)
                    if (open.isNotEmpty()) append(' ').append(offset).append(' ').append(open).append(" 开订")
                    if (cutoff.isNotEmpty()) {
                        append(if (open.isNotEmpty()) "→" else " ")
                        if (r.cutoffDayOffset > 0) append("提前").append(r.cutoffDayOffset).append("天 ")
                        append(cutoff).append(" 截单")
                    }
                    if (pickup.isNotEmpty()) {
                        append(if (open.isNotEmpty() || cutoff.isNotEmpty()) " · 取餐 " else " 取餐 ")
                        append(pickup)
                    }
                }
                "${r.slot.displayName}($timing)"
            }
            parts += "预订窗口：$winText"
        }
        val defaultPointIds = profile.merchant.defaultPickupPointIds
        if (defaultPointIds.isNotEmpty()) {
            val defaultPointLabels = defaultPointIds.map { id ->
                pointNamesById[id]?.takeIf { it.isNotBlank() } ?: id
            }
            parts += "默认取餐点：${defaultPointLabels.joinToString("、")}"
        }
        profile.merchant.ruleNote?.trim()?.takeIf { it.isNotEmpty() }?.let {
            parts += "发团规律说明：$it"
        }
        return parts.joinToString("｜")
    }

    /**
     * 按顺序原子执行托管动作列表：新建 / 合并更新 / 纯停接关单走既有仓储与关单链路；跳过不落库。
     * 同一批次内按目标活动 id 与归场键去重；重复消费 / 重试由仓储作用域归并兜底，不产生重复开团活动。
     */
    private suspend fun applyHostedActions(
        actions: List<HostedAction>,
        profile: MerchantProfile,
        mergedText: String,
        receivedAt: Long,
        sourceKey: String?,
        openActivities: List<GroupBuyActivity>,
        fallback: suspend () -> GroupBuyCaptureOutcome,
        effectiveDefaultPointIds: List<String> = profile.merchant.defaultPickupPointIds,
        allPoints: List<PickupPoint> = emptyList(),
    ): GroupBuyCaptureOutcome {
        val knownIds = openActivities.map { it.id }.toSet()
        val landed = mutableListOf<GroupBuyActivity>()
        val closed = mutableListOf<GroupBuyActivity>()
        val appliedTargets = mutableSetOf<String>()

        for (action in actions) {
            when (action.type) {
                HostedActionType.SKIP -> continue
                HostedActionType.STOP_CLOSE -> {
                    // 回指目标只接受上下文中出现过的进行中活动 id；缺失时按唯一定位兜底。
                    val target = action.targetActivityId?.let { id ->
                        groupBuyRepository.getActivity(id)?.takeIf { it.id in knownIds }
                    } ?: openActivities.singleOrNull()
                    if (target == null || target.merchantId != profile.merchant.id) return fallback()
                    if (!appliedTargets.add(target.id)) continue
                    val closedActivity = groupBuyRepository.autoCloseActivity(target.id) ?: return fallback()
                    // 与本地停接链路同一关单出口：撤回落出提醒。
                    dismissalPort.dismissActivity(closedActivity.id)
                    closed += closedActivity
                }
                HostedActionType.CREATE, HostedActionType.MERGE_UPDATE -> {
                    // 只要开订或截单时刻已确定，不再仅因缺少取餐点/取餐时间降为待核实；
                    // 仅当开订与截单均缺失时才标待核实。
                    val verificationPending = action.type == HostedActionType.CREATE &&
                        action.hasNoBookingTime()
                    val draft = hostedDraft(
                        profile = profile,
                        action = action,
                        rawText = mergedText,
                        receivedAt = receivedAt,
                        verificationPending = verificationPending,
                        effectiveDefaultPointIds = effectiveDefaultPointIds,
                        allPoints = allPoints,
                    )
                    val activity = if (action.type == HostedActionType.MERGE_UPDATE) {
                        val targetId = action.targetActivityId
                        val target = targetId?.let { groupBuyRepository.getActivity(it) }
                        // 未知 / 跨商家 / 已关闭 / 不在上下文内的目标 id 一律视为非法，回退本地兜底。
                        if (targetId == null || target == null ||
                            target.merchantId != profile.merchant.id || target.isClosed || target.id !in knownIds
                        ) return fallback()
                        if (!appliedTargets.add(target.id)) continue
                        // 目标合法但跨场次（同日不同餐段 / 不同接龙）：不并入错误场次，也不丢 AI 解析结果，
                        // 清掉指向错误目标的 id 后按新建走既有去重链路，落到本场次或按作用域新建。
                        groupBuyRepository.mergeCapturedActivity(target.id, draft)
                            ?: groupBuyRepository.upsertWatchCaptured(draft.copy(id = null))
                    } else {
                        groupBuyRepository.upsertWatchCaptured(draft)
                    }
                    if (activity == null) return fallback()
                    leadRepository.markAutoCaptured(activity)
                    notifyAlert(
                        sourceKey = sourceKey,
                        title = "开团捕获 · ${profile.merchant.name}",
                        body = activity.summary.ifBlank { "已登记开团活动" },
                        activityId = activity.id,
                    )
                    landed += activity
                    appliedTargets += activity.id
                }
            }
        }
        return when {
            landed.isNotEmpty() -> GroupBuyCaptureOutcome.AutoPromoted(landed)
            closed.isNotEmpty() -> GroupBuyCaptureOutcome.ClosedExisting(closed)
            else -> GroupBuyCaptureOutcome.Ignored
        }
    }

    /** CREATE 动作是否缺开订与截单时刻：仅有取餐或三时间全空才归待核实（ADR-0019）。 */
    private fun HostedAction.hasNoBookingTime(): Boolean =
        openAtEpochMillis == null && cutoffAtEpochMillis == null

    /** 清理模型偶发带出的「AI 推测·待核实：」前缀，摘要正文只保留人话内容。 */
    private fun sanitizeHostedSummary(raw: String): String =
        raw.trim().replace(Regex("^AI\\s*推测\\s*[·:：\\-]\\s*待核实\\s*[:：]?\\s*"), "").trim()

    /** AI 结构化草稿：时间 / 取餐点 / 摘要回填，缺省经 [GroupBuyAutofillResolver] 补全；场次归并与去重仍由仓储完成。 */
    private suspend fun hostedDraft(
        profile: MerchantProfile,
        action: HostedAction,
        rawText: String,
        receivedAt: Long,
        verificationPending: Boolean = false,
        effectiveDefaultPointIds: List<String> = profile.merchant.defaultPickupPointIds,
        allPoints: List<PickupPoint> = emptyList(),
    ): GroupBuyActivityDraft {
        val supplyMode = action.supplyMode ?: profile.merchant.supplyMode
        val mode = GroupBuyActivityMode.fromSupplyMode(supplyMode)
        val isCampusMeal = mode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL
        val zone = clock.zoneId()
        // 用餐日与餐段优先以取餐/截单时刻为锚点，避免前晚开订（openAt 在前一天）误落到前一天晚餐。
        val anchor = action.pickupAtEpochMillis ?: action.cutoffAtEpochMillis ?: action.openAtEpochMillis
        val explicitTextSlot = if (supplyMode.supportsMealSlot) {
            parser.parse(rawText, clock).slots.firstNotNullOfOrNull { it.bucket.toMealSlot() }
        } else {
            null
        }
        // 简短接龙可能只有开订时间或没有任何时间。唯一命中窗口时补足用餐日和餐段，仍保留待核实状态。
        val window = if (isCampusMeal && action.pickupAtEpochMillis == null && action.cutoffAtEpochMillis == null) {
            BookingWindowResolver.resolve(anchor ?: clock.nowEpochMillis(), zone, profile.merchant.bookingWindowRules)
                ?.takeIf { explicitTextSlot == null || it.slot == explicitTextSlot }
        } else null
        val mealDate = window?.mealDateEpochDay
            ?: anchor?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay() }
        val mealSlot = window?.slot ?: if (supplyMode.supportsMealSlot && anchor != null) {
            if (action.pickupAtEpochMillis == null && action.cutoffAtEpochMillis == null && explicitTextSlot != null) {
                explicitTextSlot
            } else {
                when (MealSession.sessionOf(anchor, zone)) {
                    MealSession.LUNCH -> CampusMealSlot.LUNCH
                    MealSession.EVENING -> CampusMealSlot.DINNER
                }
            }
        } else {
            null
        }
        val configuredRules = if (isCampusMeal) {
            profile.merchant.bookingWindowRules.filter { it.isConfigured }
        } else {
            emptyList()
        }
        val matchedRule = mealSlot?.let { slot -> configuredRules.firstOrNull { it.slot == slot } }
        val recentSameSlot = if (isCampusMeal && mealSlot != null) {
            groupBuyRepository.listRecentConfirmedByMerchantAndSlot(profile.merchant.id, mealSlot, 3)
        } else {
            emptyList()
        }
        val rawActionPointId = action.pickupPointId?.trim()?.takeIf { it.isNotEmpty() }
        val validatedPickupPointId = rawActionPointId?.takeIf { id -> allPoints.any { it.id == id } }
        val explicitPointIds = when {
            validatedPickupPointId != null -> listOf(validatedPickupPointId)
            allPoints.isNotEmpty() -> {
                val pointMatcher = PickupPointMatcher()
                listOfNotNull(
                    rawActionPointId,
                    action.pickupPointRaw?.takeIf { it.isNotBlank() },
                    rawText.takeIf { it.isNotBlank() },
                )
                    .asSequence()
                    .map { candidate -> pointMatcher.match(candidate, allPoints).map { it.point.id }.distinct() }
                    .firstOrNull { it.isNotEmpty() }
                    .orEmpty()
            }
            else -> emptyList()
        }
        val autofill = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = action.pickupAtEpochMillis,
            explicitPointIds = explicitPointIds,
            cutoffAtEpochMillis = action.cutoffAtEpochMillis,
            mealDateEpochDay = if (isCampusMeal) mealDate else null,
            matchedRule = matchedRule,
            effectiveDefaultPointIds = effectiveDefaultPointIds,
            recentConfirmedSameSlot = if (isCampusMeal) recentSameSlot else emptyList(),
            zoneId = zone,
            mealSlot = mealSlot,
        )
        val rawSummary = action.summary?.takeIf { it.isNotBlank() }
            ?: rawText.lineSequence().firstOrNull().orEmpty()
        // 不再往摘要正文拼接「AI 推测·待核实：」前缀，界面以独立轻量徽章展示。
        val summary = sanitizeHostedSummary(rawSummary)
        val opening = action.openAtEpochMillis?.let { proposed ->
            val local = Instant.ofEpochMilli(proposed).atZone(zone)
            val copiedWindow = proposed > receivedAt && configuredRules.any { rule ->
                rule.slot == mealSlot && rule.openMinuteOfDay == local.hour * 60 + local.minute &&
                    BookingWindowResolver.resolve(proposed, zone, listOf(rule))?.mealDateEpochDay == mealDate
            }
            if (copiedWindow && com.campuseats.parser.GroupBuyTimeParser.parse(rawText, clock).none { slot ->
                    slot.openMinuteOfDay?.let { slot.millis(zone, it) > receivedAt } == true
                }
            ) receivedAt else proposed
        }
        return GroupBuyActivityDraft(
            id = action.targetActivityId,
            merchantId = profile.merchant.id,
            activityMode = mode,
            channelEntryId = profile.preferredChannel?.id,
            openAtEpochMillis = opening,
            cutoffAtEpochMillis = action.cutoffAtEpochMillis,
            cutoffIsEstimated = false,
            pickupAtEpochMillis = if (isCampusMeal) autofill.pickupAtEpochMillis else action.pickupAtEpochMillis,
            summary = summary,
            pickupPointId = validatedPickupPointId ?: autofill.providedPickupPointIds.firstOrNull(),
            pickupPointRaw = action.pickupPointRaw,
            providedPickupPointIds = autofill.providedPickupPointIds,
            timeSource = TimeSource.AI,
            mealDateEpochDay = mealDate,
            mealSlot = mealSlot,
            mealDateResolved = action.openAtEpochMillis != null,
            mealSlotResolved = supplyMode.supportsMealSlot && anchor != null,
            bookingKey = BookingIdentityKey.fromText(rawText),
            bookingState = BookingState.UNKNOWN,
            pendingVerification = verificationPending,
            autoCaptured = true,
        )
    }

    /** 命中开团词的可解释线索：命中词 + 来源词表（全局 / 本群）。 */
    private fun hitClue(hit: KeywordHit?): String =
        if (hit == null) "" else "；命中开团词「${hit.keyword}」(${hit.origin.displayName})"

    private data class ResolvedScope(
        val dateEpochDay: Long?,
        val mealSlot: CampusMealSlot?,
        val bookingKey: String?,
    )

    /**
     * 倒计时 / 停接消息的场次定位：正文明确日期 / 餐段优先；缺失时用商家预订窗口推断；
     * 仍不足则保留待确认线索，不静默猜测。线上团购无餐段与用餐日归场，只按商家 + 接龙标识定位。
     */
    private fun resolveScope(result: L1ParseResult, merchant: com.campuseats.storage.Merchant, text: String): ResolvedScope {
        val bookingKey = BookingIdentityKey.fromText(text)
        if (!merchant.supplyMode.supportsMealSlot) {
            return ResolvedScope(dateEpochDay = null, mealSlot = null, bookingKey = bookingKey)
        }
        val slot = result.slots.firstOrNull()
        val inferred = BookingWindowResolver.resolve(
            clock.nowEpochMillis(),
            clock.zoneId(),
            merchant.bookingWindowRules,
        )
        val date = when {
            slot?.hasExplicitDate == true -> slot.dateEpochDay
            else -> slot?.dateEpochDay ?: inferred?.mealDateEpochDay
        }
        val mealSlot = slot?.bucket?.toMealSlot() ?: inferred?.slot
        return ResolvedScope(date, mealSlot, bookingKey)
    }

    /** 停接场次定位结论：唯一定位到一场可关闭活动，或给出不可唯一定位的原因。 */
    private sealed interface StopClosureDecision {
        data class Located(val activity: GroupBuyActivity) : StopClosureDecision
        data class NotLocated(val reason: StopClosureLocatability) : StopClosureDecision
    }

    /**
     * 明确停接联动：唯一未结束活动才关闭并同步提醒；来源未绑定 / 场次身份残缺 / 多场并存 /
     * 无可关闭活动时只落待核实线索，不新建活动、不改人工开团 / 截单 / 取餐时间。
     */
    private suspend fun handleStopClosure(
        text: String,
        source: CaptureLeadSource,
        imageUri: String?,
        match: MerchantMatch?,
        allMerchants: List<MerchantProfile>,
        result: L1ParseResult,
        evidence: OpenEvidence,
    ): GroupBuyCaptureOutcome {
        val decision = evaluateStopClosure(result, evidence, match, text)
        if (decision is StopClosureDecision.Located) {
            val closed = groupBuyRepository.autoCloseActivity(decision.activity.id)
            if (closed != null) {
                // 关单后立即撤回这些活动尚未触发的闹钟，并删除已同步的日历事件。
                dismissalPort.dismissActivity(closed.id)
                return GroupBuyCaptureOutcome.ClosedExisting(listOf(closed))
            }
        }
        val reason = (decision as? StopClosureDecision.NotLocated)?.reason
            ?: StopClosureLocatability.NO_MATCHING_ACTIVITY
        val stopLead = persistLead(
            text, result.candidateMerchantName, source, imageUri, match, allMerchants, result.slots,
            result.matchedHit,
        )
        return GroupBuyCaptureOutcome.LeadCreated(
            lead = stopLead,
            reason = "停接线索：${reason.confirmationHint}；${evidence.describe()}",
            silent = match == null || !match.autoPromotable,
            reasonCode = reason,
            hit = result.matchedHit,
        )
    }

    private suspend fun evaluateStopClosure(
        result: L1ParseResult,
        evidence: OpenEvidence,
        match: MerchantMatch?,
        text: String,
    ): StopClosureDecision {
        // 仅 ① 渠道精确绑定 / ② 名称别名两级可参与停接关单；③ 模糊命中与未归属只落线索，绝不自动关单。
        if (match == null || !match.autoPromotable) {
            return StopClosureDecision.NotLocated(StopClosureLocatability.SOURCE_NOT_BOUND)
        }
        val scope = resolveScope(result, match.profile.merchant, text)
        val targets = groupBuyRepository.locateOpenActivities(
            match.profile.merchant.id,
            scope.dateEpochDay,
            scope.mealSlot,
            scope.bookingKey,
        )
        // 同作用域多场并存：不能静默选一场关闭，其他场次与独立接龙保留原状态。
        if (targets.size > 1) {
            return StopClosureDecision.NotLocated(StopClosureLocatability.MULTIPLE_MATCHING_ACTIVITIES)
        }
        // 线上团购不按用餐日 / 餐段归场，日期或餐段单侧缺失不构成身份残缺。
        val campusMeal = match.profile.merchant.supplyMode.supportsMealSlot
        val identityReason = when {
            !campusMeal -> null
            result.explicitDate && !evidence.mealBucket -> StopClosureLocatability.DATE_ONLY_NO_MEAL_SLOT
            !result.explicitDate && evidence.mealBucket -> StopClosureLocatability.MEAL_SLOT_ONLY_NO_DATE
            !result.explicitDate && !evidence.mealBucket -> StopClosureLocatability.NO_SLOT_IDENTITY
            else -> null
        }
        // 日期 / 餐段只给一端时不自动归场；两者都缺沿用商家预订窗口推断的定位基线。
        if (identityReason == StopClosureLocatability.DATE_ONLY_NO_MEAL_SLOT ||
            identityReason == StopClosureLocatability.MEAL_SLOT_ONLY_NO_DATE
        ) {
            return StopClosureDecision.NotLocated(identityReason)
        }
        return if (targets.size == 1) {
            StopClosureDecision.Located(targets.first())
        } else {
            StopClosureDecision.NotLocated(identityReason ?: StopClosureLocatability.NO_MATCHING_ACTIVITY)
        }
    }

    private suspend fun handleCountdownCutoff(
        text: String,
        source: CaptureLeadSource,
        imageUri: String?,
        match: MerchantMatch?,
        allMerchants: List<MerchantProfile>,
        result: L1ParseResult,
        sourceKey: String?,
    ): GroupBuyCaptureOutcome {
        if (match == null || !match.autoPromotable) {
            val lead = persistLead(
                text, result.candidateMerchantName, source, imageUri, match, allMerchants, result.slots,
                result.matchedHit,
            )
            return GroupBuyCaptureOutcome.LeadCreated(
                lead = lead,
                reason = "截单倒计时：未绑定到可自动处理的商家",
                silent = true,
                hit = result.matchedHit,
            )
        }
        val merchant = match.profile.merchant
        val scope = resolveScope(result, merchant, text)
        val candidates = groupBuyRepository.locateOpenActivities(
            merchant.id, scope.dateEpochDay, scope.mealSlot, scope.bookingKey,
        )
        if (candidates.size != 1) {
            val lead = persistLead(
                text, result.candidateMerchantName, source, imageUri, match, allMerchants, result.slots,
                result.matchedHit,
            )
            return GroupBuyCaptureOutcome.LeadCreated(
                lead = lead,
                reason = "截单倒计时：场次待确认，其他场次保留原状态",
                silent = false,
                hit = result.matchedHit,
            )
        }
        val target = candidates.first()
        val minutes = result.countdownCutoffMinutes ?: 0
        val cutoffAt = clock.nowEpochMillis() + minutes.coerceAtLeast(0) * 60_000L
        val updated = groupBuyRepository.applyCountdownCutoff(target.id, cutoffAt)
        if (updated == null) {
            val lead = persistLead(
                text, result.candidateMerchantName, source, imageUri, match, allMerchants, result.slots,
                result.matchedHit,
            )
            return GroupBuyCaptureOutcome.LeadCreated(
                lead = lead,
                reason = "人工确认场次：倒计时不覆盖截单时间",
                silent = true,
                hit = result.matchedHit,
            )
        }
        // 截单时间更新后重排该场未触发的提醒。
        activitySavedPort.onActivitySaved(updated.id)
        notifyAlert(
            sourceKey = sourceKey,
            title = "截单更新 · ${merchant.name}",
            body = updated.summary.ifBlank { "已更新截单时间，场次仍在接单" },
            activityId = updated.id,
        )
        return GroupBuyCaptureOutcome.CutoffUpdated(
            activity = updated,
            reason = "倒计时 ${minutes} 分钟截单；场次仍在接单",
        )
    }

    /**
     * 未来截单预告：唯一定位到进行中活动时补齐 / 更新 cutoffAt；人工锁定不覆盖；
     * 0 场 / 多场 / 受保护时落待核实开团活动并保留原文。全程不关闭活动、不取消提醒。
     */
    private suspend fun handleFutureCutoff(
        text: String,
        source: CaptureLeadSource,
        imageUri: String?,
        match: MerchantMatch?,
        allMerchants: List<MerchantProfile>,
        result: L1ParseResult,
        sourceKey: String?,
    ): GroupBuyCaptureOutcome {
        val futureCutoff = result.futureCutoff ?: return GroupBuyCaptureOutcome.Ignored
        if (match == null || !match.autoPromotable) {
            val lead = persistLead(
                text, result.candidateMerchantName, source, imageUri, match, allMerchants, result.slots,
                result.matchedHit,
            )
            return GroupBuyCaptureOutcome.LeadCreated(
                lead = lead,
                reason = "未来截单预告：未绑定到可自动处理的商家",
                silent = true,
                hit = result.matchedHit,
            )
        }
        val merchant = match.profile.merchant
        val scope = resolveScope(result, merchant, text)
        val candidates = groupBuyRepository.locateOpenActivities(
            merchant.id, scope.dateEpochDay, scope.mealSlot, scope.bookingKey,
        )
        if (candidates.size == 1) {
            val target = candidates.first()
            val updated = groupBuyRepository.applyCountdownCutoff(target.id, futureCutoff.atEpochMillis)
            if (updated != null) {
                activitySavedPort.onActivitySaved(updated.id)
                notifyAlert(
                    sourceKey = sourceKey,
                    title = "截单更新 · ${merchant.name}",
                    body = updated.summary.ifBlank { "已更新截单时间，场次仍在接单" },
                    activityId = updated.id,
                )
                return GroupBuyCaptureOutcome.CutoffUpdated(
                    activity = updated,
                    reason = "未来截单 ${formatHHmm(futureCutoff.atEpochMillis, clock.zoneId())}；场次仍在接单",
                )
            }
            // 人工锁定：不覆盖，落到待核实活动保留原文。
        }
        val draft = buildWatchDraft(
            match = match,
            slot = result.slots.firstOrNull(),
            rawText = text,
            watchId = null,
        ).copy(
            cutoffAtEpochMillis = futureCutoff.atEpochMillis,
            pendingVerification = true,
            timeSource = TimeSource.LOCAL_RULE,
        )
        // 0 场 / ≥2 场无法唯一定位，或人工锁定不覆盖：不并入既有进行中场次，
        // 单独落一条待核实活动保留原文，避免含糊预告被静默归并进错误场次。
        val activity = groupBuyRepository.upsert(draft.copy(autoCaptured = true, id = null))
        leadRepository.markAutoCaptured(activity)
        notifyAlert(
            sourceKey = sourceKey,
            title = "截单预告 · ${merchant.name}",
            body = activity.summary.ifBlank { "截单时间待核实，保留原文" },
            activityId = activity.id,
        )
        return GroupBuyCaptureOutcome.AutoPromoted(
            activities = listOf(activity),
            reason = "未来截单预告：场次待核实，保留原文",
            hit = result.matchedHit,
        )
    }

    private fun isOnlineSupply(match: MerchantMatch): Boolean =
        !match.profile.merchant.supplyMode.supportsMealSlot

    private fun MealSession.toMealSlot(): CampusMealSlot =
        if (this == MealSession.LUNCH) CampusMealSlot.LUNCH else CampusMealSlot.DINNER

    /** 仅「校园团餐 / 线上团购」形态可成场；常驻外卖、零售品牌只落线索。 */
    private fun supportsActivity(match: MerchantMatch): Boolean =
        match.profile.merchant.supplyMode.supportsGroupBuyActivity

    private fun activityReason(match: MerchantMatch, evidence: OpenEvidence): String = buildString {
        append("正文明确开订")
        val clues = mutableListOf<String>()
        evidence.openKeywordHit?.let { clues += "开团词「${it.keyword}」(${it.origin.displayName})" }
        if (evidence.atAll) clues += "@所有人"
        if (evidence.explicitDate) clues += "明确日期"
        if (evidence.specificTime) clues += "具体时刻"
        if (evidence.mealBucket) clues += "餐段线索"
        if (evidence.priceOrMenu) clues += "价格/菜单片段"
        if (clues.isNotEmpty()) append("；依据：" + clues.joinToString("、"))
        append("；归属商家：" + match.profile.merchant.name)
    }

    private suspend fun notifyAlert(sourceKey: String?, title: String, body: String, activityId: String?) {
        if (!alertsEnabled()) return
        val key = sourceKey?.takeIf { it.isNotBlank() } ?: DEFAULT_ALERT_KEY
        val now = clock.nowEpochMillis()
        val last = lastAlertAtBySource[key]
        if (last != null && now - last < ALERT_COOLDOWN_MILLIS) return
        lastAlertAtBySource[key] = now
        alerts.show(CaptureAlert(title = title, body = body, sourceKey = key, activityId = activityId))
    }

    /**
     * 已绑定发团来源自动建活动的时间填充：
     * - 校园团餐：消息没写时刻时沿用同场次最近一次历史活动的开团 / 截单 / 取餐时刻并标「参考上次」；
     *   同场次无历史则不跨场次套用另一场的时间，按当前时刻建活动，取餐 / 截单留空，界面以群通知为准；
     * - 线上团购 / 常驻外卖：不填取餐时刻，缺截单时留空，界面以群通知为准；
     * - 全新商家无历史：按当前时刻已开团创建。
     */
    private suspend fun buildWatchDraft(
        match: MerchantMatch,
        slot: ParsedSlot?,
        rawText: String,
        signalFallback: Boolean = false,
        watchId: String? = null,
    ): GroupBuyActivityDraft {
        val zone = clock.zoneId()
        val merchant = match.profile.merchant
        val mode = GroupBuyActivityMode.fromSupplyMode(merchant.supplyMode)
        val isCampusMeal = mode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL
        val explicitTextSlot = if (isCampusMeal) slot?.bucket?.toMealSlot() else null
        // 未写明日期时，前晚开订并截单的窗口也按次日归场。
        val rawWindowMatch = if (isCampusMeal && slot?.hasExplicitDate != true && merchant.bookingWindowRules.isNotEmpty()) {
            BookingWindowResolver.resolve(clock.nowEpochMillis(), zone, merchant.bookingWindowRules)
        } else null
        val windowMatch = rawWindowMatch?.takeIf {
            explicitTextSlot == null || it.slot == explicitTextSlot
        }
        val today = windowMatch?.mealDateEpochDay ?: slot?.dateEpochDay ?: clock.today().toEpochDay()
        val reuse = slot == null ||
            (slot.openMinuteOfDay == null && slot.cutoffMinuteOfDay == null && slot.pickupMinuteOfDay == null)

        // 正文显式餐段优先于窗口推断与单规则兜底；仅缺餐段时才回落到窗口 / 单规则 / 13:00 边界。
        val configuredRules = if (isCampusMeal) {
            merchant.bookingWindowRules.filter { it.isConfigured }
        } else emptyList()
        val rawMealSlot = if (isCampusMeal) {
            explicitTextSlot
                ?: windowMatch?.slot
                ?: if (configuredRules.size == 1) {
                    configuredRules.single().slot
                } else {
                    MealSession.sessionOf(clock.nowEpochMillis(), zone).toMealSlot()
                }
        } else null
        val matchedRule = when {
            !isCampusMeal || configuredRules.isEmpty() -> null
            explicitTextSlot != null -> configuredRules.firstOrNull { it.slot == explicitTextSlot }
            configuredRules.size == 1 -> configuredRules.single()
            else -> configuredRules.firstOrNull { it.slot == rawMealSlot }
        }
        val matchedBookingRule = matchedRule?.takeIf {
            slot?.openMinuteOfDay == null && slot?.cutoffMinuteOfDay == null
        }
        val inferredMealSlot = matchedRule?.slot ?: rawMealSlot
        // 历史模板回填：原文未明示凌晨 / 半夜时，拒绝沿用落在 00:00–06:00 的倒挂早段时刻；
        // 取餐时刻与餐段倒挂（午餐过晚 / 晚餐过早）的历史模板同样拒绝沿用。
        val explicitDawnContext = rawText.contains("凌晨") || rawText.contains("半夜")
        fun isDawnAnomalous(millis: Long?): Boolean = millis != null &&
            java.time.Instant.ofEpochMilli(millis).atZone(zone)
                .let { it.hour * 60 + it.minute } < 6 * 60
        fun historyPickupAnomalous(h: GroupBuyActivity): Boolean {
            val pickup = h.pickupAtEpochMillis ?: return false
            val minute = java.time.Instant.ofEpochMilli(pickup).atZone(zone)
                .let { it.hour * 60 + it.minute }
            if (MealSlotTimeGuard.isPickupInverted(inferredMealSlot, minute)) return true
            return !explicitDawnContext && MealSlotTimeGuard.isDawn(minute)
        }
        val history = if (isCampusMeal && reuse) {
            val candidate = when (inferredMealSlot) {
                CampusMealSlot.BREAKFAST ->
                    groupBuyRepository.listRecentConfirmedByMerchantAndSlot(merchant.id, inferredMealSlot, 1).firstOrNull()
                CampusMealSlot.LUNCH -> groupBuyRepository.latestActivityForMerchantInSession(merchant.id, MealSession.LUNCH)
                CampusMealSlot.DINNER -> groupBuyRepository.latestActivityForMerchantInSession(merchant.id, MealSession.EVENING)
                null -> null
            }
            candidate?.takeIf { h ->
                val o = h.openAtEpochMillis
                val c = h.cutoffAtEpochMillis
                val p = h.pickupAtEpochMillis
                // 倒挂历史模板（开订 > 截单 或 截单 > 取餐）一律拒绝沿用。
                val openAfterCutoff = o != null && c != null && o > c
                val cutoffAfterPickup = c != null && p != null && c > p
                val dawnGhost = !explicitDawnContext && listOf(o, c, p).any(::isDawnAnomalous)
                !openAfterCutoff && !cutoffAfterPickup && !dawnGhost && !historyPickupAnomalous(h)
            }
        } else null
        val recentConfirmedSameSlot = if (isCampusMeal && inferredMealSlot != null) {
            groupBuyRepository.listRecentConfirmedByMerchantAndSlot(merchant.id, inferredMealSlot, 3)
        } else {
            emptyList()
        }

        fun minuteOf(millis: Long?): Int? = millis?.let {
            java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalTime().let { time -> time.hour * 60 + time.minute }
        }
        fun at(minute: Int?, daysBefore: Int = 0): Long? = minute?.let {
            java.time.LocalDate.ofEpochDay(today).minusDays(daysBefore.toLong())
                .atTime((it / 60).coerceIn(0, 23), (it % 60).coerceIn(0, 59))
                .atZone(zone).toInstant().toEpochMilli()
        }

        val reusedCutoff = minuteOf(history?.cutoffAtEpochMillis)

        // 收到明确开团通知且原文无未来开订时刻时，开订时刻取收到当下（立即进入可订中），
        // 不再照抄上次开订时刻拖成未来的「待开订」。
        val explicitParsedOpenAt = at(slot?.openMinuteOfDay)
        val provisionalOpenAt = explicitParsedOpenAt ?: clock.nowEpochMillis()
        val explicitPickupAt = if (isCampusMeal) at(slot?.pickupMinuteOfDay) else null
        val ruleCutoffAt = matchedBookingRule?.let { at(it.cutoffMinuteOfDay, it.cutoffDayOffset) }?.takeIf { cutoff ->
            cutoff > provisionalOpenAt && (explicitPickupAt == null || cutoff <= explicitPickupAt)
        }
        val explicitOrRuleCutoffAt = at(slot?.cutoffMinuteOfDay)
            ?: ruleCutoffAt
            ?: if (reuse) at(reusedCutoff)?.takeIf { it > provisionalOpenAt } else null

        val allPoints = pickupPoints?.listAll().orEmpty()
        val explicitPointIds = if (allPoints.isNotEmpty()) {
            PickupPointMatcher().match(rawText, allPoints).map { it.point.id }.distinct()
        } else {
            emptyList()
        }
        val effectiveDefaultPointIds = when {
            watchId != null && watchSources != null ->
                watchSources.listSupportedPointIds(watchId).ifEmpty { merchant.defaultPickupPointIds }
            watchSources != null -> {
                val sources = watchSources.listForMerchant(merchant.id)
                if (sources.isEmpty()) {
                    merchant.defaultPickupPointIds
                } else {
                    sources.flatMap { it.pickupPointIds.ifEmpty { merchant.defaultPickupPointIds } }.distinct()
                }
            }
            else -> merchant.defaultPickupPointIds
        }

        val autofill = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = explicitPickupAt,
            explicitPointIds = explicitPointIds,
            cutoffAtEpochMillis = explicitOrRuleCutoffAt,
            mealDateEpochDay = today,
            matchedRule = matchedRule,
            effectiveDefaultPointIds = effectiveDefaultPointIds,
            recentConfirmedSameSlot = if (isCampusMeal) recentConfirmedSameSlot else emptyList(),
            zoneId = zone,
            mealSlot = inferredMealSlot,
        )
        val pickupAt = if (isCampusMeal) autofill.pickupAtEpochMillis else explicitPickupAt
        val estimatedCutoff = if (isCampusMeal && explicitOrRuleCutoffAt == null && pickupAt != null) {
            (pickupAt - ESTIMATED_CUTOFF_LEAD_MILLIS).takeIf { it > provisionalOpenAt }
        } else null
        val cutoffAt = explicitOrRuleCutoffAt ?: estimatedCutoff

        // 迟到的已截单通知不拿当前时刻充当开订时刻，避免产生 openAt > cutoffAt 倒挂。
        val ruleOpenAt = matchedRule?.openMinuteOfDay?.let { openMin ->
            val explicitOffset = matchedRule.openDayOffset.coerceAtLeast(0)
            val offset = if (explicitOffset > 0) {
                explicitOffset
            } else if (matchedRule.cutoffMinuteOfDay != null && openMin > matchedRule.cutoffMinuteOfDay) {
                1
            } else {
                0
            }
            LocalDate.ofEpochDay(today).minusDays(offset.toLong())
                .atTime((openMin / 60).coerceIn(0, 23), (openMin % 60).coerceIn(0, 59))
                .atZone(zone).toInstant().toEpochMilli()
        }
        val openAt = when {
            cutoffAt != null && cutoffAt <= clock.nowEpochMillis() ->
                explicitParsedOpenAt?.takeIf { it <= cutoffAt }
                    ?: ruleOpenAt?.takeIf { it <= cutoffAt }
            cutoffAt != null && provisionalOpenAt > cutoffAt ->
                ruleOpenAt?.takeIf { it <= cutoffAt }
            else -> provisionalOpenAt
        }

        val cutoffFromHistory = explicitOrRuleCutoffAt != null &&
            slot?.cutoffMinuteOfDay == null &&
            ruleCutoffAt == null &&
            reuse &&
            history != null
        val rulePickupCandidate = matchedRule?.pickupMinuteOfDay?.let { at(it) }?.takeIf { candidate ->
            explicitOrRuleCutoffAt == null || candidate >= explicitOrRuleCutoffAt
        }
        val pickupFromHistory = isCampusMeal &&
            explicitPickupAt == null &&
            rulePickupCandidate == null &&
            pickupAt != null
        val usedHistory = cutoffFromHistory || pickupFromHistory
        val summary = buildString {
            append(rawText.lineSequence().firstOrNull().orEmpty())
            if (usedHistory) append("（参考上次）")
        }

        val cutoffEstimated = explicitOrRuleCutoffAt == null && cutoffAt != null
        val source = when {
            cutoffEstimated -> TimeSource.ESTIMATE
            usedHistory -> TimeSource.HISTORY
            else -> TimeSource.LOCAL_RULE
        }
        // 日期 / 餐段只采信正文证据：商家预订窗口是供给能力，不能补缺并据此新建场次；
        // 开关层兜底：连日期都推不出时落「今日 + 待补时间」，同日同商家只保留一条，
        // 后续闲聊经同一 upsert 合并更新；日期仍为派生值，不提供日期编辑入口。
        val fallbackDateEpochDay = if (signalFallback && slot?.dateEpochDay == null) {
            clock.today().toEpochDay()
        } else {
            null
        }
        val resolvedDate = windowMatch?.mealDateEpochDay ?: slot?.dateEpochDay ?: fallbackDateEpochDay
        return GroupBuyActivityDraft(
            merchantId = merchant.id,
            activityMode = mode,
            channelEntryId = match.profile.preferredChannel?.id,
            openAtEpochMillis = openAt,
            cutoffAtEpochMillis = cutoffAt,
            cutoffIsEstimated = cutoffEstimated,
            pickupAtEpochMillis = pickupAt,
            summary = summary,
            pickupPointId = autofill.providedPickupPointIds.firstOrNull(),
            providedPickupPointIds = autofill.providedPickupPointIds,
            timeSource = source,
            // 线上团购：取餐时刻与餐段恒空，日期只作分组 / 去重键，不是「用餐日期」语义。
            mealDateEpochDay = resolvedDate,
            mealSlot = inferredMealSlot,
            mealDateResolved = slot?.hasExplicitDate == true || windowMatch != null,
            mealSlotResolved = isCampusMeal && (slot?.bucket != TimeBucket.ALL_DAY || windowMatch != null),
            bookingKey = BookingIdentityKey.fromText(rawText),
        )
    }

    private suspend fun persistLead(
        text: String,
        candidateName: String?,
        source: CaptureLeadSource,
        imageUri: String?,
        match: MerchantMatch?,
        allMerchants: List<MerchantProfile>,
        slots: List<ParsedSlot>,
        hit: KeywordHit?,
    ): CaptureLead {
        val boundMerchantId = match?.profile?.merchant?.id?.takeIf { match.autoPromotable }
        val fuzzyIds = buildList {
            match?.takeIf { it.tier == MerchantMatchTier.FUZZY }?.let { add(it.profile.merchant.id) }
            addAll(matcher.fuzzyCandidates(candidateName, allMerchants).map { it.merchant.id })
        }.distinct()
        return leadRepository.createLead(
            source = source,
            rawText = text,
            imageUri = imageUri,
            merchantId = boundMerchantId,
            candidateMerchantName = match?.profile?.merchant?.name ?: candidateName,
            matchTier = match?.tier,
            candidateMerchantIds = fuzzyIds,
            slots = slots.map { it.toLeadSlot() },
            hitKeyword = hit?.keyword,
            hitOrigin = hit?.origin?.name,
            hitCategory = hit?.category?.name,
        )
    }

    private suspend fun watchDrafts(
        match: MerchantMatch,
        slots: List<ParsedSlot>,
        rawText: String,
        signalFallback: Boolean,
        watchId: String? = null,
    ): List<GroupBuyActivityDraft> {
        if (slots.isEmpty()) {
            return listOf(buildWatchDraft(match, null, rawText, signalFallback, watchId))
        }
        return groupSlots(match, slots)
            .map { group -> buildWatchDraft(match, representativeSlot(group), rawText, signalFallback, watchId) }
    }

    /**
     * 场次分组键：校园团餐按「日期 + 餐段」；线上团购只按日期（餐段恒空，不参与分组）。
     * 同组内的多个候选留给仓储合并补缺与截单取最早。
     */
    private fun groupSlots(
        match: MerchantMatch,
        slots: List<ParsedSlot>,
    ): List<List<ParsedSlot>> {
        val online = isOnlineSupply(match)
        return slots.groupBy { slot ->
            if (online) slot.dateEpochDay else slot.dateEpochDay to slot.bucket.name
        }.values.toList()
    }

    /** 合并同组候选：时刻补缺，截单取最早；餐段取首个非全天桶。 */
    private fun representativeSlot(group: List<ParsedSlot>): ParsedSlot {
        if (group.size == 1) return group.first()
        val openMinute = group.mapNotNull { it.openMinuteOfDay }.firstOrNull()
        val cutoffMinute = group.mapNotNull { it.cutoffMinuteOfDay }.minOrNull()
        val pickupMinute = group.mapNotNull { it.pickupMinuteOfDay }.firstOrNull()
        val bucket = group.firstOrNull { it.bucket != TimeBucket.ALL_DAY }?.bucket ?: group.first().bucket
        return group.first().copy(
            openMinuteOfDay = openMinute,
            cutoffMinuteOfDay = cutoffMinute,
            pickupMinuteOfDay = pickupMinute,
            bucket = bucket,
            hasExplicitDate = group.any { it.hasExplicitDate },
            hasSpecificTime = group.any { it.hasSpecificTime },
        )
    }

    private fun activitySummary(activities: List<GroupBuyActivity>): String {
        if (activities.size == 1) {
            return activities.first().summary.ifBlank { "已创建今日开团活动，点开看时间与截单" }
        }
        return "已登记 ${activities.size} 场开团，点开核对时间与截单"
    }

    /** 待开团预告场次：日期在未来，或同日但开订时刻仍在当前之后。 */
    private fun futurePreviewSlot(slots: List<ParsedSlot>): ParsedSlot? {
        val todayEpochDay = clock.today().toEpochDay()
        return slots.firstOrNull { slot ->
            slot.dateEpochDay > todayEpochDay || run {
                val openMillis = slot.openMinuteOfDay?.let { slot.millis(clock.zoneId(), it) }
                openMillis != null && openMillis > clock.nowEpochMillis()
            }
        }
    }

    private fun buildPreviewDraft(
        match: MerchantMatch,
        slot: ParsedSlot,
        rawText: String,
    ): GroupBuyActivityDraft {
        // 预告正文不一定带「开团 / 下单」动作词：时刻槽位可能被误归到取餐，回退取任一已解析分钟。
        val openMinute = slot.openMinuteOfDay ?: slot.pickupMinuteOfDay ?: slot.cutoffMinuteOfDay
        val openAt = openMinute?.let { slot.millis(clock.zoneId(), it) }
        return GroupBuyActivityDraft(
            merchantId = match.profile.merchant.id,
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            channelEntryId = match.profile.preferredChannel?.id,
            openAtEpochMillis = openAt,
            summary = rawText.lineSequence().firstOrNull().orEmpty(),
            timeSource = TimeSource.LOCAL_RULE,
            mealDateEpochDay = slot.dateEpochDay,
            // 线上团购：餐段恒空；取餐时刻不写入、也不由开团时间反推。
            mealSlot = null,
            bookingState = BookingState.UNKNOWN,
            bookingKey = BookingIdentityKey.fromText(rawText),
        )
    }

    private fun previewReason(match: MerchantMatch, evidence: OpenEvidence): String {
        val clues = buildList {
            add("正式预告")
            if (evidence.explicitDate) add("明确场次日期")
            if (evidence.specificTime) add("明确开订时刻")
            if (evidence.priceOrMenu) add("选品 / 价格片段")
            if (evidence.mealBucket) add("餐段")
        }
        return "（${clues.joinToString("、")}）归属商家「${match.profile.merchant.name}」"
    }

    private fun ParsedSlot.millis(zone: java.time.ZoneId, minuteOfDay: Int): Long {
        val time = java.time.LocalTime.of((minuteOfDay / 60).coerceIn(0, 23), (minuteOfDay % 60).coerceIn(0, 59))
        return java.time.LocalDate.ofEpochDay(dateEpochDay).atTime(time).atZone(zone).toInstant().toEpochMilli()
    }

    /** 人工关联到商家时，把消息里的候选名记为别名（默认勾选记住别名）。 */
    suspend fun rememberAlias(merchantId: String, alias: String) {
        val cleaned = alias.trim()
        if (cleaned.isEmpty()) return
        val existing = merchants.observeMerchant(merchantId).first() ?: return
        if (existing.merchant.aliases.any { it.equals(cleaned, ignoreCase = true) }) return
        if (existing.merchant.name.equals(cleaned, ignoreCase = true)) return
        merchants.updateMerchant(
            com.campuseats.storage.MerchantDraft(
                id = existing.merchant.id,
                name = existing.merchant.name,
                aliases = existing.merchant.aliases + cleaned,
                supplyMode = existing.merchant.supplyMode,
                stance = existing.merchant.stance,
                noteUrl = existing.merchant.noteUrl,
                groupIds = existing.groups.map { it.id }.toSet(),
                channels = existing.channels.map { entry ->
                    ChannelEntryDraft(
                        id = entry.id,
                        platform = entry.platform,
                        label = entry.label,
                        rawTarget = entry.rawTarget,
                        isPreferred = entry.isPreferred,
                    )
                },
            )
        )
    }

    private companion object {
        const val AI_FALLBACK_HINT = "AI 不可用，已回退离线识别"

        private const val GROUPBUY_SYSTEM_PROMPT =
            "从团购 / 接龙 / 开团截图中提取商家名、开团时间、截单时间、取餐时间、商品与数量。" +
                "只输出可被本地解析器识别的纯文本；不要编造价格、时间或商家名。"

        const val ESTIMATED_CUTOFF_LEAD_MILLIS = 30 * 60_000L
        const val ALERT_COOLDOWN_MILLIS = 30_000L
        const val DEFAULT_ALERT_KEY = "capture"
    }
}
