package com.campuseats.purchase

import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.assignedOnly
import com.campuseats.storage.GroupBuyTimes
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.PantryItem
import com.campuseats.storage.PantrySpaceSnapshot
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.TemporaryStatus
import com.campuseats.storage.TrackedItem
import com.campuseats.storage.TrackedItemTag
import java.time.ZoneId

/** 交付给大模型的拼装结果：系统提示划定职责边界，用户正文按本地 ID 给出候选与现状。 */
data class AdviceAssembly(
    val systemPrompt: String,
    val userText: String,
)

/**
 * AI 采购建议上下文拼装器（纯 Kotlin、可注入、可单测）：
 * - 只纳入非避雷的零售品牌 / 线上团购商家与线上团购活动，严格排除常驻外卖与校园团餐；
 * - 饮食偏好只读，硬忌口、偏好、探索欲与生效中临时状态进入上下文，单餐参考预算不进入；
 * - 采购预算只来自本次输入的一次性需求文本，不读取画像预算、不落持久字段。
 */
class PurchaseContextBuilder {

    private val zoneId: ZoneId = ZoneId.systemDefault()

    fun build(
        context: AdviceContext,
        /** #237：由全局「允许将商家备注用于 AI 推荐与采购」控制；发团规律说明永不进入采购上下文。 */
        includeMerchantNotes: Boolean = true,
    ): AdviceAssembly {
        return AdviceAssembly(
            systemPrompt = systemPrompt(),
            userText = assembleUserText(context, includeMerchantNotes),
        )
    }

    private fun systemPrompt(): String = """
        你是「采购建议」助手，只处理零售品牌补货与线上团购跟团决策，不回答今天正餐吃什么。
        - 严格遵守用户的硬忌口与生效中的阶段性临时状态；在「探新店 / 试新品」与「稳妥复购」之间按用户探索欲平衡。
        - 本次一次性需求与可选预算只来自用户当次输入，不要套用长期画像里的单餐预算，不要虚构价格、链接或渠道入口。
        - 只引用下方给定的本地商家、活动、单品 ID；ID 不存在、已避雷或单品避雷的不要引用。
        - 某温区被标记为「无此空间」时，不要推荐需要存入该温区（冷藏 / 冷冻）保存的面包、生鲜或冻品；常温可存放的商品不受影响。
        - 输出固定 JSON：{"summary": "2–3 句采购总览", "groupBuyDecisions": [{"activityId": "", "verdict": "RECOMMEND|WATCH|SKIP", "reason": "", "suggestedItems": []}], "purchaseSuggestions": [{"merchantId": "", "trackedItemId": "", "reason": "", "targetPriceNote": ""}], "openInspirations": [{"label": "", "reason": ""}]}
        - openInspirations 只允许品类或品名方向，不要给任何链接、价格或具体渠道。
    """.trimIndent()

    private fun assembleUserText(context: AdviceContext, includeMerchantNotes: Boolean): String = buildString {
        appendLine("【本次当下需求】")
        appendLine(context.oneShotDemand?.takeIf { it.isNotBlank() } ?: "（未填写）")

        appendLine()
        appendLine("【饮食偏好（只读）】")
        val locked = context.profile.userLocked
        appendLine("硬忌口：${locked.hardTaboos.joinToString("、").ifEmpty { "无" }}")
        appendLine("偏好：${locked.lockedLikes.joinToString("、").ifEmpty { "无" }}")
        appendLine("探索欲：${locked.explorationLevel.displayName}")
        appendLine("生效中临时状态：${context.activeStatuses.joinToString("、") { it.label }.ifEmpty { "无" }}")

        val merchantName = context.eligibleMerchants.associate { it.merchant.id to it.merchant.name }
        val channelsByMerchant = context.eligibleMerchants.associate {
            it.merchant.id to it.channels
        }

        fun channelLabel(activity: GroupBuyActivity): String {
            val channels = channelsByMerchant[activity.merchantId].orEmpty()
            val entry = activity.channelEntryId
                ?.let { id -> channels.firstOrNull { it.id == id } }
                ?: channels.firstOrNull { it.isPreferred }
            return entry?.label ?: "渠道未绑定"
        }

        fun stateLabel(activity: GroupBuyActivity): String = when (
            activity.cardState(context.nowEpochMillis)
        ) {
            com.campuseats.storage.ActivityCardState.UPCOMING_PREVIEW -> "待开团预告"
            com.campuseats.storage.ActivityCardState.BOOKABLE -> "正在接单"
            com.campuseats.storage.ActivityCardState.JOINED -> "已跟团"
        }

        appendLine()
        appendLine("【候选商家（零售品牌 / 线上团购，非避雷）】")
        if (context.eligibleMerchants.isEmpty()) {
            appendLine("（无候选商家）")
        } else {
            val recordsByMerchant = context.records.assignedOnly().groupBy { it.merchantId!! }
            context.eligibleMerchants.forEach { profile ->
                val records = recordsByMerchant[profile.merchant.id].orEmpty()
                val good = records.count { it.sentiment == MealSentiment.GOOD }
                val bad = records.count { it.sentiment == MealSentiment.BAD }
                val liked = records.filter { it.sentiment == MealSentiment.GOOD }
                    .flatMap { it.itemNames }.distinct().joinToString("、")
                val noteSuffix = if (includeMerchantNotes) {
                    profile.merchant.notes?.trim()?.replace('\n', ' ')?.takeIf { it.isNotEmpty() }
                        ?.let { "｜备注：$it" } ?: ""
                } else {
                    ""
                }
                appendLine(
                    "- ID ${profile.merchant.id}｜${profile.merchant.name}｜印象 ${profile.merchant.stance.displayName}" +
                        "｜历史好评 $good 次、踩雷 $bad 次" +
                        (liked.ifEmpty { "" }.let { if (it.isNotEmpty()) "｜常点：$it" else "" }) +
                        noteSuffix,
                )
            }
        }

        appendLine()
        appendLine("【关注单品（想买 / 常回购；单品避雷不纳入）】")
        val tracked = context.trackedItems.filter { it.tag != TrackedItemTag.AVOID }
        if (tracked.isEmpty()) {
            appendLine("（无关注单品）")
        } else {
            tracked.forEach { item ->
                val stockCount = context.pantryItems.count {
                    it.merchantId == item.merchantId &&
                        it.itemName.trim() == item.itemName.trim() && !it.isDepleted
                }
                appendLine(
                    "- 单品 ID ${item.id}｜${item.itemName}｜所属商家 ${merchantName[item.merchantId] ?: item.merchantId}" +
                        "｜${item.tag.displayName}｜现货 $stockCount 份" +
                        (item.targetPriceNote?.let { "｜目标好价：$it" } ?: ""),
                )
            }
        }

        val previews = context.activities.filter { it.isUpcomingPreview(context.nowEpochMillis) }
        val bookable = context.activities.filterNot { it.isUpcomingPreview(context.nowEpochMillis) }

        appendLine()
        appendLine("【待开团线上团预告（已确认，开订时刻在未来）】")
        if (previews.isEmpty()) {
            appendLine("（无待开团预告）")
        } else {
            previews.forEach { activity ->
                appendLine(
                    "- 活动 ID ${activity.id}｜${merchantName[activity.merchantId] ?: activity.merchantId}" +
                        "｜${activity.summary.ifBlank { "无摘要" }}" +
                        "｜开订 ${GroupBuyTimes.instantText(activity.openAtEpochMillis, zoneId)}" +
                        "｜截单 ${GroupBuyTimes.instantText(activity.cutoffAtEpochMillis, zoneId)}" +
                        "｜渠道 ${channelLabel(activity)}｜关注 ${if (activity.followed) "是" else "否"}" +
                        "｜状态 ${stateLabel(activity)}",
                )
            }
        }

        appendLine()
        appendLine("【待处理线上团购活动】")
        if (bookable.isEmpty()) {
            appendLine("（无待处理线上团购活动）")
        } else {
            bookable.forEach { activity ->
                appendLine(
                    "- 活动 ID ${activity.id}｜${merchantName[activity.merchantId] ?: activity.merchantId}" +
                        "｜${activity.summary.ifBlank { "无摘要" }}" +
                        "｜渠道 ${channelLabel(activity)}｜当前处置 ${activity.disposition.displayName}" +
                        "｜状态 ${stateLabel(activity)}",
                )
            }
        }

        appendLine()
        appendLine("【当前现货囤货（含无商家私人来源）】")
        if (context.pantryItems.isEmpty()) {
            appendLine("（无现货）")
        } else {
            context.pantryItems.forEach { item ->
                val affiliation = item.merchantId?.let { merchantName[it] } ?: "私人来源"
                appendLine(
                    "- ${item.itemName}｜${affiliation}｜${item.quantity} ${item.unit}｜${item.storageType.displayName}",
                )
            }
        }

        appendLine()
        appendLine("【三温区空间与在途排单】")
        context.snapshot.zones.forEach { zone ->
            appendLine(
                "- ${zone.storageType.displayName}：现货 ${zone.currentItemCount} 份，" +
                    "饱和度 ${zone.effectiveStatus.displayName}" +
                    (zone.softItemCap?.let { "，上限 $it 份" } ?: "") +
                    (zone.capacityNote?.let { "，$it" } ?: ""),
            )
        }
        if (context.snapshot.inflightOrders.isEmpty()) {
            appendLine("- 在途：无尚未入库的线上团购订单")
        } else {
            context.snapshot.inflightOrders.forEach { order ->
                appendLine(
                    "- 在途 ${order.merchantName ?: order.merchantId}：${order.itemNames.joinToString("、")}" +
                        "（${order.totalItemCount} 份）" +
                        (order.shipLabel?.let { "｜$it" } ?: ""),
                )
            }
        }

        if (context.excludedCandidates.isNotEmpty()) {
            appendLine()
            appendLine("【已因无对应空间剔除的候选】")
            context.excludedCandidates.forEach { excluded ->
                appendLine("- ${excluded.label}：${excluded.reason}")
            }
        }
    }
}

/**
 * 服务层采集到的只读上下文快照；拼装与确定性校验都面向它编程，测试可直接构造。
 */
data class AdviceContext(
    val eligibleMerchants: List<MerchantProfile>,
    val trackedItems: List<TrackedItem>,
    val activities: List<GroupBuyActivity>,
    val pantryItems: List<PantryItem>,
    val snapshot: PantrySpaceSnapshot,
    val profile: TasteProfile,
    val activeStatuses: List<TemporaryStatus>,
    val records: List<MealRecord>,
    val oneShotDemand: String?,
    /** 采集上下文时的注入时钟时刻，用于判定预告 / 可订状态；不读取本机墙钟。 */
    val nowEpochMillis: Long = 0L,
    /** 因温区「无此空间」被确定性剔除的候选记录，保留剔除原因供测试与界面说明。 */
    val excludedCandidates: List<FilteredCandidate> = emptyList(),
)
