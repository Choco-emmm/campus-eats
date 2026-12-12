package com.campuseats.capture

import com.campuseats.core.Clock
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionRecognitionPolicy
import com.campuseats.core.VisionSupport
import com.campuseats.notify.NotificationCaptureSink
import com.campuseats.parser.AiModule
import com.campuseats.parser.CaptureAction
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.ParseInput
import com.campuseats.parser.GenericShellTemplates
import com.campuseats.parser.GroupBuyKeywords
import com.campuseats.parser.GroupBuyL1Parser
import com.campuseats.parser.KeywordHit
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.LocalKeywordCategory
import com.campuseats.parser.MerchantMatch
import com.campuseats.parser.MerchantMatcher
import com.campuseats.parser.MessageAggregator
import com.campuseats.parser.OrderStatusTemplate
import com.campuseats.parser.ParsedSlot
import com.campuseats.parser.StopClosureEligibility
import com.campuseats.parser.OpenEvidence
import com.campuseats.parser.OpenIntent
import com.campuseats.parser.OpenIntentClassifier
import com.campuseats.parser.SourceTriggerPolicy
import com.campuseats.parser.TriggerContext
import com.campuseats.parser.resolveKeywords
import com.campuseats.parser.TimeBucket
import com.campuseats.parser.L1ParseResult
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.BoundSourceMatch
import com.campuseats.storage.effectiveKeywordList
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.BookingState
import com.campuseats.storage.TimeSource
import com.campuseats.storage.BookingWindowResolver
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.toLeadSlot
import com.campuseats.storage.toMealSlot
import com.campuseats.storage.MealSession
import com.campuseats.storage.MerchantMatchTier
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.ChannelEntryDraft
import kotlinx.coroutines.flow.first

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

    /** 噪声 / 空文本 / 弱信号，忽略。 */
    data object Ignored : GroupBuyCaptureOutcome
}

/** 截屏识别编排结果；[fallbackHint] 为 AI 不可用后回退离线识别的用户可见提示。 */
data class GroupBuyCaptureResult(
    val outcome: GroupBuyCaptureOutcome,
    val fallbackHint: String? = null,
)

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
    /** 「发团来源」；为空时退化为普通通知门槛。 */
    private val watchSources: WatchSourceRepository? = null,
    /** 高优先级捕获横幅；默认关闭，测试注入 Fake。 */
    private val alerts: CaptureAlertPort = NoOpCaptureAlertPort,
    /** 用户是否开启捕获横幅（通知设置开关）。 */
    private val alertsEnabled: suspend () -> Boolean = { true },
    private val resolveVision: (suspend () -> VisionEnvironment)? = null,
    private val l2Client: L2ParserClient? = null,
    private val imageDataUrlProvider: suspend (String) -> String? = { null },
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
        return Result.success(
            GroupBuyCaptureResult(
                process(
                    text = text,
                    source = CaptureLeadSource.SCREENSHOT_OCR,
                    channelTarget = null,
                    imageUri = imageUri,
                    requireActionSignal = false,
                    activeImport = true,
                ),
            ),
        )
    }

    private suspend fun parseImage(imageUri: String): Result<GroupBuyCaptureResult> {
        val client = l2Client ?: return Result.failure(IllegalStateException("AI 客户端未装配"))
        val dataUrl = imageDataUrlProvider(imageUri)
            ?: return Result.failure(IllegalStateException("图片读取失败"))
        val text = runCatching {
            val result = client.parse(
                ParseInput(
                    systemPrompt = GROUPBUY_SYSTEM_PROMPT,
                    imageUri = dataUrl,
                    text = "",
                    module = AiModule.VISION,
                ),
            )
            result.getOrThrow()
        }.getOrElse { return Result.failure(it) }
        return Result.success(
            GroupBuyCaptureResult(
                process(
                    text = text,
                    source = CaptureLeadSource.SCREENSHOT_OCR,
                    channelTarget = null,
                    imageUri = imageUri,
                    requireActionSignal = false,
                    activeImport = true,
                ),
            ),
        )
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
        val bound = watchSources?.resolveBound(groupKey) ?: BoundSourceMatch.Unbound
        val watch = (bound as? BoundSourceMatch.Bound)?.source
        val ambiguous = bound is BoundSourceMatch.Ambiguous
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
                triggerKeywords = watch.triggerKeywords,
                context = triggerContext,
            )
            if (!passed) return GroupBuyCaptureOutcome.Ignored
        }
        return process(
            text = payload.text,
            source = CaptureLeadSource.NOTIFICATION,
            channelTarget = channelTarget,
            imageUri = null,
            requireActionSignal = true,
            watchType = watch?.sourceType,
            watchMerchantId = watch?.merchantId,
            watchSignalCreates = watch?.signalCreatesActivity == true,
            watchAmbiguous = ambiguous,
            sourceKey = groupKey,
            watchKeywords = watch?.effectiveKeywordList(),
            isOwnMessage = isOwnMessage,
            stopClosureContextText = text,
        )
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
        watchAmbiguous: Boolean = false,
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
        val openHit = keywords.hitOpen(text)
        val hasOpenKeyword = openHit != null

        val evidence = OpenIntentClassifier.examine(
            text = text,
            keywords = keywords,
            slots = result.slots,
            explicitDate = result.explicitDate,
            specificTime = result.specificTime,
        )
        val intent = OpenIntentClassifier.classify(evidence)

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

        // 正式预告携带明确场次时，允许穿过「无开团动作」的早退门，后续按预告门控判定。
        val previewSignalPassesGate = evidence.previewWord && evidence.explicitDate
        // 正文是否携带可定位场次 / 商品的实质证据（日期、时刻、餐段、价格菜单片段）；
        // 只有 @ 提示、卡片链接等载体旁证不算有效上下文。
        val hasBodyEvidence = evidence.explicitDate || evidence.specificTime ||
            evidence.mealBucket || evidence.priceOrMenu
        if (requireActionSignal && !previewSignalPassesGate) {
            when {
                // 未绑定来源：纯寒暄 / 无动作词片段先不落线索，等窗口内正文合并后再解析。
                watchType == null -> if (result.action == CaptureAction.NEUTRAL) {
                    return GroupBuyCaptureOutcome.Ignored
                }
                // 已绑定来源：只发 @ 提示、通用小程序卡片或宽泛弱词、且未开「信号即开团」时，
                // 暂缓等待正文；无有效上下文不建活动、不落线索、不推送开订提醒。
                // 停接 / 倒计时走各自专属产线，不参与开订弱信号闸门。
                !hasOpenKeyword && !watchSignalCreates && !hasBodyEvidence &&
                    result.action != CaptureAction.STOP_CLOSED &&
                    result.action != CaptureAction.COUNTDOWN_CUTOFF ->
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

        if (result.action == CaptureAction.STOP_CLOSED) {
            return handleStopClosure(
                text, source, imageUri, effectiveMatch, allMerchants, result, evidence,
            )
        }

        val sessionResolvable = sessionResolvable(result.slots, result.explicitDate)
        // 校园团餐逐场判定：正文能唯一定位每个候选的用餐日 / 餐段即可成场；
        // 多场分属不同用餐日 / 餐段时各自独立成场，不再要求整条消息同属一天。
        val campusSlotsLocatable = result.slots.isNotEmpty() && result.slots.all { campusSlotLocatable(it) }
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

        // 标准自动晋升：只对已绑定来源生效；未绑定来源即使正文精确命中商家也只静默留线索（AC7）。
        // 开订动作由解析器 / 意图分类给出，不强制再命中开团词；弱信号（仅 @ / 卡片 / 宽泛词）已在上方闸门拦截。
        val standardPromotable = watchType != null &&
            effectiveMatch != null &&
            supportsActivity(effectiveMatch) &&
            effectiveMatch.autoPromotable &&
            result.action == CaptureAction.OPEN &&
            result.explicitDate &&
            result.specificTime &&
            result.slots.size == 1

        // 第一层（默认、无需开关）：已绑定来源 + 命中生效开团词，场次可归属即自动成场。
        val boundKeywordPromotable = watchType != null &&
            effectiveMatch != null &&
            supportsActivity(effectiveMatch) &&
            effectiveMatch.autoPromotable &&
            hasOpenKeyword &&
            (watchMerchantId == null || effectiveMatch.profile.merchant.id == watchMerchantId) &&
            (isOnlineSupply(effectiveMatch) || campusSlotsLocatable)

        // 第二层（「信号即开团」开关，默认关）：打开后该来源任何通知都成场，
        // 不要求关键词 / 日期时刻；缺时间由建稿沿用同场次历史并标注，仍去重、仍受人工保护。
        // 连日期和时刻都推不出时落「今日 + 待补时间」兜底，同日只保留一条，后续闲聊走合并更新。
        val signalPromotable = watchSignalCreates &&
            watchType != null &&
            effectiveMatch != null &&
            supportsActivity(effectiveMatch) &&
            effectiveMatch.autoPromotable &&
            (watchMerchantId == null || effectiveMatch.profile.merchant.id == watchMerchantId)

        val watchPromotable = boundKeywordPromotable || signalPromotable
        val promotable = (standardPromotable || watchPromotable) && !watchAmbiguous

        if (promotable) {
            val target = effectiveMatch!!
            // 多餐段按「日期 + 餐段」（线上团购只按日期）分组，每组各建 / 各并一条；
            // 同组内多个候选由仓储合并补缺、估算→精确单向升级、截单取最早。
            val drafts = if (watchPromotable) {
                watchDrafts(target, result.slots, text, signalFallback = signalPromotable)
            } else {
                autoDrafts(target, result.slots, text)
            }
            val activities = drafts.mapNotNull { draft ->
                if (watchPromotable) {
                    groupBuyRepository.upsertWatchCaptured(draft)
                } else {
                    groupBuyRepository.upsertAutoCaptured(draft)
                }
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

        val confirmedOpen = result.action == CaptureAction.OPEN || intent == OpenIntent.CONFIRMED_OPEN
        // 未绑定来源（即使正文精确命中商家）静默留线索，由既有核实流程确认归属后再绑定来源。
        val silent = watchType == null || effectiveMatch == null || !effectiveMatch.autoPromotable
        val beforeLeadIds = leadRepository.observePendingLeads().first().map { it.id }.toSet()
        val lead = persistLead(
            text, result.candidateMerchantName, source, imageUri, effectiveMatch, allMerchants, result.slots,
            result.matchedHit,
        )
        val isNewLead = lead.id !in beforeLeadIds
        val reason = when {
            watchAmbiguous ->
                "同一群名登记到多个发团来源，归属含糊：已留线索，请先去重绑定，期间不会自动建场"
            confirmedOpen && !sessionResolvable && effectiveMatch?.autoPromotable == true ->
                "待确认场次：正文明确开订，但未给出可唯一定位的用餐日或餐段，请回群核对"
            silent ->
                "未绑定到已收录商家：暂归线索收件箱，可就地绑定发团来源；商家别名需手动确认后写入"
            else -> evidence.describe()
        }
        val reasonWithHits = reason + hitClue(openHit)
        // 未绑定 / 模糊命中的明确开团消息静默留线索；绑定商家的待确认线索只在新建时提示一次。
        // 归属含糊（重复登记）即使商家命中也提示一次，避免被静默取第一条。
        if ((!silent || watchAmbiguous) && isNewLead) {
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
     * 仍不足则保留待确认线索，不静默猜测。
     */
    private fun resolveScope(result: L1ParseResult, merchant: com.campuseats.storage.Merchant, text: String): ResolvedScope {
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
        return ResolvedScope(date, mealSlot, BookingIdentityKey.fromText(text))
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
        val identityReason = when {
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
     * 校园团餐单个候选场次是否可唯一定位：必须带明确用餐日，再带餐段桶或具体时刻之一；
     * 只有餐段 / 时刻、缺用餐日时不自动归场，留待核实。
     */
    private fun campusSlotLocatable(slot: ParsedSlot): Boolean =
        slot.hasExplicitDate && (slot.bucket != TimeBucket.ALL_DAY || slot.hasSpecificTime)

    /** 场次是否可唯一定位：非空且同属一个用餐日，并带明确日期 / 餐段 / 具体时刻之一。 */
    private fun sessionResolvable(slots: List<ParsedSlot>, explicitDate: Boolean): Boolean {
        if (slots.isEmpty()) return explicitDate
        val anchor = slots.first()
        val sameSessionDay = slots.all { it.dateEpochDay == anchor.dateEpochDay }
        return sameSessionDay &&
            (explicitDate || anchor.bucket != TimeBucket.ALL_DAY || anchor.hasSpecificTime)
    }

    private fun isOnlineSupply(match: MerchantMatch): Boolean =
        !match.profile.merchant.supplyMode.supportsMealSlot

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
    ): GroupBuyActivityDraft {
        val zone = clock.zoneId()
        val merchant = match.profile.merchant
        val mode = GroupBuyActivityMode.fromSupplyMode(merchant.supplyMode)
        val isCampusMeal = mode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL
        val today = slot?.dateEpochDay ?: clock.today().toEpochDay()
        val reuse = slot == null ||
            (slot.openMinuteOfDay == null && slot.cutoffMinuteOfDay == null && slot.pickupMinuteOfDay == null)

        val history = if (isCampusMeal && reuse) {
            val session = MealSession.sessionOf(clock.nowEpochMillis(), zone)
            groupBuyRepository.latestActivityForMerchantInSession(merchant.id, session)
        } else null

        fun minuteOf(millis: Long?): Int? = millis?.let {
            java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalTime().let { time -> time.hour * 60 + time.minute }
        }
        fun at(minute: Int?): Long? = minute?.let {
            java.time.LocalDate.ofEpochDay(today)
                .atTime((it / 60).coerceIn(0, 23), (it % 60).coerceIn(0, 59))
                .atZone(zone).toInstant().toEpochMilli()
        }

        val reusedOpen = minuteOf(history?.openAtEpochMillis)
        val reusedCutoff = minuteOf(history?.cutoffAtEpochMillis)
        val reusedPickup = minuteOf(history?.pickupAtEpochMillis)

        val openAt = at(slot?.openMinuteOfDay ?: if (reuse) reusedOpen else null) ?: clock.nowEpochMillis()
        val pickupMinute = slot?.pickupMinuteOfDay ?: if (reuse) reusedPickup else null
        val pickupAt = if (isCampusMeal) at(pickupMinute) else null
        val explicitCutoffMinute = slot?.cutoffMinuteOfDay ?: if (reuse) reusedCutoff else null
        val estimatedCutoff = if (isCampusMeal && explicitCutoffMinute == null && pickupAt != null) {
            pickupAt - ESTIMATED_CUTOFF_LEAD_MILLIS
        } else null
        val cutoffAt = at(explicitCutoffMinute) ?: estimatedCutoff

        val summary = buildString {
            append(rawText.lineSequence().firstOrNull().orEmpty())
            if (reuse && history != null) append("（参考上次）")
        }

        val cutoffEstimated = explicitCutoffMinute == null && cutoffAt != null
        val source = when {
            cutoffEstimated -> TimeSource.ESTIMATE
            reuse -> TimeSource.HISTORY
            else -> TimeSource.LOCAL_RULE
        }
        // 日期 / 餐段只采信正文证据：商家预订窗口是供给能力，不能补缺并据此新建场次（#214）；
        // 开关层兜底：连日期都推不出时落「今日 + 待补时间」，同日同商家只保留一条，
        // 后续闲聊经同一 upsert 合并更新；日期仍为派生值，不提供日期编辑入口。
        val fallbackDateEpochDay = if (signalFallback && slot?.dateEpochDay == null) {
            clock.today().toEpochDay()
        } else {
            null
        }
        val resolvedDate = slot?.dateEpochDay ?: fallbackDateEpochDay
        return GroupBuyActivityDraft(
            merchantId = merchant.id,
            activityMode = mode,
            channelEntryId = match.profile.preferredChannel?.id,
            openAtEpochMillis = openAt,
            cutoffAtEpochMillis = cutoffAt,
            cutoffIsEstimated = cutoffEstimated,
            pickupAtEpochMillis = pickupAt,
            summary = summary,
            timeSource = source,
            // 线上团购：取餐时刻与餐段恒空，日期只作分组 / 去重键，不是「用餐日期」语义。
            mealDateEpochDay = resolvedDate,
            mealSlot = if (isCampusMeal) slot?.bucket?.toMealSlot() else null,
            mealDateResolved = slot?.hasExplicitDate == true,
            mealSlotResolved = isCampusMeal && slot?.bucket != TimeBucket.ALL_DAY,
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

    private fun autoDrafts(
        match: MerchantMatch,
        slots: List<ParsedSlot>,
        rawText: String,
    ): List<GroupBuyActivityDraft> = groupSlots(match, slots)
        .map { group -> buildDraft(match, representativeSlot(group), rawText) }

    private suspend fun watchDrafts(
        match: MerchantMatch,
        slots: List<ParsedSlot>,
        rawText: String,
        signalFallback: Boolean,
    ): List<GroupBuyActivityDraft> {
        if (slots.isEmpty()) {
            return listOf(buildWatchDraft(match, null, rawText, signalFallback))
        }
        return groupSlots(match, slots)
            .map { group -> buildWatchDraft(match, representativeSlot(group), rawText, signalFallback) }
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

    private fun buildDraft(
        match: MerchantMatch,
        slot: ParsedSlot,
        rawText: String,
    ): GroupBuyActivityDraft {
        val zone = clock.zoneId()
        val isCampusMeal = GroupBuyActivityMode.fromSupplyMode(match.profile.merchant.supplyMode) ==
            GroupBuyActivityMode.CAMPUS_GROUP_MEAL
        val pickup = slot.pickupMinuteOfDay?.let { slot.millis(zone, it) }
        val explicitCutoff = slot.cutoffMinuteOfDay?.let { slot.millis(zone, it) }
        // 线上团购不写取餐时刻，也不由取餐反推截单。
        val pickupAt = if (isCampusMeal) pickup else null
        val cutoff = explicitCutoff ?: pickupAt?.minus(ESTIMATED_CUTOFF_LEAD_MILLIS)
        val cutoffEstimated = explicitCutoff == null && cutoff != null
        return GroupBuyActivityDraft(
            merchantId = match.profile.merchant.id,
            channelEntryId = match.profile.preferredChannel?.id,
            openAtEpochMillis = slot.openMinuteOfDay?.let { slot.millis(zone, it) },
            cutoffAtEpochMillis = cutoff,
            cutoffIsEstimated = cutoffEstimated,
            pickupAtEpochMillis = pickupAt,
            summary = rawText.lineSequence().firstOrNull().orEmpty(),
            timeSource = if (cutoffEstimated) TimeSource.ESTIMATE else TimeSource.LOCAL_RULE,
            bookingKey = BookingIdentityKey.fromText(rawText),
        )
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
