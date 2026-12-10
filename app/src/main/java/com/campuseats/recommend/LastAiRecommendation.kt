package com.campuseats.recommend

import com.campuseats.parser.ModelResponseCleaner
import com.campuseats.storage.MerchantProfile
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 首页回看的「上次成功手动 AI 推荐」：生成时间、原需求快照与已解析商家的推荐条目。
 * 仅保存用户手动发起且 AI 成功的那次；本地兜底 / 失败 / 自动加载都不写入。
 */
data class LastAiRecommendation(
    val generatedAtEpochMillis: Long,
    val demandSnapshot: String?,
    val items: List<RecommendedMerchant>,
)

/** 持久化条目：商家以 id 为主键，回读时按当前商家库重新解析，已删除商家丢弃。 */
@Serializable
internal data class RecommendedMerchantDto(
    val merchantId: String,
    val merchantName: String? = null,
    val slot: String,
    val badge: String,
    val reason: String,
    val bucket: String,
    val budgetVerdict: String,
)

/** 持久化快照：生成时间 + 原需求 + 餐段 + 条目；字段均带默认值，容忍旧版本缺字段。 */
@Serializable
internal data class LastAiRecommendationDto(
    val generatedAtEpochMillis: Long,
    val demandSnapshot: String? = null,
    val slot: String? = null,
    val items: List<RecommendedMerchantDto> = emptyList(),
)

/** 快照序列化 / 宽松反序列化：损坏 JSON、缺字段或枚举无法识别时回退为无快照。 */
internal object LastAiRecommendationCodec {

    private val json: Json = ModelResponseCleaner.LenientJson

    fun encode(dto: LastAiRecommendationDto): String =
        json.encodeToString(LastAiRecommendationDto.serializer(), dto)

    fun decode(raw: String): LastAiRecommendationDto? =
        runCatching { json.decodeFromString(LastAiRecommendationDto.serializer(), raw) }.getOrNull()

    fun toDto(
        generatedAtEpochMillis: Long,
        demandSnapshot: String?,
        slot: String?,
        items: List<RecommendedMerchant>,
    ): LastAiRecommendationDto = LastAiRecommendationDto(
        generatedAtEpochMillis = generatedAtEpochMillis,
        demandSnapshot = demandSnapshot,
        slot = slot,
        items = items.map { item ->
            RecommendedMerchantDto(
                merchantId = item.profile.merchant.id,
                merchantName = item.profile.merchant.name,
                slot = item.slot.name,
                badge = item.badge,
                reason = item.reason,
                bucket = item.bucket.name,
                budgetVerdict = item.budgetVerdict.name,
            )
        },
    )

    fun toDomain(
        dto: LastAiRecommendationDto,
        profiles: Map<String, MerchantProfile>,
    ): LastAiRecommendation? {
        val items = dto.items.mapNotNull { entry ->
            val profile = profiles[entry.merchantId] ?: return@mapNotNull null
            RecommendedMerchant(
                profile = profile,
                slot = runCatching { RecommendSlot.valueOf(entry.slot) }
                    .getOrDefault(RecommendSlot.EXPLORE),
                badge = entry.badge,
                reason = entry.reason,
                bucket = runCatching { CandidateBucket.valueOf(entry.bucket) }
                    .getOrDefault(CandidateBucket.SAFE),
                budgetVerdict = runCatching { BudgetVerdict.valueOf(entry.budgetVerdict) }
                    .getOrDefault(BudgetVerdict.NO_BUDGET),
            )
        }
        if (items.isEmpty()) return null
        return LastAiRecommendation(
            generatedAtEpochMillis = dto.generatedAtEpochMillis,
            demandSnapshot = dto.demandSnapshot,
            items = items,
        )
    }
}
