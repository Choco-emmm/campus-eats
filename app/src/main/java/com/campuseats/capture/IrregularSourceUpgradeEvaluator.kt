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
) {
    val message: String
        get() = "这个群近 7 天有 $recentPendingCount 次待核实，消息较不规律，要为它开启 AI 托管吗？"
}

/**
 * 纯函数评估器：在不新增数据库表的前提下，基于已有活动记录按发团来源统计近 7 天落入待核实的次数。
 *
 * 门控条件：
 * 1. 用户已配置大模型凭证（未配置时不展示任何升级提示）；
 * 2. 来源已启用且当前仍为纯本地规则识别（[ParseMode.LOCAL_ONLY]）；
 * 3. 来源未被本次会话忽略；
 * 4. 归属该商家的活动在近 7 天内由本地规则自动落库且缺失开订与截单时刻（落入待核实，含此后已过期的同类记录）累计 >= 2 次。
 */
object IrregularSourceUpgradeEvaluator {

    fun evaluate(
        watchSources: List<WatchSource>,
        activities: List<GroupBuyActivity>,
        nowMillis: Long,
        aiConfigured: Boolean,
        dismissedSourceIds: Set<String> = emptySet(),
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
            if (count >= IRREGULAR_SOURCE_PENDING_THRESHOLD) {
                result[source.id] = IrregularSourceUpgradeHint(
                    source = source,
                    recentPendingCount = count,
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
