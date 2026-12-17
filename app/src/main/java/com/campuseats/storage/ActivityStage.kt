package com.campuseats.storage

import com.campuseats.core.DAY_MILLIS
import java.time.LocalDate
import java.time.ZoneId

/**
 * 活动阶段：由活动字段与当前时间实时派生，不落库、不新增持久化状态。
 *
 * 取值覆盖待开订、可订中、已截单、已结束、待核实五种结果；时间维度不做「今天 / 明天 / 本周」档位，
 * 「还能不能订」只看截单时刻是否到达，与用餐日无关。
 */
enum class ActivityStage(val displayName: String) {
    UPCOMING("待开订"),
    BOOKABLE("可订中"),
    CUTOFF("已截单"),
    ENDED("已结束"),
    PENDING_VERIFICATION("待核实"),
}

/**
 * 阶段派生与归档规则的纯函数：输入活动（及其跟团订单），输出阶段 / 列表归属，不在界面层算命。
 */
object ActivityStageRules {

    /** 校园团餐截单超过该天数且没有未完成订单时沉入历史分区。 */
    const val ARCHIVE_CUTOFF_DAYS = 7L

    /**
     * 阶段派生优先级（从上往下第一条命中即生效）：
     * 1. [GroupBuyActivity.isClosed] → 已结束
     * 2. 取餐时刻存在且已过 → 已结束
     * 3. 截单时刻存在且已过 → 已截单
     * 4. 预订状态为 CLOSED 且截单时刻为空 → 已截单
     * 5. 开订时刻存在且未到 → 待开订
     * 6. 开订时刻已到 且（截单时刻为空或未过）→ 可订中
     * 7. 仅有截单时刻且未过（取餐时刻为空或预订状态为 ACCEPTING）→ 可订中
     * 8. 三个时间都为空 且预订状态为 UNKNOWN → 待核实
     *
     * 其余时间信息不足以判定可订的情形一律归为待核实，缺失时间字段不会形成永远可订的僵尸活动。
     */
    fun derive(
        activity: GroupBuyActivity,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ActivityStage {
        if (activity.isClosed) return ActivityStage.ENDED
        activity.pickupAtEpochMillis?.let { if (it <= nowMillis) return ActivityStage.ENDED }
        activity.cutoffAtEpochMillis?.let { if (it <= nowMillis) return ActivityStage.CUTOFF }
        if (activity.bookingState == BookingState.CLOSED && activity.cutoffAtEpochMillis == null) {
            return ActivityStage.CUTOFF
        }
        // #259：校园团餐缺失截单与取餐时刻时，过用餐日次日 00:00（或无用餐日满 24h）自动沉入已结束；
        // 线上团购等待周期长，不受此限。
        if (activity.activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL &&
            activity.cutoffAtEpochMillis == null &&
            activity.pickupAtEpochMillis == null
        ) {
            val expired = activity.mealDateEpochDay?.let { mealDay ->
                val nextDayStart = LocalDate.ofEpochDay(mealDay + 1)
                    .atStartOfDay(zone)
                    .toInstant()
                    .toEpochMilli()
                nowMillis >= nextDayStart
            } ?: (nowMillis - activity.createdAtEpochMillis >= DAY_MILLIS)
            if (expired) return ActivityStage.ENDED
        }
        activity.openAtEpochMillis?.let { if (it > nowMillis) return ActivityStage.UPCOMING }

        val openReached = activity.openAtEpochMillis != null && activity.openAtEpochMillis <= nowMillis
        val cutoffPending = activity.cutoffAtEpochMillis == null || activity.cutoffAtEpochMillis > nowMillis
        if (openReached && cutoffPending) return ActivityStage.BOOKABLE

        val onlyCutoff = activity.openAtEpochMillis == null &&
            (activity.pickupAtEpochMillis == null || activity.bookingState == BookingState.ACCEPTING) &&
            activity.cutoffAtEpochMillis != null &&
            activity.cutoffAtEpochMillis > nowMillis
        if (onlyCutoff) return ActivityStage.BOOKABLE

        val allTimesEmpty = activity.openAtEpochMillis == null &&
            activity.cutoffAtEpochMillis == null &&
            activity.pickupAtEpochMillis == null
        if (allTimesEmpty && activity.bookingState == BookingState.UNKNOWN) {
            return ActivityStage.PENDING_VERIFICATION
        }
        return ActivityStage.PENDING_VERIFICATION
    }

    /**
     * 自动归档（沉入历史分区）规则：
     * - 校园团餐：截单超过 [ARCHIVE_CUTOFF_DAYS] 天，且没有未完成订单；
     * - 线上团购：等待期可能长达数月，永不自动归档。
     *
     * 归档只是列表归属变化，不改变活动自身的处置状态与提醒语义。
     *
     * @param orders 归属该活动的跟团订单；[importedOrderIds] 为已完成（已入库 / 已核销）的订单 id。
     */
    fun isAutoArchived(
        activity: GroupBuyActivity,
        orders: List<GroupBuyOrder>,
        importedOrderIds: Set<String>,
        nowMillis: Long,
    ): Boolean {
        if (activity.activityMode != GroupBuyActivityMode.CAMPUS_GROUP_MEAL) return false
        val cutoff = activity.cutoffAtEpochMillis ?: return false
        if (cutoff > nowMillis - ARCHIVE_CUTOFF_DAYS * DAY_MILLIS) return false
        return orders.none { it.id !in importedOrderIds }
    }

    /**
     * 还没有收货时刻时，已截单活动和未结团的线上已跟团活动均可确认收货。
     */
    fun shouldShowReceiptConfirm(
        activity: GroupBuyActivity,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean =
        activity.pickupAtEpochMillis == null && !activity.isClosed &&
            (derive(activity, nowMillis, zone) == ActivityStage.CUTOFF ||
                (activity.activityMode == GroupBuyActivityMode.ONLINE_GROUP_BUY &&
                    activity.disposition == GroupBuyDisposition.JOINED))

    /**
     * 未跟团（包括仅关注）截单即进历史。保留已跟团与旧版未完成订单的处理入口。
     */
    fun isInHistory(
        activity: GroupBuyActivity,
        orders: List<GroupBuyOrder>,
        importedOrderIds: Set<String>,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        val stage = derive(activity, nowMillis, zone)
        if (stage == ActivityStage.CUTOFF) {
            return activity.disposition != GroupBuyDisposition.JOINED &&
                orders.none { it.id !in importedOrderIds }
        }
        return stage == ActivityStage.ENDED ||
            isAutoArchived(activity, orders, importedOrderIds, nowMillis)
    }
}

/** 开团列表视图分区：可订中 / 待核实 / 全部 / 历史；默认只看可订中。 */
enum class ActivityListSegment(val displayName: String) {
    BOOKABLE("可订中"),
    PENDING_VERIFICATION("待核实"),
    ALL("全部"),
    HISTORY("历史"),
}

/** 列表分区结果：可订中 / 待核实 / 全部（未归档，含待核实）/ 历史。 */
data class ActivityListBucket(
    val bookable: List<GroupBuyActivity>,
    val pending: List<GroupBuyActivity>,
    val all: List<GroupBuyActivity>,
    val history: List<GroupBuyActivity>,
)

/**
 * 活动列表分区聚合：纯 Kotlin 组合，仓库层取数后在这里切分，Compose 只负责连线。
 */
object ActivityListAssembler {

    fun partition(
        activities: List<GroupBuyActivity>,
        ordersByActivity: Map<String, List<GroupBuyOrder>>,
        importedOrderIds: Set<String>,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ActivityListBucket {
        val history = mutableListOf<GroupBuyActivity>()
        val active = mutableListOf<GroupBuyActivity>()
        activities.forEach { activity ->
            val orders = ordersByActivity[activity.id].orEmpty()
            if (ActivityStageRules.isInHistory(activity, orders, importedOrderIds, nowMillis, zone)) {
                history += activity
            } else {
                active += activity
            }
        }
        val bookable = active
            .filter { ActivityStageRules.derive(it, nowMillis, zone) == ActivityStage.BOOKABLE }
            .sortedWith(
                compareBy(
                    { it.cutoffAtEpochMillis ?: Long.MAX_VALUE },
                    { it.openAtEpochMillis ?: Long.MAX_VALUE },
                    { it.pickupAtEpochMillis ?: Long.MAX_VALUE },
                ),
            )
        // 待核实与可订中互斥；「全部」保留全部未归档活动（含待核实）。
        val pending = active
            .filter { ActivityStageRules.derive(it, nowMillis, zone) == ActivityStage.PENDING_VERIFICATION }
        return ActivityListBucket(bookable = bookable, pending = pending, all = active, history = history)
    }
}

/** 商家详情「正在开的团」区块准入：仍有在途跟团订单，或未归档，且阶段属于可订中 / 临近截单 / 待开订 / 待核实。 */
object MerchantActiveActivitySummary {
    private val visibleStages = setOf(
        ActivityStage.BOOKABLE,
        ActivityStage.CUTOFF,
        ActivityStage.UPCOMING,
        ActivityStage.PENDING_VERIFICATION,
    )

    fun isVisible(
        activity: GroupBuyActivity,
        orders: List<GroupBuyOrder>,
        importedOrderIds: Set<String>,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (activity.activityMode == GroupBuyActivityMode.ONLINE_GROUP_BUY &&
            activity.disposition == GroupBuyDisposition.JOINED &&
            orders.any { it.activityId == activity.id && it.id !in importedOrderIds }
        ) return true
        if (ActivityStageRules.isInHistory(activity, orders, importedOrderIds, nowMillis, zone)) return false
        return ActivityStageRules.derive(activity, nowMillis, zone) in visibleStages
    }
}
