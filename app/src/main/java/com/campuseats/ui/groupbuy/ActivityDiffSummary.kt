package com.campuseats.ui.groupbuy

import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft

/** 编辑保存时对比既有活动与草稿：是否存在可记录的字段改动。 */
internal fun activityChanged(original: GroupBuyActivity, draft: GroupBuyActivityDraft): Boolean =
    activityDiffLabels(original, draft).isNotEmpty()

/** 改动字段的中文标签摘要，供学习样本差值说明使用（如「截单时间、取餐点」）。 */
internal fun activityDiffSummary(original: GroupBuyActivity, draft: GroupBuyActivityDraft): String =
    activityDiffLabels(original, draft).joinToString("、")

private fun activityDiffLabels(
    original: GroupBuyActivity,
    draft: GroupBuyActivityDraft,
): List<String> = buildList {
    if (original.summary != draft.summary) add("摘要")
    if (original.openAtEpochMillis != draft.openAtEpochMillis) add("开团时间")
    if (original.cutoffAtEpochMillis != draft.cutoffAtEpochMillis) add("截单时间")
    if (original.pickupAtEpochMillis != draft.pickupAtEpochMillis) add("取餐时间")
    if (original.mealDateEpochDay != draft.mealDateEpochDay) add("用餐日")
    if (original.mealSlot != draft.mealSlot) add("餐段")
    if (original.pickupPointRaw != draft.pickupPointRaw) add("取餐点")
    if (original.tags != draft.tags) add("标签")
}
