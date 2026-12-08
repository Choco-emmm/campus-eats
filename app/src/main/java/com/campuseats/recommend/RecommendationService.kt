package com.campuseats.recommend

import com.campuseats.core.Clock
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

/**
 * 临期校园团餐提权输入。Ticket #12 先以空实现占位，Ticket #13 落地真实开团数据后直接替换。
 */
interface UrgentGroupMealProvider {
    fun observeUrgentCutoffs(): Flow<Map<String, Long>>
}

object NoUrgentGroupMeals : UrgentGroupMealProvider {
    override fun observeUrgentCutoffs(): Flow<Map<String, Long>> = flowOf(emptyMap())
}

/**
 * 把仓库数据装配成「翻牌候选队列」，业务排序全部委托给纯 Kotlin [RecommendationEngine]。
 */
class RecommendationService(
    private val merchantRepository: MerchantRepository,
    private val mealRecordRepository: MealRecordRepository,
    private val urgentProvider: UrgentGroupMealProvider,
    private val clock: Clock,
    private val engine: RecommendationEngine = RecommendationEngine(),
) {
    fun observeRecommendations(
        filters: RecommendationFilters = RecommendationFilters(),
    ): Flow<List<Recommendation>> {
        val merchants: Flow<List<MerchantProfile>> = merchantRepository.observeMerchants()
        val records: Flow<List<MealRecord>> = mealRecordRepository.observeAllRecords()
        return combine(merchants, records, urgentProvider.observeUrgentCutoffs()) { merchantList, recordList, urgent ->
            engine.rank(
                candidates = merchantList,
                recordsByMerchant = recordList.groupBy { it.merchantId },
                urgentCutoffs = urgent,
                filters = filters,
                nowEpochMillis = clock.nowEpochMillis(),
            )
        }
    }
}
