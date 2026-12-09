package com.campuseats.recommend

import com.campuseats.core.Clock
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.flow.first

/**
 * 上次成功手动 AI 推荐的持久化接缝：跨自然日、跨进程从 DataStore 读回快照。
 * 只有 AI 成功结果会写入；加载中、请求失败或降级本地结果都不触碰已落盘的上次成功结果。
 */
class LastAiRecommendationStore(
    private val preferences: UserPreferencesRepository,
    private val merchants: MerchantRepository,
    private val clock: Clock,
) {

    /** 保存一次手动 AI 成功结果；整体覆盖此前落盘的快照（需求 + 时间 + 条目）。 */
    suspend fun saveSuccess(
        demand: String?,
        slot: MealSlot?,
        result: DailyRecommendationResult,
    ) {
        val normalizedDemand = demand?.takeIf { it.isNotBlank() }
        val dto = LastAiRecommendationCodec.toDto(
            generatedAtEpochMillis = clock.nowEpochMillis(),
            demandSnapshot = normalizedDemand,
            slot = slot?.name,
            items = result.items,
        )
        preferences.writeLastAiRecommendationJson(LastAiRecommendationCodec.encode(dto))
    }

    /** 读回上次成功快照；无记录、解析失败或条目商家均已删除时返回 null。 */
    suspend fun recall(): LastAiRecommendation? {
        val raw = preferences.readLastAiRecommendationJson() ?: return null
        val dto = LastAiRecommendationCodec.decode(raw) ?: return null
        val profiles = merchants.observeMerchants().first()
            .associateBy { it.merchant.id }
        return LastAiRecommendationCodec.toDomain(dto, profiles)
    }
}
