package com.campuseats.capture

import com.campuseats.core.DAY_MILLIS
import com.campuseats.parser.ParseMode
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.TimeSource
import com.campuseats.storage.WatchSource

/** 近 7 天统计窗口，用于识别频繁落入「待核实」的不规律发团来源（#262）。 */
const val IRREGULAR_SOURCE_WINDOW_DAYS: Long = 7L

/** 近 7 天累计达到该次数即轻提示引导单独开启 AI 托管（#262）。 */
const val IRREGULAR_SOURCE_PENDING_THRESHOLD: Int = 2

/** 单个不规律发团来源的按需升级提示。 */
data class IrregularSourceUpgradeHint(
    val source: WatchSource,
    val recentPendingCount: Int,
    val recentDeleteCount: Int = 0,
) {
    val message: String
        get() = if (recentDeleteCount >= DELETE_THRESHOLD) {
            "这个群近 7 天已有 $recentDeleteCount 次误判删除，要为它开启 AI 托管吗？"
        } else {
            "这个群近 7 天有 $recentPendingCount 次待核实，消息较不规律，要为它开启 AI 托管吗？"
        }
}

private const val DELETE_THRESHOLD = 3

/**
 * 纯函数评估器：在不新增数据库表的前提下，基于已有活动记录按发团来源统计近 7 天落入待核实的次数。
 *
 * 门控条件：
 * 1. 用户已配置大模型凭证（未配置时不展示任何升级提示）；
 * 2. 来源已启用且当前仍为纯本地规则识别（[ParseMode.LOCAL_ONLY]）；
 * 3. 来源未被本次会话忽略；
 * 4. 近七天该来源累计误判删除三次，或该商家本地活动累计待核实两次。
 */
object IrregularSourceUpgradeEvaluator {

    fun evaluate(
        watchSources: List<WatchSource>,
        activities: List<GroupBuyActivity>,
        nowMillis: Long,
        aiConfigured: Boolean,
        dismissedSourceIds: Set<String> = emptySet(),
        deleteCounts: Map<String, Int> = emptyMap(),
    ): Map<String, IrregularSourceUpgradeHint> {
        if (!aiConfigured) return emptyMap()
        val windowStart = nowMillis - IRREGULAR_SOURCE_WINDOW_DAYS * DAY_MILLIS

        val pendingCountByMerchant = activities
            .asSequence()
            .filter { activity ->
                activity.createdAtEpochMillis in windowStart..nowMillis &&
                    activity.openAtEpochMillis == null &&
                    activity.cutoffAtEpochMillis == null &&
                    !activity.manuallyEdited &&
                    activity.timeSource != TimeSource.AI
            }
            .groupingBy { it.merchantId }
            .eachCount()

        val result = LinkedHashMap<String, IrregularSourceUpgradeHint>()
        watchSources.forEach { source ->
            if (!source.enabled) return@forEach
            if (source.parseMode != ParseMode.LOCAL_ONLY) return@forEach
            if (source.id in dismissedSourceIds) return@forEach
            val count = pendingCountByMerchant[source.merchantId] ?: 0
            val deletes = deleteCounts[source.id] ?: 0
            if (count >= IRREGULAR_SOURCE_PENDING_THRESHOLD || deletes >= DELETE_THRESHOLD) {
                result[source.id] = IrregularSourceUpgradeHint(
                    source = source,
                    recentPendingCount = count,
                    recentDeleteCount = deletes,
                )
            }
        }
        return result
    }

    /** 供待核实活动卡片按商家快速查找对应来源的升级提示。 */
    fun hintForMerchant(
        hintsBySourceId: Map<String, IrregularSourceUpgradeHint>,
        merchantId: String,
    ): IrregularSourceUpgradeHint? =
        hintsBySourceId.values.firstOrNull { it.source.merchantId == merchantId }
}
