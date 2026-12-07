package com.campuseats.groupbuy

import com.campuseats.recommend.UrgentGroupMealProvider
import com.campuseats.storage.GroupBuyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 把「30 分钟内即将截单的校园团餐」接入每日推荐提权输入（Ticktet #13 → #12）。
 */
class GroupBuyUrgentProvider(
    private val repository: GroupBuyRepository,
) : UrgentGroupMealProvider {
    override fun observeUrgentCutoffs(): Flow<Map<String, Long>> =
        repository.observeUrgentActivities().map { activities ->
            activities.mapNotNull { activity ->
                activity.cutoffAtEpochMillis?.let { cutoff -> activity.merchantId to cutoff }
            }.toMap()
        }
}
