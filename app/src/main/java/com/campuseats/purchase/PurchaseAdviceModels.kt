package com.campuseats.purchase

import com.campuseats.storage.ActivityCardState
import com.campuseats.storage.InflightOrderEntry
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.ReplenishmentEntry
import com.campuseats.storage.ZoneSpaceSummary

/**
 * 开团决策结论：推荐跟团 / 观望 / 跳过。
 */
enum class PurchaseVerdict(val displayName: String) {
    RECOMMEND("推荐跟团"),
    WATCH("观望"),
    SKIP("跳过"),
    ;

    companion object {
        fun fromRaw(raw: String?): PurchaseVerdict? = when (raw?.trim()?.uppercase()) {
            "RECOMMEND" -> RECOMMEND
            "WATCH" -> WATCH
            "SKIP" -> SKIP
            else -> null
        }
    }
}

/** 采购建议结果来源：大模型在线建议，或未配置 / 离线 / 解析异常时的本地确定性视图。 */
enum class AdviceSource {
    AI,
    LOCAL_FALLBACK,
}

/**
 * 一条线上团购开团决策：引用本地活动 ID，落地时联动对应开团活动的处置。
 * [cardState] 是建议生成那一刻的活动卡片状态快照；活动后续转正只刷新界面上的实时状态，
 * 不回写这条历史建议的快照。
 */
data class GroupBuyDecision(
    val activityId: String,
    val verdict: PurchaseVerdict,
    val reason: String,
    val suggestedItems: List<String>,
    val merchantId: String,
    val merchantName: String?,
    val activitySummary: String,
    val profile: MerchantProfile?,
    val cardState: ActivityCardState,
)

/**
 * 一条建议采购项：引用本地商家 ID，可选引用关注单品 ID；直达商家渠道入口。
 */
data class PurchaseSuggestion(
    val merchantId: String,
    val trackedItemId: String?,
    val reason: String,
    val targetPriceNote: String?,
    val merchantName: String?,
    val profile: MerchantProfile?,
)

/**
 * 库外灵感：只给品类 / 品名方向与理由；任何 URL、价格在客户端确定性清洗后丢弃，
 * 一律强制标注「库外灵感」。
 */
data class PurchaseInspiration(
    val label: String,
    val reason: String,
)

/**
 * 无 AI 降级本地面板：温区空间状态 + 在途团购排单 + 待补货 / 想买清单，
 * 与 AI 上下文共用同一份聚合口径。
 */
data class LocalAdvicePanel(
    val zones: List<ZoneSpaceSummary>,
    val inflightOrders: List<InflightOrderEntry>,
    val replenishment: List<ReplenishmentEntry>,
)

/**
 * 一次采购建议结果：顶部总览 + 开团决策 / 建议采购 / 库外灵感分区；
 * 本地降级时携带确定性面板数据，在线结果不挂本地面板。
 */
data class PurchaseAdviceResult(
    val summary: String?,
    val decisions: List<GroupBuyDecision>,
    val suggestions: List<PurchaseSuggestion>,
    val inspirations: List<PurchaseInspiration>,
    val source: AdviceSource,
    val fallbackNotice: String?,
    val generatedAtEpochMillis: Long,
    /** 生成本结果时对应的一次性当下需求；缓存按需求快照比对。 */
    val demandSnapshot: String?,
    val localPanel: LocalAdvicePanel?,
)
