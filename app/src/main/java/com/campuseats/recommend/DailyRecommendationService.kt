package com.campuseats.recommend

import com.campuseats.core.ByokConfigResolver
import com.campuseats.core.Clock
import com.campuseats.core.DAY_MILLIS
import com.campuseats.parser.L2ChatRequest
import com.campuseats.parser.L2Transport
import com.campuseats.parser.ModelResponseCleaner
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.PRIVATE_SOURCE_FALLBACK
import com.campuseats.storage.PantryContextSource
import com.campuseats.storage.PantryItem
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TasteBudget
import com.campuseats.storage.TasteProfileRepository
import com.campuseats.storage.TrackedItem
import com.campuseats.storage.TrackedItemContextSource
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.parser.SecretStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/**
 * AI 每日推荐两阶段编排：本地三桶召回 → 低 Token Prompt 装配 → 大模型重排 → 强校验落地；
 * 未配置 BYOK、离线、网络 / 鉴权异常或无有效结果时，无感回退本地离线翻牌。
 */
class DailyRecommendationService(
    private val merchantRepository: MerchantRepository,
    private val mealRecordRepository: MealRecordRepository,
    private val urgentProvider: UrgentGroupMealProvider,
    private val preferencesRepository: UserPreferencesRepository,
    private val secretStore: SecretStore,
    private val transport: L2Transport,
    private val tasteProfileRepository: TasteProfileRepository,
    private val clock: Clock,
    private val engine: RecommendationEngine = RecommendationEngine(),
    private val recall: CandidateRecall = CandidateRecall(),
    private val promptBuilder: RecommendationPromptBuilder = RecommendationPromptBuilder(),
    private val knownItemsCollector: KnownItemsCollector = KnownItemsCollector(),
    private val parser: AiRecommendationParser = AiRecommendationParser(),
    private val cache: RecommendationCache = RecommendationCache(clock),
    private val pantryContext: PantryContextSource? = null,
    private val trackedContext: TrackedItemContextSource? = null,
) {
    private val configResolver = ByokConfigResolver(preferencesRepository, secretStore)

    /** 换一批排除队列按餐段分桶；切餐段不误排除。回调可能并发进入，加锁保护。 */
    private val exclusionLock = Any()
    private val excludedBySlot = mutableMapOf<MealSlot?, MutableList<String>>()
    private var refreshCount = 0

    suspend fun recommend(
        slot: MealSlot?,
        oneShotDemand: String?,
        forceRefresh: Boolean = false,
    ): DailyRecommendationResult {
        val demand = oneShotDemand?.takeIf { it.isNotBlank() }

        if (!forceRefresh) {
            val cached = if (demand != null) cache.oneShot(slot) else cache.regular(slot)
            if (cached != null) return cached
        }

        val profiles = merchantRepository.observeMerchants().first()
        val records = mealRecordRepository.observeAllRecords().first()
        val urgent = urgentProvider.observeUrgentCutoffs().first()
        val profile = tasteProfileRepository.profile()
        val pantryRows = pantryContext?.let { buildPantryRows(it.stockPantryItems(), profiles) }.orEmpty()
        val trackedItems = trackedContext?.trackedItems().orEmpty()
        val trackedRows = buildTrackedRows(trackedItems, profiles)
        val knownItems = knownItemsCollector.collect(trackedItems, records, clock.nowEpochMillis())

        val excluded = excludedFor(slot).toSet()
        val candidates = recall.recall(
            profiles = profiles,
            records = records,
            urgentCutoffs = urgent,
            excludedMerchantIds = excluded,
            oneShotDemand = demand,
            slot = slot,
            now = clock.nowEpochMillis(),
            budget = profile.userLocked.budget,
        )

        val config = configResolver.resolve()
        if (!config.isConfigured) {
            return localFallback(profiles, records, urgent, slot, demand, profile.userLocked.budget)
        }

        return runCatching {
            val recentRecords = recentRecords(records)
            val ratio = SlotContract.ratio(profile.userLocked.explorationLevel)
            val assembly = promptBuilder.build(
                candidates = candidates,
                profile = profile,
                activeStatuses = tasteProfileRepository.activeStatuses(profile),
                recentRecords = recentRecords,
                oneShotDemand = demand,
                slot = slot,
                ratio = ratio,
                pantryItems = pantryRows,
                trackedItems = trackedRows,
                knownItems = knownItems,
            )
            val endpoint = config.baseUrl.trimEnd('/') + "/chat/completions"
            val request = L2ChatRequest(
                endpoint = endpoint,
                apiKey = config.apiKey ?: "",
                model = config.modelName.trim(),
                systemPrompt = assembly.systemPrompt,
                userText = assembly.userText,
            )
            val body = transport.postChatCompletion(request).getOrThrow()
            val content = extractContent(body)
            val picks = parser.parse(content, assembly.codeToMerchantId, candidates)
            val items = reconcile(picks, candidates, ratio)

            if (items.isEmpty()) throw IllegalStateException("大模型未返回有效候选")

            noteShownBatch(slot, items.map { it.profile.merchant.id })
            val result = DailyRecommendationResult(items, RecommendationSource.AI, null)
            persistCache(slot, demand, result)
            result
        }.getOrElse {
            localFallback(profiles, records, urgent, slot, demand, profile.userLocked.budget)
        }
    }

    /** 画像 / 记录 / 避雷变更：仅把本地缓存标脏，不立即触发后台 API 请求。 */
    fun markCacheDirty() = cache.markDirty()

    /** 换一批后温和释放：滑动窗口保留最近两批，多次刷新后逐步放出旧排除项。 */
    private fun noteShownBatch(slot: MealSlot?, merchantIds: List<String>) {
        synchronized(exclusionLock) {
            refreshCount++
            val excluded = excludedFor(slot)
            excluded += merchantIds
            if (refreshCount > RELEASE_AFTER_REFRESHES) {
                val releaseCount = (excluded.size / 2).coerceAtMost(RELEASE_PER_REFRESH)
                repeat(releaseCount) { excluded.removeFirstOrNull() }
            }
            while (excluded.size > MAX_EXCLUDED) excluded.removeFirstOrNull()
        }
    }

    private fun excludedFor(slot: MealSlot?): MutableList<String> = synchronized(exclusionLock) {
        excludedBySlot.getOrPut(slot) { mutableListOf() }
    }

    private fun reconcile(
        picks: List<ParsedPick>,
        candidates: List<RecalledCandidate>,
        ratio: SlotContract.Ratio,
    ): List<RecommendedMerchant> {
        val byId = candidates.associateBy { it.profile.merchant.id }
        val items = mutableListOf<RecommendedMerchant>()
        var safeUsed = 0
        var exploreUsed = 0
        for (pick in picks) {
            val candidate = byId[pick.merchantId] ?: continue
            var slot = pick.slot ?: SlotContract.defaultSlot(candidate.bucket)
            when (slot) {
                RecommendSlot.EXPLORE -> {
                    if (exploreUsed >= ratio.explore) slot = RecommendSlot.SAFE else exploreUsed++
                }
                RecommendSlot.SAFE, RecommendSlot.FIT -> {
                    // 稳妥 / 贴合位受 ratio.safe 封顶；超额时若尝鲜位尚有配额则让位尝鲜，否则回落稳妥。
                    if (safeUsed >= ratio.safe) {
                        slot = if (exploreUsed < ratio.explore) RecommendSlot.EXPLORE else RecommendSlot.SAFE
                    }
                    if (slot == RecommendSlot.EXPLORE) exploreUsed++ else safeUsed++
                }
            }
            val isCampus = candidate.profile.merchant.supplyMode == SupplyMode.CAMPUS_GROUP_MEAL
            val badge = SlotContract.badge(slot, candidate.bucket, isCampus)
            val reason = pick.reason.ifBlank { localReason(candidate) }
            items += RecommendedMerchant(
                profile = candidate.profile,
                slot = slot,
                badge = badge,
                reason = reason,
                bucket = candidate.bucket,
                budgetVerdict = candidate.budgetVerdict,
            )
            if (items.size >= FINAL_PICK_COUNT) break
        }
        return items
    }

    private fun buildPantryRows(
        items: List<PantryItem>,
        profiles: List<MerchantProfile>,
    ): List<RecommendationPromptBuilder.PantryContextRow> {
        val nameById = profiles.associate { it.merchant.id to it.merchant.name }
        val today = clock.today().toEpochDay().toInt()
        return items.map { item ->
            RecommendationPromptBuilder.PantryContextRow(
                merchantName = item.merchantId?.let { nameById[it] } ?: PRIVATE_SOURCE_FALLBACK,
                itemName = item.itemName,
                quantity = item.quantity,
                unit = item.unit,
                storageLabel = item.storageType.displayName,
                freshnessLabel = item.freshness(today).displayName,
                daysUntilExpiry = item.daysUntilExpiry(today),
            )
        }
    }

    private fun buildTrackedRows(
        items: List<TrackedItem>,
        profiles: List<MerchantProfile>,
    ): List<RecommendationPromptBuilder.TrackedContextRow> {
        val nameById = profiles.associate { it.merchant.id to it.merchant.name }
        return items.map { item ->
            RecommendationPromptBuilder.TrackedContextRow(
                merchantName = nameById[item.merchantId] ?: "未知商家",
                itemName = item.itemName,
                tagLabel = item.tag.displayName,
                note = item.targetPriceNote,
            )
        }
    }

    private fun localReason(candidate: RecalledCandidate): String {
        val reasons = mutableListOf<String>()
        if (candidate.urgentCutoffAtEpochMillis != null) reasons += "今日校园团餐，留意截单时间"
        if (candidate.recentGoodCount > 0) reasons += "近 14 天收到 ${candidate.recentGoodCount} 次好评"
        candidate.daysSinceLastEaten?.let { days ->
            if (days > 0) reasons += "上次吃过 $days 天前"
        }
        if (candidate.likedItems.isNotEmpty()) reasons += "常点：${candidate.likedItems.joinToString("、")}"
        return reasons.joinToString("；").ifEmpty { "还没打过卡，正好试试" }
    }

    private fun localFallback(
        profiles: List<MerchantProfile>,
        records: List<MealRecord>,
        urgent: Map<String, Long>,
        slot: MealSlot?,
        demand: String?,
        budget: TasteBudget?,
    ): DailyRecommendationResult {
        val ranked = engine.rank(
            candidates = profiles,
            recordsByMerchant = records.groupBy { it.merchantId },
            urgentCutoffs = urgent,
            filters = RecommendationFilters(),
            nowEpochMillis = clock.nowEpochMillis(),
        )
        val effectiveBudget = budget?.effectiveFor(slot)
        val items = ranked.mapNotNull { recommendation ->
            val verdict = BudgetPolicy.verdict(effectiveBudget, recommendation.referencePriceCents)
            // 预算软参考：超出容忍上限的候选在离线兜底中同样排除；略超预算保留并标注。
            if (verdict == BudgetVerdict.OVER_BUDGET) return@mapNotNull null
            val profile = recommendation.profile
            val isCampus = profile.merchant.supplyMode == SupplyMode.CAMPUS_GROUP_MEAL
            val slotAssigned = if (recommendation.urgentCutoffAtEpochMillis != null) {
                RecommendSlot.FIT
            } else {
                RecommendSlot.SAFE
            }
            RecommendedMerchant(
                profile = profile,
                slot = slotAssigned,
                badge = SlotContract.badge(slotAssigned, CandidateBucket.SAFE, isCampus),
                reason = recommendation.reasonTexts.joinToString("；"),
                bucket = if (isCampus) CandidateBucket.CAMPUS else CandidateBucket.SAFE,
                budgetVerdict = verdict,
            )
        }.take(FALLBACK_PICK_COUNT)
        val result = DailyRecommendationResult(
            items = items,
            source = RecommendationSource.LOCAL_FALLBACK,
            fallbackNotice = "当前为本地离线推荐，配置 AI 助手后可获得个性化建议",
        )
        // 单次需求兜底只写临时槽位，不覆盖同餐段常规缓存。
        persistCache(slot, demand, result)
        return result
    }

    private fun persistCache(
        slot: MealSlot?,
        demand: String?,
        result: DailyRecommendationResult,
    ) {
        if (demand != null) cache.storeOneShot(slot, result) else cache.storeRegular(slot, result)
    }

    private fun recentRecords(records: List<MealRecord>): List<MealRecord> {
        val valid = records.filter { !it.excludeFromTasteProfile }
        if (valid.size <= RecommendationPromptBuilder.COLD_START_INLINE_MAX) return valid
        val windowFrom = clock.nowEpochMillis() - CandidateRecall.RECENT_WINDOW_DAYS * DAY_MILLIS
        return valid.filter { it.eatenAtEpochMillis != null && it.eatenAtEpochMillis!! >= windowFrom }
            .sortedByDescending { it.eatenAtEpochMillis }
            .take(RecommendationPromptBuilder.WINDOW_RECORDS_MAX)
    }

    private fun extractContent(body: String): String {
        runCatching {
            val response = json.decodeFromString(OpenAiResponse.serializer(), body)
            response.choices.firstOrNull()?.message?.content?.let { return it }
        }
        val match = contentRegex.find(body) ?: return body
        return unescape(match.groupValues[1])
    }

    private fun unescape(raw: String): String = raw
        .replace("\\n", "\n")
        .replace("\\\"", "\"")
        .replace("\\\\", "\\")

    @Serializable
    private data class OpenAiResponse(val choices: List<Choice> = emptyList())
    @Serializable
    private data class Choice(val message: Message? = null)
    @Serializable
    private data class Message(val content: String? = null)

    private companion object {
        const val FINAL_PICK_COUNT = 3
        const val FALLBACK_PICK_COUNT = 6
        const val MAX_EXCLUDED = 6
        const val RELEASE_AFTER_REFRESHES = 3
        const val RELEASE_PER_REFRESH = 2
        val json = ModelResponseCleaner.LenientJson
        val contentRegex = Regex("""\"content\"\s*:\s*\"((?:[^\"\\]|\\.)*)\"""")
    }
}
