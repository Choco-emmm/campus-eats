package com.campuseats.purchase

import com.campuseats.core.ByokConfigResolver
import com.campuseats.core.Clock
import com.campuseats.parser.AiModule
import com.campuseats.parser.L2ChatRequest
import com.campuseats.parser.L2Transport
import com.campuseats.parser.ModelResponseCleaner
import com.campuseats.parser.SecretStore
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.PantryRepository
import com.campuseats.storage.PantrySpaceSnapshot
import com.campuseats.storage.PantrySpaceSnapshotProvider
import com.campuseats.storage.ReplenishmentListProvider
import com.campuseats.storage.TasteProfileRepository
import com.campuseats.storage.TrackedItemRepository
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/**
 * AI 采购建议编排：本地采集上下文 → 拼装候选与现状 → 大模型重排 → 确定性校验落地；
 * 未配置大模型、离线、网络 / 鉴权异常或解析无有效结果时，无感回退本地确定性面板。
 *
 * 与 AI 每日推荐职责互补：只覆盖零售品牌补货与线上团购跟团决策，严格排除常驻外卖与校园团餐；
 * 采购预算只来自本次输入的一次性需求文本，不读画像预算、不落持久字段。
 */
class PurchaseAdviceService(
    private val merchantRepository: MerchantRepository,
    private val trackedItemRepository: TrackedItemRepository,
    private val groupBuyRepository: GroupBuyRepository,
    private val pantryRepository: PantryRepository,
    private val mealRecordRepository: MealRecordRepository,
    private val tasteProfileRepository: TasteProfileRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val secretStore: SecretStore,
    private val transport: L2Transport,
    private val snapshotProvider: PantrySpaceSnapshotProvider,
    private val replenishmentProvider: ReplenishmentListProvider,
    private val clock: Clock,
    private val builder: PurchaseContextBuilder = PurchaseContextBuilder(),
    private val parser: PurchaseAdviceParser = PurchaseAdviceParser(),
    private val cache: PurchaseAdviceCache = PurchaseAdviceCache(clock, preferencesRepository),
) {
    private val configResolver = ByokConfigResolver(preferencesRepository, secretStore)

    suspend fun advise(
        oneShotDemand: String?,
        forceRefresh: Boolean = false,
    ): PurchaseAdviceResult {
        val demand = oneShotDemand?.takeIf { it.isNotBlank() }?.trim()

        if (!forceRefresh) {
            cache.get(demand)?.let { return attachProfiles(it) }
        }

        val context = gatherContext(demand)
        val config = configResolver.resolve()
        if (!config.isConfigured) {
            return localFallback(context, demand)
        }

        return runCatching {
            val includeNotes = preferencesRepository.observePreferences().first().aiIncludeMerchantNotes
            val assembly = builder.build(context, includeMerchantNotes = includeNotes)
            val endpoint = config.baseUrl.trimEnd('/') + "/chat/completions"
            // 是否脱敏由外发出口（AuditedL2Transport）按用户开关统一决定并如实写审计标记。
            val request = L2ChatRequest(
                endpoint = endpoint,
                apiKey = config.apiKey ?: "",
                model = config.modelName.trim(),
                systemPrompt = assembly.systemPrompt,
                userText = assembly.userText,
                module = AiModule.PURCHASE_ADVICE,
            )
            val body = transport.postChatCompletion(request).getOrThrow()
            val content = extractContent(body)
            val parsed = parser.parse(content, context) ?: error("大模型响应无法解析")

            if (parsed.decisions.isEmpty() && parsed.suggestions.isEmpty() && parsed.inspirations.isEmpty()) {
                error("大模型未返回有效建议")
            }

            val result = PurchaseAdviceResult(
                summary = parsed.summary,
                decisions = parsed.decisions,
                suggestions = parsed.suggestions,
                inspirations = parsed.inspirations,
                source = AdviceSource.AI,
                fallbackNotice = null,
                generatedAtEpochMillis = clock.nowEpochMillis(),
                demandSnapshot = demand,
                localPanel = null,
            )
            cache.store(demand, result)
            result
        }.getOrElse {
            localFallback(context, demand)
        }
    }

    /** 只读探查当日缓存：命中则直接复用，不进入加载态、不调用模型。 */
    suspend fun peek(oneShotDemand: String?): PurchaseAdviceResult? =
        cache.get(oneShotDemand)?.let { attachProfiles(it) }

    /** 画像 / 避雷 / 现货变更：仅把本地缓存标脏，不立即触发后台请求。 */
    suspend fun markCacheDirty() = cache.markDirty()

    /** 从本地仓库按商家 ID 回填画像引用；持久化记录不跨进程保存 Room 实体。 */
    private suspend fun attachProfiles(result: PurchaseAdviceResult): PurchaseAdviceResult {
        val profiles = merchantRepository.observeMerchants().first()
            .associateBy { it.merchant.id }
        return result.copy(
            decisions = result.decisions.map { it.copy(profile = profiles[it.merchantId]) },
            suggestions = result.suggestions.map { it.copy(profile = profiles[it.merchantId]) },
        )
    }

    private suspend fun gatherContext(demand: String?): AdviceContext {
        val profiles = merchantRepository.observeMerchants().first()
        // 已归档商家及其关注单品 / 活动都不再进入采购候选池，历史记录本身仍保留。
        val eligibleMerchantIds = profiles.mapTo(HashSet()) { it.merchant.id }
        val candidates = profiles.filter { profile ->
            profile.merchant.supplyMode.feedsPurchaseAdvice
        }.filter { profile ->
            profile.merchant.stance != MerchantStance.AVOID &&
                !profile.merchant.isArchived &&
                profile.merchant.deletedAtEpochMillis == null
        }
        val trackedCandidates = trackedItemRepository.trackedItems()
            .filter { it.merchantId in eligibleMerchantIds }
        val activityCandidates = groupBuyRepository.getAllActivities().filter { activity ->
            activity.activityMode == GroupBuyActivityMode.ONLINE_GROUP_BUY &&
                activity.merchantId in eligibleMerchantIds &&
                !activity.isClosed &&
                activity.disposition != GroupBuyDisposition.JOINED &&
                activity.disposition != GroupBuyDisposition.SKIPPED
        }
        val pantryItems = pantryRepository.stockPantryItems()
        val snapshot = snapshotProvider.observeSnapshot().first()

        val unavailable = SpaceAvailabilityFilter.unavailableZones(snapshot)
        val merchantZones = SpaceAvailabilityFilter.merchantZones(pantryItems)
        val itemZones = SpaceAvailabilityFilter.itemZones(pantryItems)
        val excluded = mutableListOf<FilteredCandidate>()

        val eligibleMerchants = candidates.filter { profile ->
            val blocked = SpaceAvailabilityFilter.merchantBlocked(
                profile.merchant.id,
                merchantZones,
                unavailable,
            )
            if (blocked) {
                excluded += FilteredCandidate(
                    FilteredCandidate.Kind.MERCHANT,
                    profile.merchant.name,
                    "现有囤货归属已标记无此空间的温区",
                )
            }
            !blocked
        }
        val trackedItems = trackedCandidates.filter { item ->
            val blocked = SpaceAvailabilityFilter.itemBlocked(
                item.merchantId,
                item.itemName,
                itemZones,
                unavailable,
            )
            if (blocked) {
                excluded += FilteredCandidate(
                    FilteredCandidate.Kind.TRACKED_ITEM,
                    item.itemName,
                    "现有囤货归属已标记无此空间的温区",
                )
            }
            !blocked
        }
        val activities = activityCandidates.filter { activity ->
            val blocked = SpaceAvailabilityFilter.merchantBlocked(
                activity.merchantId,
                merchantZones,
                unavailable,
            )
            if (blocked) {
                excluded += FilteredCandidate(
                    FilteredCandidate.Kind.ACTIVITY,
                    activity.summary,
                    "现有囤货归属已标记无此空间的温区",
                )
            }
            !blocked
        }

        val profile = tasteProfileRepository.profile()
        val activeStatuses = tasteProfileRepository.activeStatuses(profile)
        val records = mealRecordRepository.observeAllRecords().first()
        val nowEpochMillis = clock.nowEpochMillis()

        return AdviceContext(
            eligibleMerchants = eligibleMerchants,
            trackedItems = trackedItems,
            activities = activities,
            pantryItems = pantryItems,
            snapshot = snapshot,
            profile = profile,
            activeStatuses = activeStatuses,
            records = records,
            oneShotDemand = demand,
            nowEpochMillis = nowEpochMillis,
            excludedCandidates = excluded,
        )
    }

    private suspend fun localFallback(
        context: AdviceContext,
        demand: String?,
    ): PurchaseAdviceResult {
        val replenishment = replenishmentProvider.observeReplenishmentList().first()
        val panel = LocalAdvicePanel(
            zones = context.snapshot.zones,
            inflightOrders = context.snapshot.inflightOrders,
            replenishment = replenishment,
        )
        val result = PurchaseAdviceResult(
            summary = null,
            decisions = emptyList(),
            suggestions = emptyList(),
            inspirations = emptyList(),
            source = AdviceSource.LOCAL_FALLBACK,
            fallbackNotice = "当前为本地离线建议，配置 AI 助手后可获得个性化采购建议",
            generatedAtEpochMillis = clock.nowEpochMillis(),
            demandSnapshot = demand,
            localPanel = panel,
        )
        // 兜底结果先留会话内存，避免未配置时反复空跑；不落持久缓存，
        // 配置模型后不会被过期兜底结果占用当日持久记录。
        cache.store(demand, result)
        return result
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
        val json = ModelResponseCleaner.LenientJson
        val contentRegex = Regex("""\"content\"\s*:\s*\"((?:[^\"\\]|\\.)*)\"""")
    }
}
