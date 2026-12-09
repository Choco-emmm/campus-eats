package com.campuseats.purchase

import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.PantryRepository
import com.campuseats.storage.TrackedItemRepository
import com.campuseats.storage.TrackedItemTag
import kotlinx.coroutines.flow.first

/**
 * 本地变更指纹：只汇总三类会影响采购建议的信号，纯本地读取、不产生任何网络请求。
 * 指纹与上一次成功生成时留存的基线比对，存在实质变化才允许触发后台大模型调用。
 */
class AdviceChangeDetector(
    private val groupBuyRepository: GroupBuyRepository,
    private val pantryRepository: PantryRepository,
    private val trackedItemRepository: TrackedItemRepository,
) {
    /** 三类信号各自归一化后的稳定键集合。 */
    data class Snapshot(
        val pendingOnlineActivityIds: Set<String>,
        val depletedStapleKeys: Set<String>,
        val wantToTryKeys: Set<String>,
    ) {
        val isEmpty: Boolean
            get() = pendingOnlineActivityIds.isEmpty() &&
                depletedStapleKeys.isEmpty() &&
                wantToTryKeys.isEmpty()
    }

    /** 读取当前三类信号并归一化为快照。 */
    suspend fun snapshot(): Snapshot {
        val pendingActivities = groupBuyRepository.getAllActivities()
            .filter { activity ->
                activity.activityMode == GroupBuyActivityMode.ONLINE_GROUP_BUY && activity.acceptsReminders
            }
            .map { it.id }
            .toSet()

        val depleted = pantryRepository.observeDepleted().first()
        val staples = trackedItemRepository.trackedItems().filter { it.tag == TrackedItemTag.STAPLE }
        val depletedStapleKeys = depleted.mapNotNull { item ->
            val merchantId = item.merchantId ?: return@mapNotNull null
            if (staples.any { it.merchantId == merchantId && it.itemName == item.itemName }) {
                "$merchantId|${item.itemName}"
            } else {
                null
            }
        }.toSet()

        val wantToTryKeys = trackedItemRepository.trackedItems()
            .filter { it.tag == TrackedItemTag.WANT_TO_TRY }
            .map { "${it.merchantId}|${it.itemName}" }
            .toSet()

        return Snapshot(pendingActivities, depletedStapleKeys, wantToTryKeys)
    }

    /** 把快照编码成可持久化、可比对的稳定指纹字符串。 */
    fun encode(snapshot: Snapshot): String {
        val activities = snapshot.pendingOnlineActivityIds.sorted().joinToString(",")
        val staples = snapshot.depletedStapleKeys.sorted().joinToString(",")
        val wantToTry = snapshot.wantToTryKeys.sorted().joinToString(",")
        return "A($activities)|S($staples)|W($wantToTry)"
    }
}
