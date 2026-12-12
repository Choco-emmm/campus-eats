package com.campuseats.capture

import com.campuseats.storage.ActivitySnapshot
import com.campuseats.storage.GroupBuyActivity

/**
 * 落库样本接缝：捕获管线在活动成功落地后追加一行 ACTIVITY_LANDED 样本。
 *
 * 与通知入队 / 提醒队列解耦：端口只回传已落盘活动的结构化快照，
 * 样本入队、门控与提炼由 [MerchantLearningService] 负责。
 */
interface MerchantLearningSamplePort {
    suspend fun onActivityLanded(activity: GroupBuyActivity)
}

/** 活动领域模型 → 反馈样本 AI 快照（脱敏后的结构化事实，不含身份原文）。 */
fun GroupBuyActivity.toLearningSnapshot(): ActivitySnapshot = ActivitySnapshot(
    summary = summary,
    openAtEpochMillis = openAtEpochMillis,
    cutoffAtEpochMillis = cutoffAtEpochMillis,
    pickupAtEpochMillis = pickupAtEpochMillis,
    mealDateEpochDay = mealDateEpochDay?.toInt(),
    mealSlot = mealSlot?.displayName,
    pickupPointRaw = pickupPointRaw,
    tags = tags,
    timeSource = timeSource.name,
)
