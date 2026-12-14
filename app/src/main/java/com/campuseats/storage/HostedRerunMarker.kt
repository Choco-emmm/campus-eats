package com.campuseats.storage

import kotlinx.serialization.Serializable

/**
 * AI 托管瞬断降级后暂存的单场重跑上下文（DataStore，不落 Room）：
 * 记录被本地规则安全兜底的活动、其来源与精简原文，供活动详情页一键重跑 AI 解析。
 */
@Serializable
data class HostedRerunMarker(
    val activityId: String,
    val sourceKey: String,
    val sourceName: String?,
    val rawBatchText: String,
    val capturedAtEpochMillis: Long,
)
