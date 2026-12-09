package com.campuseats.storage

/**
 * AI 采购建议自动生成的出厂默认时刻。偏好仓库与备份 DTO 共用这一份常量，
 * 避免默认 20:00 在多处字面量重复、后续改时刻时漏改。
 */
const val DEFAULT_ADVICE_DAILY_HOUR = 20
const val DEFAULT_ADVICE_DAILY_MINUTE = 0
