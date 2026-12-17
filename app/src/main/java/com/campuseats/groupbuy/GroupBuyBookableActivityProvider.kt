package com.campuseats.groupbuy

import com.campuseats.recommend.BookableActivityProvider
import com.campuseats.recommend.BookableMealActivity
import com.campuseats.storage.GroupBuyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 把此刻可订中的校园团餐活动转成推荐候选池准入所需的轻量摘要：
 * 只保留商家、用餐日与餐段，阶段可订中判定复用仓储既有口径（[GroupBuyRepository.observeBookableActivities]）。
 */
class GroupBuyBookableActivityProvider(
    private val repository: GroupBuyRepository,
) : BookableActivityProvider {
    override fun observeBookableMeals(): Flow<List<BookableMealActivity>> =
        repository.observeBookableActivities().map { activities ->
            activities.map { activity ->
                BookableMealActivity(
                    activityId = activity.id,
                    urgentCutoff = activity.cutoffAtEpochMillis.takeIf { activity.acceptsReminders },
                    merchantId = activity.merchantId,
                    mealDateEpochDay = repository.displayMealDay(activity),
                    mealSlot = activity.mealSlot,
                )
            }
        }
}
