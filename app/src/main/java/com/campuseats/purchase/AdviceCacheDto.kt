package com.campuseats.purchase

import com.campuseats.parser.ModelResponseCleaner
import com.campuseats.storage.ActivityCardState
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 持久化缓存的开团决策条目；字段均带默认值，容忍旧版本缺字段。 */
@Serializable
data class DecisionCacheDto(
    val activityId: String,
    val verdict: String,
    val reason: String,
    val suggestedItems: List<String> = emptyList(),
    val merchantId: String,
    val merchantName: String? = null,
    val activitySummary: String,
    /** 建议生成时刻的活动卡片状态快照；旧记录缺字段时回退为可订。 */
    val cardState: String = ActivityCardState.BOOKABLE.name,
)

/** 持久化缓存的建议采购条目；字段均带默认值，容忍旧版本缺字段。 */
@Serializable
data class SuggestionCacheDto(
    val merchantId: String,
    val trackedItemId: String? = null,
    val reason: String,
    val targetPriceNote: String? = null,
    val merchantName: String? = null,
)

/** 持久化缓存的库外灵感条目。 */
@Serializable
data class InspirationCacheDto(
    val label: String,
    val reason: String,
)

/**
 * 当日采购建议持久化记录：自然日纪元日 + 生成时间戳 + 需求快照 + 四段结构化建议。
 * 解析失败、字段缺失或枚举无法识别时由编解码层回退到无缓存，不向外抛出异常。
 */
@Serializable
data class AdviceCacheDto(
    val epochDay: Long,
    val generatedAtEpochMillis: Long,
    val demandSnapshot: String? = null,
    val summary: String? = null,
    val decisions: List<DecisionCacheDto> = emptyList(),
    val suggestions: List<SuggestionCacheDto> = emptyList(),
    val inspirations: List<InspirationCacheDto> = emptyList(),
    val source: String,
    val fallbackNotice: String? = null,
    val dirty: Boolean = false,
)

/** 缓存记录的序列化 / 反序列化与领域模型互转；纯 Kotlin，不触碰 Android 框架。 */
internal object AdviceCacheCodec {

    private val json: Json = ModelResponseCleaner.LenientJson

    fun encode(dto: AdviceCacheDto): String = json.encodeToString(AdviceCacheDto.serializer(), dto)

    /** 宽松解码：任何损坏 / 缺字段 / 未知枚举都回退 null，由调用方按无缓存处理。 */
    fun decode(raw: String): AdviceCacheDto? =
        runCatching { json.decodeFromString(AdviceCacheDto.serializer(), raw) }.getOrNull()

    fun fromResult(
        result: PurchaseAdviceResult,
        epochDay: Long,
        demand: String?,
        dirty: Boolean,
    ): AdviceCacheDto = AdviceCacheDto(
        epochDay = epochDay,
        generatedAtEpochMillis = result.generatedAtEpochMillis,
        demandSnapshot = demand,
        summary = result.summary,
        decisions = result.decisions.map { decision ->
            DecisionCacheDto(
                activityId = decision.activityId,
                verdict = decision.verdict.name,
                reason = decision.reason,
                suggestedItems = decision.suggestedItems,
                merchantId = decision.merchantId,
                merchantName = decision.merchantName,
                activitySummary = decision.activitySummary,
                cardState = decision.cardState.name,
            )
        },
        suggestions = result.suggestions.map { suggestion ->
            SuggestionCacheDto(
                merchantId = suggestion.merchantId,
                trackedItemId = suggestion.trackedItemId,
                reason = suggestion.reason,
                targetPriceNote = suggestion.targetPriceNote,
                merchantName = suggestion.merchantName,
            )
        },
        inspirations = result.inspirations.map {
            InspirationCacheDto(label = it.label, reason = it.reason)
        },
        source = result.source.name,
        fallbackNotice = result.fallbackNotice,
        dirty = dirty,
    )

    fun toResult(dto: AdviceCacheDto): PurchaseAdviceResult {
        val source = runCatching { AdviceSource.valueOf(dto.source) }
            .getOrDefault(AdviceSource.AI)
        val decisions = dto.decisions.mapNotNull { entry ->
            val verdict = PurchaseVerdict.fromRaw(entry.verdict) ?: return@mapNotNull null
            val cardState = runCatching { ActivityCardState.valueOf(entry.cardState) }
                .getOrDefault(ActivityCardState.BOOKABLE)
            GroupBuyDecision(
                activityId = entry.activityId,
                verdict = verdict,
                reason = entry.reason,
                suggestedItems = entry.suggestedItems,
                merchantId = entry.merchantId,
                merchantName = entry.merchantName,
                activitySummary = entry.activitySummary,
                profile = null,
                cardState = cardState,
            )
        }
        val suggestions = dto.suggestions.map { entry ->
            PurchaseSuggestion(
                merchantId = entry.merchantId,
                trackedItemId = entry.trackedItemId,
                reason = entry.reason,
                targetPriceNote = entry.targetPriceNote,
                merchantName = entry.merchantName,
                profile = null,
            )
        }
        val inspirations = dto.inspirations.map {
            PurchaseInspiration(label = it.label, reason = it.reason)
        }
        return PurchaseAdviceResult(
            summary = dto.summary,
            decisions = decisions,
            suggestions = suggestions,
            inspirations = inspirations,
            source = source,
            fallbackNotice = dto.fallbackNotice,
            generatedAtEpochMillis = dto.generatedAtEpochMillis,
            demandSnapshot = dto.demandSnapshot,
            localPanel = null,
        )
    }
}
