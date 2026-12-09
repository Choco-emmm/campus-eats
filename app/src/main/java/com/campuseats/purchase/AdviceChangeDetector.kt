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
        /** 活动签名：活动 ID 与选品 / 摘要文本拼成；待开团转可订不改变签名，选品或价格确认变更才改变。 */
        val activitySignatures: Set<String>,
        val depletedStapleKeys: Set<TrackedItemKey>,
        val wantToTryKeys: Set<TrackedItemKey>,
    ) {
        val isEmpty: Boolean
            get() = activitySignatures.isEmpty() &&
                depletedStapleKeys.isEmpty() &&
                wantToTryKeys.isEmpty()
    }

    /** 读取当前三类信号并归一化为快照。 */
    suspend fun snapshot(): Snapshot {
        val activities = groupBuyRepository.getAllActivities()
            .filter { activity ->
                activity.activityMode == GroupBuyActivityMode.ONLINE_GROUP_BUY && activity.acceptsReminders
            }
            .map { activity -> activitySignature(activity.id, activity.summary) }
            .toSet()

        val depleted = pantryRepository.observeDepleted().first()
        val staples = trackedItemRepository.trackedItems().filter { it.tag == TrackedItemTag.STAPLE }
        val depletedStapleKeys = depleted.mapNotNull { item ->
            val merchantId = item.merchantId ?: return@mapNotNull null
            val key = TrackedItemKey(merchantId, item.itemName.trim())
            if (staples.any { TrackedItemKey(it.merchantId, it.itemName.trim()) == key }) {
                key
            } else {
                null
            }
        }.toSet()

        val wantToTryKeys = trackedItemRepository.trackedItems()
            .filter { it.tag == TrackedItemTag.WANT_TO_TRY }
            .map { TrackedItemKey(it.merchantId, it.itemName.trim()) }
            .toSet()

        return Snapshot(activities, depletedStapleKeys, wantToTryKeys)
    }

    /** 把快照编码成可持久化、可比对的稳定指纹字符串；纯本地编码，不产生网络请求。 */
    fun encode(snapshot: Snapshot): String {
        val activities = snapshot.activitySignatures.sorted().joinToString(RECORD_SEPARATOR)
        val staples = snapshot.depletedStapleKeys.map(::encodeKey).sorted().joinToString(RECORD_SEPARATOR)
        val wantToTry = snapshot.wantToTryKeys.map(::encodeKey).sorted().joinToString(RECORD_SEPARATOR)
        return "A($activities)|S($staples)|W($wantToTry)"
    }

    private fun activitySignature(id: String, summary: String): String =
        encodeField(id) + FIELD_SEPARATOR + encodeField(summary.trim())

    private fun encodeKey(key: TrackedItemKey): String =
        encodeField(key.merchantId ?: "") + FIELD_SEPARATOR + encodeField(key.itemName)

    private fun encodeField(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace(FIELD_SEPARATOR, "\\1")
        .replace(RECORD_SEPARATOR, "\\2")

    private companion object {
        const val FIELD_SEPARATOR = "\u001F"
        const val RECORD_SEPARATOR = "\u001E"
    }
}
