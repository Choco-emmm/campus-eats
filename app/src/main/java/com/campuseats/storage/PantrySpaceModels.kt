package com.campuseats.storage

/**
 * 三温区手动饱和度：用户对该空间的定性标记。
 * 手动标记优先于按件数与上限推导；未设置表示用户尚未配置，不打扰。
 */
enum class PantrySpaceStatus(val displayName: String) {
    UNSET("未设置"),
    UNAVAILABLE("无此空间"),
    PLENTY("充裕"),
    GETTING_FULL("较满"),
    FULL("已满"),
}

/** 单个温区的空间配置：状态 + 可选件数上限 + 可选一句话容积备注，逐温区持久化。 */
data class PantrySpaceConfig(
    val status: PantrySpaceStatus = PantrySpaceStatus.UNSET,
    val softItemCap: Int? = null,
    val capacityNote: String? = null,
)

/** 单个温区的实时空间摘要：现货件数、手动状态、件数上限对比与有效饱和度。 */
data class ZoneSpaceSummary(
    val storageType: PantryStorageType,
    /** 当前未耗尽囤货条目件数之和。 */
    val currentItemCount: Int,
    val manualStatus: PantrySpaceStatus,
    val softItemCap: Int?,
    val capacityNote: String?,
    /** 手动状态优先；未手动标记时按件数 / 上限推导得出的有效饱和度。 */
    val effectiveStatus: PantrySpaceStatus,
    /** 按件数上限剩余的额度；未设置上限时为 null。 */
    val remainingAgainstCap: Int?,
)

/** 一笔「已下单、尚未一键入库」的线上团购跟团订单在途排单。 */
data class InflightOrderEntry(
    val activityId: String,
    val orderId: String,
    val merchantId: String,
    val merchantName: String?,
    val itemNames: List<String>,
    val totalItemCount: Int,
    /** 预计发货 / 收货与承运等履约信息一句话；无可展示信息时为 null。 */
    val shipLabel: String?,
)

/**
 * 空间与在途排单聚合结果：同一份输出既渲染囤货页本地面板，也作为
 * AI 采购建议上下文底座，保证降级视图与 AI 视图口径一致。
 */
data class PantrySpaceSnapshot(
    val zones: List<ZoneSpaceSummary>,
    val inflightOrders: List<InflightOrderEntry>,
) {
    /** 全部在途跟团订单的件数压力合计。 */
    val inflightItemCount: Int get() = inflightOrders.sumOf { it.totalItemCount }
}
