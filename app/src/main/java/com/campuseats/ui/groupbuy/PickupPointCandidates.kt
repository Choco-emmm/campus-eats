package com.campuseats.ui.groupbuy

import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.Merchant
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.WatchSource

/**
 * 按归属商家解析活动可选取餐点：
 * - 若商家已绑定发团来源，逐个取「本群覆盖点，未单独指定时继承商家默认常用取餐点」并求并集；
 * - 若商家暂无任何发团来源，退回商家默认常用取餐点；
 * - 最终按常用点清单顺序展开。未选商家或均未配置时返回空集合，由调用方展示空态配置引导。
 */
fun supportedPickupPointsFor(
    watchSources: List<WatchSource>,
    pickupPoints: List<PickupPoint>,
    merchantId: String?,
    merchantDefaultPointIds: List<String> = emptyList(),
): List<PickupPoint> {
    if (merchantId.isNullOrBlank()) return emptyList()
    val merchantSources = watchSources.filter { it.merchantId == merchantId }
    val supportedIds = if (merchantSources.isEmpty()) {
        merchantDefaultPointIds.distinct()
    } else {
        merchantSources
            .flatMap { source -> source.pickupPointIds.ifEmpty { merchantDefaultPointIds } }
            .distinct()
    }
    if (supportedIds.isEmpty()) return emptyList()
    val idSet = supportedIds.toSet()
    return pickupPoints.filter { it.id in idSet }
}

/** 便捷重载：直接读取归属 [Merchant.defaultPickupPointIds] 作为未绑来源 / 未单独指定时的默认回退。 */
fun supportedPickupPointsFor(
    watchSources: List<WatchSource>,
    pickupPoints: List<PickupPoint>,
    merchantId: String?,
    merchant: Merchant?,
): List<PickupPoint> = supportedPickupPointsFor(
    watchSources = watchSources,
    pickupPoints = pickupPoints,
    merchantId = merchantId,
    merchantDefaultPointIds = merchant?.takeIf { it.id == merchantId }?.defaultPickupPointIds.orEmpty(),
)

/** 便捷重载：从商家列表中按 [merchantId] 查找默认常用取餐点作为回退。 */
@JvmName("supportedPickupPointsForMerchants")
fun supportedPickupPointsFor(
    watchSources: List<WatchSource>,
    pickupPoints: List<PickupPoint>,
    merchantId: String?,
    merchants: List<Merchant>,
): List<PickupPoint> = supportedPickupPointsFor(
    watchSources = watchSources,
    pickupPoints = pickupPoints,
    merchantId = merchantId,
    merchant = merchants.firstOrNull { it.id == merchantId },
)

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
