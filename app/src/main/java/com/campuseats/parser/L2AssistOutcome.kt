package com.campuseats.parser

/**
 * 一次手动 L2 辅助解析的结果：待确认草稿 + 已脱敏的外发预览文本。
 *
 * 草稿只回填确认表单，绝不绕过人工确认静默写库；L2 失败 / 半截字段时由上层保留可编辑表单。
 */
data class L2AssistOutcome(
    val draft: L2Draft,
    val redactedPreview: String,
    val redactedFieldCount: Int,
)
