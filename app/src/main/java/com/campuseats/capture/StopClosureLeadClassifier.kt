package com.campuseats.capture

import com.campuseats.parser.CountdownCutoffDetector
import com.campuseats.parser.FutureCutoffDetector
import com.campuseats.parser.GroupBuyKeywords
import com.campuseats.parser.LocalKeywordCategory
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.LeadSlot
import com.campuseats.storage.MealIdentity
import java.time.ZoneId

/**
 * 展示层停接线索分类：停接触发依据与候选场次不新增 Room 列，
 * 由捕获时落库的命中词类别（#215 字段）与既有线索字段推导；口径与编排层
 * `GroupBuyCaptureService.evaluateStopClosure` 对齐：
 * 倒计时仍在接单不算明确停接；未绑定来源 / 场次身份残缺 / 多场并存 / 无可关闭活动只落待核实线索。
 */
object StopClosureLeadClassifier {

    /**
     * 命中停接词且不是截单倒计时；同时出现开团动作词时按开团线索处理，
     * 避免把「11:00 开团，11:40 截单」这类带截单时刻的开团消息误判为停接线索。
     */
    fun isStopClosureLead(lead: CaptureLead): Boolean = hitStopKeyword(lead) != null

    /**
     * 命中的停接词：优先采信捕获时落库的 `hitKeyword`（类别为停接，含本群专属停接短语）；
     * 旧数据 / 手工线索无类别字段时回退内置词表正文扫描。倒计时 / 开团动作词正文与未命中返回 null。
     */
    fun hitStopKeyword(lead: CaptureLead): String? {
        val text = lead.rawText ?: return null
        if (CountdownCutoffDetector.minutes(text) != null) return null
        // 未来截单预告仍在接单：与编排层同一套判定，不渲染成停接线索。
        if (FutureCutoffDetector.hasCutoffMoment(text)) return null
        if (GroupBuyKeywords.hasOpenAction(text)) return null
        return when {
            lead.hitCategory == LocalKeywordCategory.STOP.name -> lead.hitKeyword
            else -> GroupBuyKeywords.firstStopActionHit(text)
        }
    }

    /**
     * 由既有线索字段与候选活动推导待确认原因；编排层 `reasonCode` 不落库，展示层按同口径回显提示。
     */
    fun locatability(lead: CaptureLead, candidates: List<GroupBuyActivity>): StopClosureLocatability = when {
        lead.merchantId == null -> StopClosureLocatability.SOURCE_NOT_BOUND
        lead.slots.isEmpty() -> StopClosureLocatability.NO_SLOT_IDENTITY
        lead.slots.first().mealSlot == null -> StopClosureLocatability.DATE_ONLY_NO_MEAL_SLOT
        candidates.isEmpty() -> StopClosureLocatability.NO_MATCHING_ACTIVITY
        candidates.size > 1 -> StopClosureLocatability.MULTIPLE_MATCHING_ACTIVITIES
        else -> StopClosureLocatability.NO_MATCHING_ACTIVITY
    }

    /** 与线索场次同作用域、可作为停接候选的未结束活动（已停接 / 已跟团 / 已跳过不参与）。 */
    fun candidates(
        lead: CaptureLead,
        activities: List<GroupBuyActivity>,
        zoneId: ZoneId,
    ): List<GroupBuyActivity> {
        val slot = lead.slots.firstOrNull()
        return activities.filter { activity ->
            activity.merchantId == lead.merchantId &&
                activity.acceptsReminders &&
                scopeMatches(activity, slot, zoneId)
        }
    }

    private fun scopeMatches(activity: GroupBuyActivity, slot: LeadSlot?, zoneId: ZoneId): Boolean {
        if (slot == null) return true
        // 线上团购不按用餐日 / 餐段归场，只比对商家与接龙标识。
        if (activity.activityMode != GroupBuyActivityMode.CAMPUS_GROUP_MEAL) return true
        val activityDate = activity.mealDateEpochDay
            ?: MealIdentity.mealDateEpochDay(
                activity.openAtEpochMillis, activity.cutoffAtEpochMillis, activity.pickupAtEpochMillis, zoneId,
            )
        if (activityDate != null && activityDate != slot.dateEpochDay) return false
        val activitySlot = activity.mealSlot
            ?: MealIdentity.mealSlot(
                activity.openAtEpochMillis, activity.cutoffAtEpochMillis, activity.pickupAtEpochMillis, zoneId,
            )
        if (slot.mealSlot != null && activitySlot != null && activitySlot != slot.mealSlot) return false
        return true
    }
}
