package com.campuseats.recommend

import com.campuseats.core.ByokConfigResolver
import com.campuseats.core.Clock
import com.campuseats.core.DAY_MILLIS
import com.campuseats.parser.ByokConfig
import com.campuseats.parser.AiModule
import com.campuseats.parser.L2ChatRequest
import com.campuseats.parser.L2Transport
import com.campuseats.parser.ModelResponseCleaner
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.assignedOnly
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.PRIVATE_SOURCE_FALLBACK
import com.campuseats.storage.PantryContextSource
import com.campuseats.storage.PantryItem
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
    private val slotAssigner: SlotAssigner = SlotAssigner,
    private val reasonGuard: ReasonGuard = ReasonGuard(),
    private val cache: RecommendationCache = RecommendationCache(clock),
    private val pantryContext: PantryContextSource? = null,
    private val trackedContext: TrackedItemContextSource? = null,
    private val lastAiStore: LastAiRecommendationStore? = null,
    private val bookableProvider: BookableActivityProvider = NoBookableMeals,
) {
    private val configResolver = ByokConfigResolver(preferencesRepository, secretStore)

    /** 换一批排除队列按餐段分桶；切餐段不误排除。回调可能并发进入，加锁保护。 */
    private val exclusionLock = Any()
    private val excludedBySlot = mutableMapOf<MealSlot?, MutableList<String>>()
    private var refreshCount = 0

    internal fun observeAvailability() = kotlinx.coroutines.flow.combine(
        bookableProvider.observeBookableMeals(),
        urgentProvider.observeUrgentCutoffs(),
        preferencesRepository.observePoolPolicy(),
        ::MealAvailability,
    )

    suspend fun recommend(
        slot: MealSlot?,
        oneShotDemand: String?,
        forceRefresh: Boolean = false,
        manual: Boolean = false,
        targetEpochDay: Long = clock.today().toEpochDay(),
    ): DailyRecommendationResult {
        val demand = oneShotDemand?.takeIf { it.isNotBlank() }

        val cached = when {
            forceRefresh -> null
            demand != null -> cache.oneShot(slot, targetEpochDay)
            else -> cache.regular(slot, targetEpochDay)
        }
        val urgent = urgentProvider.observeUrgentCutoffs().first()
        val policy = preferencesRepository.observePoolPolicy().first()
        val bookableMeals = bookableProvider.observeBookableMeals().first()
        val availability = MealAvailability(bookableMeals, urgent, policy)
        if (cached != null && cached.availability == availability) return cached
        val profiles = merchantRepository.observeMerchants().first()
        val records = mealRecordRepository.observeAllRecords().first()
        val profile = tasteProfileRepository.profile()
        if (cached != null) {
            return localFallback(profiles, records, urgent, slot, demand, profile.userLocked.budget, targetEpochDay)
        }
        // 囤货现货是否进入推荐候选，由规则开关控制；关闭时严格排除，不进 Prompt 上下文。
        val pantryRows = if (policy.includePantryStock) {
            pantryContext?.let { buildPantryRows(it.stockPantryItems(), profiles) }.orEmpty()
        } else {
            emptyList()
        }
        val trackedItems = trackedContext?.trackedItems().orEmpty()
        val trackedRows = buildTrackedRows(trackedItems, profiles)
        val knownItems = knownItemsCollector.collect(trackedItems, records, clock.nowEpochMillis())

        val excluded = excludedFor(slot).toSet()
        val todayEpochDay = clock.today().toEpochDay().toInt()
        val available = availability.forTarget(targetEpochDay, slot, todayEpochDay, clock.nowEpochMillis())
        val candidates = recall.recall(
            profiles = profiles,
            records = records,
            urgentCutoffs = available.urgent,
            excludedMerchantIds = excluded,
            oneShotDemand = demand,
            slot = slot,
            now = clock.nowEpochMillis(),
            todayEpochDay = todayEpochDay,
            budget = profile.userLocked.budget,
            policy = policy,
            bookableMeals = available.meals,
        )

        val config = configResolver.resolve()
        if (!config.isConfigured) {
            return localFallback(profiles, records, urgent, slot, demand, profile.userLocked.budget, targetEpochDay)
        }

        return runCatching {
            val recentRecords = recentRecords(records)
            val ratio = SlotContract.ratio(profile.userLocked.explorationLevel)
            val includeNotes = preferencesRepository.observePreferences().first().aiIncludeMerchantNotes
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
                includeMerchantNotes = includeNotes,
            )
            val endpoint = config.baseUrl.trimEnd('/') + "/chat/completions"
            // 是否脱敏由外发出口（AuditedL2Transport）按用户开关统一决定并如实写审计标记。
            val request = L2ChatRequest(
                endpoint = endpoint,
                apiKey = config.apiKey ?: "",
                model = config.modelName.trim(),
                systemPrompt = assembly.systemPrompt,
                userText = assembly.userText,
                module = AiModule.DAILY_RECOMMENDATION,
            )
            val body = transport.postChatCompletion(request).getOrThrow()
            val content = extractContent(body)
            val picks = parser.parse(content, assembly.codeToMerchantId, candidates)
            val items = reconcile(picks, candidates, ratio)

            if (items.isEmpty()) throw IllegalStateException("大模型未返回有效候选")

            noteShownBatch(slot, items.map { it.profile.merchant.id })
            val result = DailyRecommendationResult(items, RecommendationSource.AI, null, availability)
            persistCache(slot, demand, result, targetEpochDay)
            // 仅用户手动发起且 AI 成功的结果写入跨日回看快照；自动加载 / 失败 / 降级都不落盘。
            if (manual) lastAiStore?.saveSuccess(demand, slot, result)
            result
        }.getOrElse {
            if (it is kotlinx.coroutines.CancellationException) throw it
            localFallback(profiles, records, urgent, slot, demand, profile.userLocked.budget, targetEpochDay)
        }
    }

    /**
     * 纯本地离线翻牌：不触发 AI 请求，沿用候选与商家印象筛选，72 小时内吃过降权排后。
     * 结果只留会话内缓存，不写入上次 AI 成功回看快照。
     */
    suspend fun localFlip(
        slot: MealSlot?,
        targetEpochDay: Long = clock.today().toEpochDay(),
    ): DailyRecommendationResult {
        val profiles = merchantRepository.observeMerchants().first()
        val records = mealRecordRepository.observeAllRecords().first()
        val urgent = urgentProvider.observeUrgentCutoffs().first()
        val budget = tasteProfileRepository.profile().userLocked.budget
        return localFallback(profiles, records, urgent, slot, null, budget, targetEpochDay)
    }

    /** 画像 / 记录 / 避雷变更：仅把本地缓存标脏，不立即触发后台 API 请求。 */
    fun markCacheDirty() = cache.markDirty()

    /** 当前 BYOK 配置快照：供装配层判断 AI 路径是否已配置，不触发外发请求。 */
    suspend fun currentConfig(): ByokConfig = configResolver.resolve()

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
        val usage = SlotUsage()
        val items = mutableListOf<RecommendedMerchant>()
        for (pick in picks) {
            val candidate = byId[pick.merchantId] ?: continue
            val assigned = slotAssigner.assign(candidate, pick.slot, ratio, usage)
            val slot = when (assigned) {
                is SlotDecision.Assigned -> assigned.slot
                SlotDecision.Dropped -> continue
            }
            val guarded = reasonGuard.guard(candidate, slot, pick.reason)
            val reason = when (guarded) {
                is GuardDecision.Kept -> guarded.reason
                GuardDecision.Dropped -> continue
            }
            val isCampus = candidate.profile.merchant.supplyMode.supportsMealSlot
            val badge = SlotContract.badge(slot, candidate.bucket, isCampus)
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

    private suspend fun localFallback(
        profiles: List<MerchantProfile>,
        records: List<MealRecord>,
        urgent: Map<String, Long>,
        slot: MealSlot?,
        demand: String?,
        budget: TasteBudget?,
        targetEpochDay: Long,
    ): DailyRecommendationResult {
        val policy = preferencesRepository.observePoolPolicy().first()
        val bookableMeals = bookableProvider.observeBookableMeals().first()
        val available = MealAvailability(bookableMeals, urgent, policy).forTarget(
            targetEpochDay, slot, clock.today().toEpochDay().toInt(), clock.nowEpochMillis(),
        )
        val ranked = engine.rank(
            candidates = profiles,
            recordsByMerchant = records.assignedOnly().groupBy { it.merchantId!! },
            urgentCutoffs = available.urgent,
            filters = RecommendationFilters(),
            nowEpochMillis = clock.nowEpochMillis(),
            todayEpochDay = clock.today().toEpochDay().toInt(),
            antiRepeatMode = AntiRepeatMode.DOWNGRAGE,
            policy = policy,
            bookableMeals = available.meals,
        )
        val effectiveBudget = budget?.effectiveFor(slot)
        // 离线兜底同时遵守预算软参考与槽位不变量；槽位内无合法候选时退回预算内原始排序，避免空卡。
        val withinBudget = ranked.filter { recommendation ->
            BudgetPolicy.verdict(effectiveBudget, recommendation.referencePriceCents) != BudgetVerdict.OVER_BUDGET
        }
        val eligible = withinBudget.filter { recommendation ->
            val stance = recommendation.profile.merchant.stance
            val recordCount = if (recommendation.lastEatenAtEpochMillis == null) 0 else 2
            recommendation.urgentCutoffAtEpochMillis != null ||
                SlotAssigner.safeEligible(stance, recommendation.recentGoodCount) ||
                SlotAssigner.exploreEligible(stance, recordCount)
        }
        val items = eligible.ifEmpty { withinBudget }.take(FALLBACK_PICK_COUNT).map { recommendation ->
            val verdict = BudgetPolicy.verdict(effectiveBudget, recommendation.referencePriceCents)
            val profile = recommendation.profile
            val stance = profile.merchant.stance
            val recordCount = if (recommendation.lastEatenAtEpochMillis == null) 0 else 2
            val slotAssigned = when {
                recommendation.urgentCutoffAtEpochMillis != null -> RecommendSlot.FIT
                SlotAssigner.safeEligible(stance, recommendation.recentGoodCount) -> RecommendSlot.SAFE
                else -> RecommendSlot.EXPLORE
            }
            val isCampus = profile.merchant.supplyMode.supportsMealSlot
            RecommendedMerchant(
                profile = profile,
                slot = slotAssigned,
                badge = SlotContract.badge(slotAssigned, CandidateBucket.SAFE, isCampus),
                reason = recommendation.reasonTexts.joinToString("；"),
                bucket = if (isCampus) CandidateBucket.CAMPUS else CandidateBucket.SAFE,
                budgetVerdict = verdict,
            )
        }
        val result = DailyRecommendationResult(
            items = items,
            source = RecommendationSource.LOCAL_FALLBACK,
            availability = MealAvailability(bookableMeals, urgent, policy),
            fallbackNotice = "当前为本地离线推荐，配置 AI 助手后可获得个性化建议",
        )
        // 单次需求兜底只写临时槽位，不覆盖同餐段常规缓存。
        persistCache(slot, demand, result, targetEpochDay)
        return result
    }

    private fun persistCache(
        slot: MealSlot?,
        demand: String?,
        result: DailyRecommendationResult,
        targetEpochDay: Long,
    ) {
        if (demand != null) {
            cache.storeOneShot(slot, targetEpochDay, result)
        } else {
            cache.storeRegular(slot, targetEpochDay, result)
        }
    }

    private fun recentRecords(records: List<MealRecord>): List<MealRecord> {
        val valid = records.filter { !it.excludeFromTasteProfile && it.isAssigned }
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
