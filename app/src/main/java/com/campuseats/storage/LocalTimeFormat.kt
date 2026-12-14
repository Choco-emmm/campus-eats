package com.campuseats.storage

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 本地可读短时刻格式：跨日样本 / 活动差值都能看出开 / 截团节奏，避免长毫秒串外露。 */
private val LOCAL_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/**
 * 把 epoch 毫秒按给定时区格式化为本地可读「MM-dd HH:mm」；时刻为空时返回 null。
 * 学习样本摘要与活动差值对照共用同一口径，避免两处各写一遍格式化逻辑。
 */
fun formatLocalTimeShort(epochMillis: Long?, zoneId: ZoneId): String? = epochMillis?.let {
    LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zoneId).format(LOCAL_TIME_FORMAT)
}
