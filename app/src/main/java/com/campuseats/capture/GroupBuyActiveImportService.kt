package com.campuseats.capture

import com.campuseats.core.Clock
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionRecognitionPolicy
import com.campuseats.core.VisionSupport
import com.campuseats.parser.GroupBuyActiveAiParser
import com.campuseats.parser.GroupBuyActiveDraft
import com.campuseats.parser.GroupBuyL1Parser
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.MerchantMatch
import com.campuseats.parser.MerchantMatcher
import com.campuseats.parser.ParseInput
import com.campuseats.parser.ParsedSlot
import com.campuseats.parser.PickupPointMatcher
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MealIdentity
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.PickupPointRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TimeSource
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.toMealSlot
import kotlinx.coroutines.flow.first
import java.time.Instant

/**
 * 主动识图 / 主动文本导入编排结果。
 */
sealed interface GroupBuyActiveOutcome {
    /** 结果卡片上的真实来源标注。 */
    val origin: ParseOrigin

    /** 命中已收录商家（精确或别名）：已直接落成开团活动，时间来源记为 AI 识别。 */
    data class ActivityLanded(
        val activity: GroupBuyActivity,
        override val origin: ParseOrigin,
    ) : GroupBuyActiveOutcome

    /** 未收录商家：预填好的活动确认草稿，确认时一键建店并落活动，不进入捕获线索。 */
    data class NewMerchantPending(
        val draft: GroupBuyActiveDraft,
        val candidates: List<MerchantProfile>,
        override val origin: ParseOrigin,
    ) : GroupBuyActiveOutcome

    /** 本地规则识别结果；是否命中商家由 [match] 给出，交回上层按既有表单 / 线索流程处理。 */
    data class LocalRule(
        val draft: GroupBuyActiveDraft,
        val match: MerchantMatch?,
        override val origin: ParseOrigin,
    ) : GroupBuyActiveOutcome
}

/**
 * 团购 / 开团主动导入编排：识图（图片）与文本导入（粘贴文案）两条入口共用同一套三档决策。
 *
 * AI 档由模型直出结构化字段并彻底绕过本地规则识别；本地规则档只在离线 OCR / 规则解析内取值。
 * 命中已收录商家直接落活动；未收录商家产出待确认草稿，确认动作才建店并落活动，全程不新增捕获线索。
 *
 * OCR 只经 [OcrEngine] 接缝；L2 只经 [L2ParserClient] 接缝，单测注入替身。
 */
class GroupBuyActiveImportService(
    private val ocrEngine: OcrEngine,
    private val merchants: MerchantRepository,
    private val groupBuys: GroupBuyRepository,
    private val clock: Clock,
    private val matcher: MerchantMatcher = MerchantMatcher(),
    private val l2Client: L2ParserClient? = null,
    private val resolveVision: (suspend () -> VisionEnvironment)? = null,
    private val imageDataUrlProvider: suspend (String) -> String? = { null },
    private val activitySavedPort: GroupBuyActivitySavePort = NoOpGroupBuyActivitySavePort,
    private val localParser: GroupBuyL1Parser = GroupBuyL1Parser(),
    /** 商家运行画像（锁定规则 + ACTIVE 推测规律）双区上下文；未注入时不附加画像段。 */
    private val operatingProfile: MerchantOperatingProfileService? = null,
    private val watchSources: WatchSourceRepository? = null,
    private val pickupPoints: PickupPointRepository? = null,
    /** 记下主动导入落下的活动 id：后台学习据此跳过非托管通知来源的纠偏。 */
    private val activeImportRecorder: suspend (String) -> Unit = {},
) {

    /** 主动识图：图片经三档决策后结构化解析。 */
    suspend fun analyzeImage(imageUri: String): Result<GroupBuyActiveOutcome> {
        val env = currentEnv()
        val decision = VisionRecognitionPolicy.decide(env.mode, env.configured, env.support, env.isOnline)
        return when (decision) {
            is VisionDecision.EntryDisabled ->
                Result.failure(VisionEntryDisabledException(decision.reason))

            VisionDecision.OfflineOcr -> {
                val recognized = runCatching { ocrEngine.recognizeText(imageUri) }
                    .getOrElse { return Result.failure(it) }
                val text = recognized.getOrElse { return Result.failure(it) }
                Result.success(localOutcome(text, env))
            }

            is VisionDecision.DirectUpload ->
                runAi(imageUri = imageUri, text = null, env = env, fallback = decision.fallbackToOffline)
        }
    }

    /** 主动文本导入：粘贴文案经同一套三档决策解析。 */
    suspend fun analyzeText(text: String): Result<GroupBuyActiveOutcome> {
        val env = currentEnv()
        val decision = VisionRecognitionPolicy.decide(env.mode, env.configured, env.support, env.isOnline)
        return when (decision) {
            is VisionDecision.EntryDisabled ->
                Result.failure(VisionEntryDisabledException(decision.reason))

            VisionDecision.OfflineOcr -> Result.success(localOutcome(text, env))

            is VisionDecision.DirectUpload ->
                runAi(imageUri = null, text = text, env = env, fallback = decision.fallbackToOffline)
        }
    }

    /**
     * 待确认草稿一键落库：选已有商家挂到该商家；留空则按推断供给形态新建商家后落活动。
     * 全程不写捕获线索。
     */
    suspend fun confirmPending(
        pending: GroupBuyActiveOutcome.NewMerchantPending,
        existingMerchantId: String?,
    ): GroupBuyActivity {
        val draft = pending.draft
        val profile = if (existingMerchantId.isNullOrBlank()) {
            require(!draft.merchantName.isNullOrBlank()) { "新建商家需要名称" }
            merchants.createQuickMerchant(
                name = draft.merchantName!!,
                supplyMode = draft.supplyMode ?: SupplyMode.ONLINE_BAKERY,
            )
        } else {
            requireNotNull(merchants.observeMerchant(existingMerchantId).first()) { "商家不存在" }
        }
        val activity = upsertActive(buildActivityDraft(profile, draft, rawText = null))
        activitySavedPort.onActivitySaved(activity.id)
        return activity
    }

    private suspend fun runAi(
        imageUri: String?,
        text: String?,
        env: VisionEnvironment,
        fallback: Boolean,
    ): Result<GroupBuyActiveOutcome> {
        val client = l2Client ?: return Result.failure(IllegalStateException("AI 客户端未装配"))
        val dataUrl = imageUri?.let { imageDataUrlProvider(it) }
        if (imageUri != null && dataUrl == null) {
            return Result.failure(IllegalStateException("图片读取失败"))
        }
        // 先用本地规则从文案粗提候选商家名，命中熟店时把该商家的锁定规则 + ACTIVE 推测规律
        // 作为双区上下文一并喂给 AI 识图；锁定规则优先级显式更高。离线 / 未配置模型时不走到这一步。
        val all = merchants.observeMerchants().first()
        val candidateName = text?.let { localParser.parse(it, clock).candidateMerchantName }
        val preMatch = matcher.match(candidateName, null, all)
        val profileContext = preMatch?.let { match ->
            operatingProfile?.buildContextText(match.profile.merchant.id)
        }.orEmpty()
        val enrichedText = listOf(profileContext, text.orEmpty())
            .filter { it.isNotEmpty() }
            .joinToString("\n")
        val aiResult = runCatching {
            val input = ParseInput(
                systemPrompt = GROUP_BUY_STRUCTURED_PROMPT,
                imageUri = dataUrl,
                text = enrichedText,
            )
            client.parse(input).getOrThrow()
        }
        val aiDraft = aiResult.getOrNull()?.let { GroupBuyActiveAiParser.parse(it, clock) }
        if (aiDraft != null) {
            val match = matcher.match(aiDraft.merchantName, null, all)
            return Result.success(routeByMatch(aiDraft, match, ParseOrigin.ai(), all, rawText = text))
        }
        if (!fallback) {
            // 仅 AI 档：AI 解析失败不静默回退本地规则，把原始失败如实上抛。
            return Result.failure(aiResult.exceptionOrNull() ?: IllegalStateException("AI 未返回可用结构化结果"))
        }
        return Result.success(localOutcome(text ?: "", env, degradedReason = AI_FALLBACK_REASON))
    }

    private suspend fun localOutcome(
        text: String,
        env: VisionEnvironment,
        degradedReason: String? = null,
    ): GroupBuyActiveOutcome {
        val l1 = localParser.parse(text, clock)
        val draft = GroupBuyActiveDraft(
            merchantName = l1.candidateMerchantName,
            supplyMode = null,
            openAtEpochMillis = l1.slots.firstOrNull()?.openEpochMillis(clock),
            cutoffAtEpochMillis = l1.slots.firstOrNull()?.cutoffEpochMillis(clock),
            pickupAtEpochMillis = l1.slots.firstOrNull()?.pickupEpochMillis(clock),
            itemNames = emptyList(),
            summary = text.lineSequence().firstOrNull { it.isNotBlank() },
            priceCents = null,
        )
        val all = merchants.observeMerchants().first()
        val match = matcher.match(draft.merchantName, null, all)
        val enrichedDraft = if (match != null && match.autoPromotable) {
            val resolvedPickup = resolveAutofill(
                profile = match.profile,
                openAt = draft.openAtEpochMillis,
                cutoffAt = draft.cutoffAtEpochMillis,
                explicitPickupAt = draft.pickupAtEpochMillis,
                rawText = text,
                summary = draft.summary,
            ).pickupAtEpochMillis
            draft.copy(pickupAtEpochMillis = resolvedPickup)
        } else {
            draft
        }
        val origin = ParseOrigin.local(reason = degradedReason ?: localReason(env))
        return GroupBuyActiveOutcome.LocalRule(enrichedDraft, match, origin)
    }

    private suspend fun routeByMatch(
        draft: GroupBuyActiveDraft,
        match: MerchantMatch?,
        origin: ParseOrigin,
        all: List<MerchantProfile>,
        rawText: String? = null,
    ): GroupBuyActiveOutcome {
        return if (match != null && match.autoPromotable) {
            val activity = upsertActive(buildActivityDraft(match.profile, draft, rawText = rawText))
            activitySavedPort.onActivitySaved(activity.id)
            GroupBuyActiveOutcome.ActivityLanded(activity, origin)
        } else {
            val fuzzy = matcher.fuzzyCandidates(draft.merchantName, all)
            GroupBuyActiveOutcome.NewMerchantPending(draft, fuzzy, origin)
        }
    }

    private suspend fun upsertActive(draft: GroupBuyActivityDraft): GroupBuyActivity {
        val activity = groupBuys.upsertAutoCaptured(draft)
            // 受人工保护 / 一次性抑制等情形下退化为直接写入，保证主动导入活动仍落库。
            ?: groupBuys.upsert(draft.copy(autoCaptured = true))
        activeImportRecorder(activity.id)
        return activity
    }

    private suspend fun buildActivityDraft(
        profile: MerchantProfile,
        draft: GroupBuyActiveDraft,
        rawText: String?,
    ): GroupBuyActivityDraft {
        val mode = GroupBuyActivityMode.fromSupplyMode(profile.merchant.supplyMode)
        val zone = clock.zoneId()
        val summary = listOfNotNull(
            draft.summary?.takeIf { it.isNotBlank() },
            draft.itemNames.takeIf { it.isNotEmpty() }?.joinToString("、"),
        ).joinToString("：")
        val autofill = resolveAutofill(
            profile = profile,
            openAt = draft.openAtEpochMillis,
            cutoffAt = draft.cutoffAtEpochMillis,
            explicitPickupAt = draft.pickupAtEpochMillis,
            rawText = rawText,
            summary = draft.summary,
        )
        val anchor = autofill.pickupAtEpochMillis ?: draft.cutoffAtEpochMillis ?: draft.openAtEpochMillis
        val mealDate = anchor?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay() }
        val mealSlot = if (mode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL) {
            inferSlot(profile, draft.openAtEpochMillis, draft.cutoffAtEpochMillis, autofill.pickupAtEpochMillis, rawText, draft.summary)
        } else {
            null
        }
        return GroupBuyActivityDraft(
            merchantId = profile.merchant.id,
            activityMode = mode,
            channelEntryId = profile.preferredChannel?.id,
            openAtEpochMillis = draft.openAtEpochMillis,
            cutoffAtEpochMillis = draft.cutoffAtEpochMillis,
            pickupAtEpochMillis = autofill.pickupAtEpochMillis,
            summary = summary,
            pickupPointId = autofill.providedPickupPointIds.firstOrNull(),
            providedPickupPointIds = autofill.providedPickupPointIds,
            mealDateEpochDay = mealDate,
            mealSlot = mealSlot,
            mealDateResolved = mealDate != null,
            mealSlotResolved = mealSlot != null,
            timeSource = TimeSource.AI,
            autoCaptured = true,
        )
    }

    private suspend fun resolveAutofill(
        profile: MerchantProfile,
        openAt: Long?,
        cutoffAt: Long?,
        explicitPickupAt: Long?,
        rawText: String?,
        summary: String?,
    ): AutofillResult {
        val zone = clock.zoneId()
        val mode = GroupBuyActivityMode.fromSupplyMode(profile.merchant.supplyMode)
        val isCampusMeal = mode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL
        val anchor = explicitPickupAt ?: cutoffAt ?: openAt
        val mealDate = anchor?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay() }
        val inferredSlot = if (isCampusMeal) {
            inferSlot(profile, openAt, cutoffAt, explicitPickupAt, rawText, summary)
        } else {
            null
        }
        val configuredRules = if (isCampusMeal) {
            profile.merchant.bookingWindowRules.filter { it.isConfigured }
        } else {
            emptyList()
        }
        val matchedRule = inferredSlot?.let { slot -> configuredRules.firstOrNull { it.slot == slot } }
        val recentSameSlot = if (isCampusMeal && inferredSlot != null) {
            groupBuys.listRecentConfirmedByMerchantAndSlot(profile.merchant.id, inferredSlot, 3)
        } else {
            emptyList()
        }
        val allPoints = pickupPoints?.listAll().orEmpty()
        val explicitPointIds = if (allPoints.isNotEmpty()) {
            val searchText = listOfNotNull(rawText, summary)
                .filter { it.isNotBlank() }
                .joinToString("\n")
            PickupPointMatcher().match(searchText, allPoints).map { it.point.id }.distinct()
        } else {
            emptyList()
        }
        val sources = watchSources?.listForMerchant(profile.merchant.id).orEmpty()
        val effectiveDefaultPointIds = if (sources.isEmpty()) {
            profile.merchant.defaultPickupPointIds.distinct()
        } else {
            sources.flatMap { source ->
                source.pickupPointIds.ifEmpty { profile.merchant.defaultPickupPointIds }
            }.distinct()
        }
        return GroupBuyAutofillResolver.resolve(
            explicitPickupAt = explicitPickupAt,
            explicitPointIds = explicitPointIds,
            cutoffAtEpochMillis = cutoffAt,
            mealDateEpochDay = if (isCampusMeal) mealDate else null,
            matchedRule = matchedRule,
            effectiveDefaultPointIds = effectiveDefaultPointIds,
            recentConfirmedSameSlot = if (isCampusMeal) recentSameSlot else emptyList(),
            zoneId = zone,
            mealSlot = inferredSlot,
        )
    }

    private fun inferSlot(
        profile: MerchantProfile,
        openAt: Long?,
        cutoffAt: Long?,
        pickupAt: Long?,
        rawText: String?,
        summary: String?,
    ): CampusMealSlot? {
        val zone = clock.zoneId()
        val textSlot = listOfNotNull(rawText, summary)
            .firstNotNullOfOrNull { text ->
                localParser.parse(text, clock).slots.firstOrNull()?.bucket?.toMealSlot()
            }
        val anchorSlot = if (pickupAt != null || cutoffAt != null) {
            MealIdentity.mealSlot(openAt, cutoffAt, pickupAt, zone)
        } else {
            textSlot ?: MealIdentity.mealSlot(openAt, cutoffAt, pickupAt, zone)
        }
        val configuredRules = profile.merchant.bookingWindowRules.filter { it.isConfigured }
        return anchorSlot ?: configuredRules.singleOrNull()?.slot
    }

    private suspend fun currentEnv(): VisionEnvironment = resolveVision?.invoke()
        ?: VisionEnvironment(VisionMode.OFFLINE_ONLY, configured = false, VisionSupport.UNKNOWN, isOnline = false)

    /** 本地规则档的降级原因：自动档因 AI 不可用回落时带原因；用户显式选本地时不记降级。 */
    private fun localReason(env: VisionEnvironment): String? =
        if (env.mode == VisionMode.AUTO) AI_FALLBACK_REASON else null

    private fun ParsedSlot.openEpochMillis(clock: Clock): Long? =
        openMinuteOfDay?.let { slotMillis(dateEpochDay, it, clock) }

    private fun ParsedSlot.cutoffEpochMillis(clock: Clock): Long? =
        cutoffMinuteOfDay?.let { slotMillis(dateEpochDay, it, clock) }

    private fun ParsedSlot.pickupEpochMillis(clock: Clock): Long? =
        pickupMinuteOfDay?.let { slotMillis(dateEpochDay, it, clock) }

    private fun slotMillis(dateEpochDay: Long, minuteOfDay: Int, clock: Clock): Long =
        java.time.LocalDate.ofEpochDay(dateEpochDay)
            .atTime(minuteOfDay / 60, minuteOfDay % 60)
            .atZone(clock.zoneId())
            .toInstant().toEpochMilli()

    companion object {
        const val AI_FALLBACK_REASON = "AI 不可用，已回退本地规则识别"

        private const val GROUP_BUY_STRUCTURED_PROMPT =
            "你是团购 / 开团公告结构化解析器。从截图或文案中提取商家名、供给形态、开团 / 截单 / 取餐时间与选品摘要，" +
                "只输出宽容 JSON，不要解释、不要 Markdown：\n" +
                "{\n" +
                "  \"merchantName\": \"商家名（看不清就留空字符串）\",\n" +
                "  \"supplyMode\": \"CAMPUS_GROUP_MEAL | ONLINE_BAKERY | DELIVERY | RETAIL_BRAND（推断不出留空）\",\n" +
                "  \"openAt\": \"yyyy-M-d HH:mm 或留空\",\n" +
                "  \"cutoffAt\": \"yyyy-M-d HH:mm 或留空\",\n" +
                "  \"pickupAt\": \"yyyy-M-d HH:mm 或留空\",\n" +
                "  \"items\": [\"选品1\", \"选品2\"],\n" +
                "  \"summary\": \"一句话摘要\",\n" +
                "  \"priceYuan\": \"参考价元，没有就留空\"\n" +
                "}\n" +
                "价格是金额，不要当成日期；不要编造商家名、价格或时间。"
    }
}
