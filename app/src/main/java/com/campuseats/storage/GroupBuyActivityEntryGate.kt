package com.campuseats.storage

/**
 * 开团入口层的供给形态准入判定。
 *
 * 分层口径（2026-12-11 拍板）：
 * - **仓库是持久化边界，不是形态策略边界**：`GroupBuyRepository.upsert` 只校验数据完整性
 *   （商家存在、既有记录存在、字段归一化），不再拒绝某个供给形态的新建写入。
 *   日程建议、程序化补建、既有夹具都直接走仓储，硬拦在仓库会连带打断它们。
 * - **是否允许「从某个入口开团」由入口层各自判定**：手动开团（编辑器保存 / 线索转化）、
 *   采集晋升、来源「信号即开团」开关，三条路径在进入仓储前统一问本函数。
 *
 * 只允许 [SupplyMode.CAMPUS_GROUP_MEAL] 与 [SupplyMode.ONLINE_BAKERY]；
 * 常驻外卖与零售品牌只服务订单 / 囤货，不提供开团入口。
 */
sealed interface GroupBuyActivityEntry {
    data object Allowed : GroupBuyActivityEntry

    /** 入口层拒绝：`reason` 直接面向用户展示。 */
    data class Rejected(val reason: String) : GroupBuyActivityEntry
}

/** 该供给形态从开团入口进入时是否放行。 */
fun SupplyMode.groupBuyActivityEntry(): GroupBuyActivityEntry =
    if (supportsGroupBuyActivity) {
        GroupBuyActivityEntry.Allowed
    } else {
        GroupBuyActivityEntry.Rejected("${displayName}不支持开团活动，只能记订单 / 囤货")
    }

/** 入口层断言：被拒时抛 [IllegalArgumentException]，沿用既有调用方 `runCatching` 的提示链路。 */
fun SupplyMode.requireGroupBuyActivityEntry() {
    when (val gate = groupBuyActivityEntry()) {
        GroupBuyActivityEntry.Allowed -> Unit
        is GroupBuyActivityEntry.Rejected -> throw IllegalArgumentException(gate.reason)
    }
}
