package com.campuseats.parser

import com.campuseats.core.Clock
import com.campuseats.storage.AiEgressAuditRepository
import com.campuseats.storage.AiTokenUsageRepository
import com.campuseats.storage.db.AiEgressOutcome
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 唯一外发出口的审计 + 用量装饰器（ADR-0015）：
 * - 私人备注兜底剔除（ADR-0012），且不得进入审计摘要；
 * - 每次外部模型调用写一条 7 天滚动审计记录（模块 / 来源 / 是否脱敏 / 摘要 / 判定结果 / Token）；
 * - 解析 `usage` 累计到本地 Token 统计；缺 `usage` 记 0，不影响主流程。
 */
class AuditedL2Transport(
    private val delegate: L2Transport,
    private val auditRepository: AiEgressAuditRepository,
    private val usageRepository: AiTokenUsageRepository,
    private val clock: Clock,
) : L2Transport {

    override suspend fun postChatCompletion(request: L2ChatRequest): Result<String> {
        val sanitizedUserText = PrivateNoteGuard.strip(request.userText, request.privateNotes)
        val sanitizedRequest = request.copy(userText = sanitizedUserText)

        val result = delegate.postChatCompletion(sanitizedRequest)
        val usage = UsageParser.parse(result.getOrNull())

        val outcome = if (result.isSuccess) AiEgressOutcome.SUCCESS else AiEgressOutcome.FAILURE
        val modelResult = result.fold(
            onSuccess = { body -> extractModelResult(body) },
            onFailure = { it.message?.take(MAX_PREVIEW_CHARS) },
        )
        val summary = summarize(sanitizedUserText, hasImage = sanitizedRequest.imageDataUrl != null)

        auditRepository.record(
            module = request.module,
            sourceLabel = request.sourceLabel,
            redacted = request.redacted,
            summary = summary,
            outcome = outcome,
            modelResult = modelResult,
            usage = usage,
        )
        usageRepository.record(request.module, usage)

        return result
    }

    private fun summarize(text: String, hasImage: Boolean): String? {
        val cleaned = text.trim()
        if (hasImage && cleaned.isEmpty()) return IMAGE_ONLY_PLACEHOLDER
        if (cleaned.isEmpty()) return null
        return cleaned.take(MAX_SUMMARY_CHARS)
    }

    private fun extractModelResult(body: String?): String? {
        if (body.isNullOrBlank()) return null
        val envelope = runCatching { json.decodeFromString<ResultEnvelope>(body) }.getOrNull()
        val content = envelope?.choices?.firstOrNull()?.message?.content
        return content?.take(MAX_PREVIEW_CHARS) ?: body.trim().take(MAX_PREVIEW_CHARS)
    }

    @Serializable
    private data class ResultEnvelope(val choices: List<Choice> = emptyList())

    @Serializable
    private data class Choice(val message: Message? = null)

    @Serializable
    private data class Message(val content: String? = null)

    private companion object {
        val json = Json { ignoreUnknownKeys = true; isLenient = true }
        const val MAX_SUMMARY_CHARS = 120
        const val MAX_PREVIEW_CHARS = 120
        const val IMAGE_ONLY_PLACEHOLDER = "[图片：多模态直传]"
    }
}
