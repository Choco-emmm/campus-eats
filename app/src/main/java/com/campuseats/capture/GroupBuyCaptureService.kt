package com.campuseats.capture

import com.campuseats.core.Clock
import com.campuseats.notify.NotificationCaptureSink
import com.campuseats.parser.CaptureAction
import com.campuseats.parser.GroupBuyL1Parser
import com.campuseats.parser.LocalCaptureRules
import com.campuseats.parser.MerchantMatch
import com.campuseats.parser.MerchantMatcher
import com.campuseats.parser.MessageAggregator
import com.campuseats.parser.ParsedSlot
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.LeadSlot
import com.campuseats.storage.MerchantMatchTier
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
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
) : NotificationCaptureSink {

    /** 截屏 OCR 快捷导入：识别文本后走与通知消息相同的解析 / 入库管线。 */
    suspend fun analyzeScreenshot(imageUri: String): Result<GroupBuyCaptureOutcome> {
        val recognized = ocrEngine.recognizeText(imageUri)
        val text = recognized.getOrElse { return Result.failure(it) }
        return Result.success(
            process(
                text = text,
                source = CaptureLeadSource.SCREENSHOT_OCR,
                channelTarget = null,
                imageUri = imageUri,
                requireActionSignal = false,
            )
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
        return process(
            text = payload.text,
            source = CaptureLeadSource.NOTIFICATION,
            channelTarget = channelTarget,
            imageUri = null,
            requireActionSignal = true,
        )
    }

    private suspend fun process(
        text: String,
        source: CaptureLeadSource,
        channelTarget: String?,
        imageUri: String?,
        requireActionSignal: Boolean,
    ): GroupBuyCaptureOutcome {
        val result = parser.parse(text, clock, rulesProvider())
        if (result.isNoise) return GroupBuyCaptureOutcome.Ignored
        if (requireActionSignal && result.action == CaptureAction.NEUTRAL) {
            return GroupBuyCaptureOutcome.Ignored
        }

        val allMerchants = merchants.observeMerchants().first()
        val match = matcher.match(result.candidateMerchantName, channelTarget, allMerchants)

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

        val promotable = match != null &&
            match.autoPromotable &&
            result.action == CaptureAction.OPEN &&
            result.explicitDate &&
            result.specificTime &&
            result.slots.size == 1

        if (promotable) {
            val activity = groupBuyRepository.upsertAutoCaptured(
                buildDraft(match!!, result.slots.first(), text)
            )
            return if (activity != null) {
                GroupBuyCaptureOutcome.AutoPromoted(listOf(activity))
            } else {
                GroupBuyCaptureOutcome.Ignored
            }
        }

        return GroupBuyCaptureOutcome.LeadCreated(
            persistLead(text, result.candidateMerchantName, source, imageUri, match, allMerchants, result.slots)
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
        return GroupBuyActivityDraft(
            merchantId = match.profile.merchant.id,
            channelEntryId = match.profile.preferredChannel?.id,
            openAtEpochMillis = slot.openMinuteOfDay?.let { slot.millis(zone, it) },
            cutoffAtEpochMillis = cutoff,
            cutoffIsEstimated = explicitCutoff == null && cutoff != null,
            pickupAtEpochMillis = pickup,
            summary = rawText.lineSequence().firstOrNull()?.take(40).orEmpty(),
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
        const val ESTIMATED_CUTOFF_LEAD_MILLIS = 30 * 60_000L
    }
}
