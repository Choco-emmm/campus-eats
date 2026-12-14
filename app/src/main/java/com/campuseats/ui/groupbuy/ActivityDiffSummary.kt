package com.campuseats.ui.groupbuy

import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 编辑保存时对比既有活动与草稿：是否存在可记录的字段改动。 */
internal fun activityChanged(original: GroupBuyActivity, draft: GroupBuyActivityDraft): Boolean =
    activityDiffEntries(original, draft).isNotEmpty()

/**
 * 改动字段的「改前值 → 改后值」对照摘要，供学习样本差值说明使用。
 * 时刻与用餐日均格式化为本地可读短日期；空值记为「未填」，避免长毫秒串进入外发样本。
 */
internal fun activityDiffSummary(
    original: GroupBuyActivity,
    draft: GroupBuyActivityDraft,
    zoneId: ZoneId,
): String = activityDiffEntries(original, draft, zoneId).joinToString("；")

private fun activityDiffEntries(
    original: GroupBuyActivity,
    draft: GroupBuyActivityDraft,
    zoneId: ZoneId = ZoneId.systemDefault(),
): List<String> = buildList {
    if (original.summary != draft.summary) {
        add(entry("摘要", original.summary, draft.summary))
    }
    if (original.openAtEpochMillis != draft.openAtEpochMillis) {
        add(entry("开团时间", formatTime(original.openAtEpochMillis, zoneId), formatTime(draft.openAtEpochMillis, zoneId)))
    }
    if (original.cutoffAtEpochMillis != draft.cutoffAtEpochMillis) {
        add(entry("截单时间", formatTime(original.cutoffAtEpochMillis, zoneId), formatTime(draft.cutoffAtEpochMillis, zoneId)))
    }
    if (original.pickupAtEpochMillis != draft.pickupAtEpochMillis) {
        add(entry("取餐时间", formatTime(original.pickupAtEpochMillis, zoneId), formatTime(draft.pickupAtEpochMillis, zoneId)))
    }
    if (original.mealDateEpochDay != draft.mealDateEpochDay) {
        add(entry("用餐日", formatDate(original.mealDateEpochDay), formatDate(draft.mealDateEpochDay)))
    }
    if (original.mealSlot != draft.mealSlot) {
        add(entry("餐段", original.mealSlot?.displayName, draft.mealSlot?.displayName))
    }
    if (original.pickupPointRaw != draft.pickupPointRaw) {
        add(entry("取餐点", original.pickupPointRaw, draft.pickupPointRaw))
    }
    if (original.tags != draft.tags) {
        add(entry("标签", original.tags.joinToString("、"), draft.tags.joinToString("、")))
    }
}

private fun entry(label: String, before: String?, after: String?): String {
    val beforeText = before?.takeIf { it.isNotBlank() } ?: "未填"
    val afterText = after?.takeIf { it.isNotBlank() } ?: "未填"
    return "$label：$beforeText → $afterText"
}

private fun formatTime(epochMillis: Long?, zoneId: ZoneId): String? = epochMillis?.let {
    java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it), zoneId)
        .format(LOCAL_TIME_FORMAT)
}

private fun formatDate(epochDay: Long?): String? = epochDay?.let {
    LocalDate.ofEpochDay(it).format(LOCAL_DATE_FORMAT)
}

private val LOCAL_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val LOCAL_DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")
