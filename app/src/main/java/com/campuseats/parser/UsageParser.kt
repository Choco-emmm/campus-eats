package com.campuseats.parser

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 从 OpenAI 兼容响应体中解析 `usage` 块（ADR-0015）。响应体缺 `usage` 或字段缺失、
 * 甚至整体不可解析时，安全回落为 [TokenUsage.ZERO]，绝不因统计问题中断主流程。
 */
object UsageParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Serializable
    private data class UsageEnvelope(
        val usage: UsageBlock? = null,
    )

    @Serializable
    private data class UsageBlock(
        val prompt_tokens: Int? = null,
        val completion_tokens: Int? = null,
        val total_tokens: Int? = null,
    )

    fun parse(body: String?): TokenUsage {
        if (body.isNullOrBlank()) return TokenUsage.ZERO
        val envelope = runCatching { json.decodeFromString<UsageEnvelope>(body) }.getOrNull()
        val usage = envelope?.usage ?: return TokenUsage.ZERO
        return TokenUsage(
            promptTokens = usage.prompt_tokens ?: 0,
            completionTokens = usage.completion_tokens ?: 0,
            totalTokens = usage.total_tokens ?: 0,
        )
    }
}
