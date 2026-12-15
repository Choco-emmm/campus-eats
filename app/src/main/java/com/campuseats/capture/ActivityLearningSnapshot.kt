package com.campuseats.capture

import com.campuseats.storage.ActivitySnapshot
import com.campuseats.storage.GroupBuyActivity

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
