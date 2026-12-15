package com.campuseats.ui.groupbuy

import com.campuseats.capture.feedsMerchantLearning
import com.campuseats.capture.toLearningSnapshot
import com.campuseats.core.AppContainer
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.LeadSlotSelection
import com.campuseats.storage.TimeSource
import kotlinx.coroutines.CancellationException

/**
 * 线索核实补全后的学习旁路：仅通知来源、且人工改写的时间来自 AI 草稿时记一条高权重样本。
 * 学习失败不阻断转化主流程；主动识图 / 截屏线索一律跳过。
 */
internal suspend fun recordLeadConversionLearning(
    container: AppContainer,
    lead: CaptureLead,
    activities: List<GroupBuyActivity>,
    selections: List<LeadSlotSelection>,
) {
    if (!lead.source.feedsMerchantLearning()) return
    activities.zip(selections.filter { it.createActivity }).forEach { (activity, selection) ->
        if (selection.manualTimes.isEmpty() || selection.timeSource != TimeSource.AI) return@forEach
        try {
            container.merchantLearningService.recordVerifyCompleted(
                merchantId = activity.merchantId,
                snapshot = activity.toLearningSnapshot().copy(timeSource = selection.timeSource.name),
                finalSummary = activity.summary,
                activityId = activity.id,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 旁路失败忽略：转化结果已落库，学习下次还有机会。
        }
    }
}