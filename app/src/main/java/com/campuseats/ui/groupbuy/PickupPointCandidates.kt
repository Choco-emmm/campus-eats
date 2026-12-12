package com.campuseats.ui.groupbuy

import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.WatchSource

/**
 * 按归属商家解析活动可选取餐点：取该商家所有发团来源支持点的并集，
 * 再按常用点清单顺序展开。未选商家或该商家未配置支持点时返回空集合，
 * 由调用方展示空态配置引导。
 */
fun supportedPickupPointsFor(
    watchSources: List<WatchSource>,
    pickupPoints: List<PickupPoint>,
    merchantId: String?,
): List<PickupPoint> {
    if (merchantId.isNullOrBlank()) return emptyList()
    val supportedIds = watchSources
        .filter { it.merchantId == merchantId }
        .flatMap { it.pickupPointIds }
        .distinct()
    if (supportedIds.isEmpty()) return emptyList()
    val idSet = supportedIds.toSet()
    return pickupPoints.filter { it.id in idSet }
}

/**
 * 跟团订单实际可选的取餐点：来源支持点里只保留本场活动开放的集合。
 *
 * 活动没有声明可选集合（旧数据 / 自动捕获）时退回来源支持点，与订单仓储「集合为空即放宽」的判定一致；
 * 活动声明的点都被来源配置移除后返回空集合——宁可让用户看到空态引导，也不给出保存必被拒绝的候选。
 */
fun offeredPickupPointsFor(
    activity: GroupBuyActivity,
    supportedPoints: List<PickupPoint>,
): List<PickupPoint> {
    if (activity.offeredPickupPointIds.isEmpty()) return supportedPoints
    return supportedPoints.filter { it.id in activity.offeredPickupPointIds }
}

/** 一场活动定位到的发团来源，以及该来源上次选择的取餐点。 */
data class ActivityPickupMemory(
    val sourceId: String,
    val lastPickupPointId: String?,
)

/**
 * 定位一场活动的「上次选点」记忆属于哪个发团来源。
 *
 * 商家只有一个来源时直接用它的记忆；有多个来源时只按 [channelTexts]（活动关联入口名）
 * 与 [summary] 里出现的来源名匹配。定位不到或命中多个来源就返回 null：
 * 宁可不预填，也不把别的接龙群用过的点串到本场活动。
 */
fun activityPickupMemory(
    watchSources: List<WatchSource>,
    merchantId: String?,
    channelTexts: List<String>,
    summary: String?,
): ActivityPickupMemory? {
    if (merchantId.isNullOrBlank()) return null
    val sources = watchSources.filter { it.merchantId == merchantId }
    sources.singleOrNull()?.let { return it.toMemory() }
    if (sources.isEmpty()) return null
    val hints = (channelTexts + listOfNotNull(summary))
        .map { normalizeSourceKey(it) }
        .filter { it.isNotEmpty() }
    if (hints.isEmpty()) return null
    val matched = sources.filter { source ->
        val key = normalizeSourceKey(source.sourceName)
        key.isNotEmpty() && hints.any { it.contains(key) }
    }
    return matched.singleOrNull()?.toMemory()
}

private fun WatchSource.toMemory(): ActivityPickupMemory =
    ActivityPickupMemory(sourceId = id, lastPickupPointId = lastPickupPointId)

private fun normalizeSourceKey(raw: String): String =
    raw.trim().lowercase().replace(WHITESPACE_REGEX, "")

private val WHITESPACE_REGEX = Regex("\\s+")
