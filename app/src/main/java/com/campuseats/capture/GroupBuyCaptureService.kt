package com.campuseats.capture

import com.campuseats.core.Clock
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionRecognitionPolicy
import com.campuseats.core.VisionSupport
import com.campuseats.notify.NotificationCaptureSink
import com.campuseats.parser.CaptureAction
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.ParseInput
import com.campuseats.parser.GenericShellTemplates
import com.campuseats.parser.GroupBuyL1Parser
import com.campuseats.parser.LocalCaptureRules
import com.campuseats.parser.MerchantMatch
import com.campuseats.parser.MerchantMatcher
import com.campuseats.parser.MessageAggregator
import com.campuseats.parser.OrderStatusTemplate
import com.campuseats.parser.ParsedSlot
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.TimeSource
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.LeadSlot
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
    /** 满足自动晋升门槛，已生成 / 合并正式开团活动。 */
    data class AutoPromoted(val activities: List<GroupBuyActivity>) : GroupBuyCaptureOutcome

    /** 未达晋升门槛，落入捕获线索收件箱待核实。 */
    data class LeadCreated(val lead: CaptureLead) : GroupBuyCaptureOutcome

    /** 停接联动：已把当日未结束活动标为已停接，未新建活动。 */
    data class ClosedExisting(val activities: List<GroupBuyActivity>) : GroupBuyCaptureOutcome

    /** 噪声 / 空文本，忽略。 */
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
    /** 本地规则识别的可调词表（内置默认 + 用户自定义触发 / 屏蔽词）。 */
    private val rulesProvider: suspend () -> LocalCaptureRules = { LocalCaptureRules.DEFAULT },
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
                ),
            ),
        )
    }

    private suspend fun parseImage(imageUri: String): Result<GroupBuyCaptureResult> {
        val client = l2Client ?: return Result.failure(IllegalStateException("AI 客户端未装配"))
        val dataUrl = imageDataUrlProvider(imageUri)
            ?: return Result.failure(IllegalStateException("图片读取失败"))
        val text = runCatching {
            val result = client.parse(ParseInput(systemPrompt = GROUPBUY_SYSTEM_PROMPT, imageUri = dataUrl, text = ""))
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
    ): GroupBuyCaptureOutcome {
        val payload = aggregator.ingest(
            MessageAggregator.IncomingMessage(
                groupKey = groupKey,
                messageId = messageId,
                text = text,
                epochMillis = epochMillis,
            )
        )
        // 团购小程序订单状态回执（下单 / 提交 / 支付 / 付款 / 发货）：平台来源与订单模板
        // 同时命中才静默丢弃；普通群聊 / 私聊同类字样不走此闸门，也不进全局屏蔽词表。
        if (OrderStatusTemplate.isOrderStatusNotification(groupKey, payload.text)) {
            return GroupBuyCaptureOutcome.Ignored
        }
        val watch = watchSources?.match(groupKey)
        // 发团来源可配置屏蔽词：命中即静默丢弃，不再进入关键词与模型识别。
        if (watch != null && watch.ignoredKeywords.any { keyword ->
                keyword.isNotBlank() && payload.text.contains(keyword, ignoreCase = true)
            }
        ) {
            return GroupBuyCaptureOutcome.Ignored
        }
        return process(
            text = payload.text,
            source = CaptureLeadSource.NOTIFICATION,
            channelTarget = channelTarget,
            imageUri = null,
            requireActionSignal = true,
            watchType = watch?.sourceType,
            watchMerchantId = watch?.merchantId,
            sourceKey = groupKey,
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
        sourceKey: String? = null,
    ): GroupBuyCaptureOutcome {
        val rules = rulesProvider()
        val result = parser.parse(text, clock, rules, watchType)
        if (result.isNoise) return GroupBuyCaptureOutcome.Ignored
        if (requireActionSignal && watchType == null && result.action == CaptureAction.NEUTRAL) {
            return GroupBuyCaptureOutcome.Ignored
        }

        val allMerchants = merchants.observeMerchants().first()
        val match = matcher.match(result.candidateMerchantName, channelTarget, allMerchants)

        // 空壳上新模板：无匹配 / 候选商家、无时间槽位且正文只剩通用模板文案时直接丢弃，
        // 不落捕获线索（ADR-0008 通知降噪）；携带商家名 / 开团词 / 时间槽位的推送不受影响。
        if (match == null &&
            result.candidateMerchantName.isNullOrBlank() &&
            result.slots.isEmpty() &&
            GenericShellTemplates.isGenericShellBody(text)
        ) {
            return GroupBuyCaptureOutcome.Ignored
        }

        // 残缺片段（无场次、无动作、未命中商家，如无时间的小程序卡片）先不落线索，
        // 等窗口内的正文消息合并后再解析，避免拆成两条残缺记录。
        if (result.slots.isEmpty() && result.action == CaptureAction.NEUTRAL && match == null) {
            return GroupBuyCaptureOutcome.Ignored
        }

        if (result.action == CaptureAction.STOP_CLOSED) {
            // 仅 ① 渠道精确绑定 / ② 名称别名两级可参与停接关单；③ 模糊命中只落线索，绝不自动关单。
            if (match != null && match.autoPromotable) {
                val dateEpochDay = result.slots.firstOrNull()?.dateEpochDay ?: clock.today().toEpochDay()
                val closed = groupBuyRepository.closeOpenActivitiesForMerchantOnDate(
                    match.profile.merchant.id,
                    dateEpochDay,
                )
                if (closed.isNotEmpty()) {
                    // 关单后立即撤回这些活动尚未触发的闹钟，并删除已同步的日历事件。
                    closed.forEach { dismissalPort.dismissActivity(it.id) }
                    return GroupBuyCaptureOutcome.ClosedExisting(closed)
                }
            }
            return GroupBuyCaptureOutcome.LeadCreated(
                persistLead(text, result.candidateMerchantName, source, imageUri, match, allMerchants, result.slots)
            )
        }

        val standardPromotable = match != null &&
            match.autoPromotable &&
            result.action == CaptureAction.OPEN &&
            result.explicitDate &&
            result.specificTime &&
            result.slots.size == 1

        // 「发团来源」放宽：只要命中绑定商家并出现信号（@所有人 / 卡片 / 链接 / 时间表达），
        // 即使没写开团词和日期，也直接建「今日」活动。
        val watchPromotable = watchType != null &&
            match != null &&
            match.autoPromotable &&
            (watchMerchantId == null || match.profile.merchant.id == watchMerchantId) &&
            result.action == CaptureAction.OPEN

        if (standardPromotable || watchPromotable) {
            val target = match!!
            val activity = if (watchPromotable) {
                groupBuyRepository.upsertWatchCaptured(
                    buildWatchDraft(target, result.slots.firstOrNull(), text)
                )
            } else {
                groupBuyRepository.upsertAutoCaptured(buildDraft(target, result.slots.first(), text))
            }
            if (activity != null) {
                notifyAlert(
                    sourceKey = sourceKey,
                    title = "开团捕获 · ${target.profile.merchant.name}",
                    body = activity.summary.ifBlank { "已创建今日开团活动，点开看时间与截单" },
                    activityId = activity.id,
                )
                return GroupBuyCaptureOutcome.AutoPromoted(listOf(activity))
            }
        }

        val lead = persistLead(text, result.candidateMerchantName, source, imageUri, match, allMerchants, result.slots)
        notifyAlert(
            sourceKey = sourceKey,
            title = "新捕获线索",
            body = lead.candidateMerchantName?.let { "$it：${text.lineSequence().firstOrNull().orEmpty().take(30)}" }
                ?: text.lineSequence().firstOrNull().orEmpty().take(30),
            activityId = null,
        )
        return GroupBuyCaptureOutcome.LeadCreated(lead)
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
            mealDateEpochDay = slot?.dateEpochDay,
            mealSlot = slot?.bucket?.toMealSlot(),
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
        )
    }

    private fun buildDraft(
        match: MerchantMatch,
        slot: ParsedSlot,
        rawText: String,
    ): GroupBuyActivityDraft {
        val zone = clock.zoneId()
        val pickup = slot.pickupMinuteOfDay?.let { slot.millis(zone, it) }
        val explicitCutoff = slot.cutoffMinuteOfDay?.let { slot.millis(zone, it) }
        val cutoff = explicitCutoff ?: pickup?.minus(ESTIMATED_CUTOFF_LEAD_MILLIS)
        val cutoffEstimated = explicitCutoff == null && cutoff != null
        return GroupBuyActivityDraft(
            merchantId = match.profile.merchant.id,
            channelEntryId = match.profile.preferredChannel?.id,
            openAtEpochMillis = slot.openMinuteOfDay?.let { slot.millis(zone, it) },
            cutoffAtEpochMillis = cutoff,
            cutoffIsEstimated = cutoffEstimated,
            pickupAtEpochMillis = pickup,
            summary = rawText.lineSequence().firstOrNull().orEmpty(),
            timeSource = if (cutoffEstimated) TimeSource.ESTIMATE else TimeSource.LOCAL_RULE,
        )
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

    private fun ParsedSlot.toLeadSlot(): LeadSlot = LeadSlot(
        dateEpochDay = dateEpochDay,
        openMinuteOfDay = openMinuteOfDay,
        cutoffMinuteOfDay = cutoffMinuteOfDay,
        pickupMinuteOfDay = pickupMinuteOfDay,
    )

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
