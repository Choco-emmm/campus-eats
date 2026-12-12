package com.campuseats.parser

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * OpenAI 兼容 `/chat/completions` 的 L2 客户端（ADR-0002）。
 *
 * - 仅在用户手动触发、且 BYOK 三项配齐时才经 [L2Transport] 发起请求；未配置直接失败，不构造请求；
 * - 外发文本已是 [Redactor] 脱敏后的纯文本，`imageUri` 为预留 Vision 扩展点，V1 不上传图片；
 * - 不在任何日志里打印 API Key 或原文。
 */
class OpenAiCompatibleL2Client(
    private val configProvider: suspend () -> ByokConfig,
    private val transport: L2Transport,
) : L2ParserClient {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val contentRegex = Regex("""\"content\"\s*:\s*\"((?:[^\"\\]|\\.)*)\"""")

    override suspend fun parse(input: ParseInput): Result<String> {
        val config = configProvider()
        if (!config.isConfigured) {
            return Result.failure(L2NotConfiguredException("尚未配置 BYOK L2 端点、模型名或 API Key"))
        }
        val endpoint = config.baseUrl.trimEnd('/') + "/chat/completions"
        val request = L2ChatRequest(
            endpoint = endpoint,
            apiKey = config.apiKey!!,
            model = config.modelName.trim(),
            systemPrompt = input.systemPrompt ?: SYSTEM_PROMPT,
            userText = input.text,
            imageDataUrl = input.imageUri,
            module = input.module,
            sourceLabel = input.sourceLabel,
            redacted = input.redacted,
            privateNotes = input.privateNotes,
        )
        return transport.postChatCompletion(request).mapCatching { body -> extractContent(body) }
    }

    private fun extractContent(body: String): String {
        runCatching {
            val response = json.decodeFromString(OpenAiResponse.serializer(), body)
            response.choices.firstOrNull()?.message?.content?.let { return it }
        }
        // 非标准网关 / 截断响应：退回到宽松正则取首个 content 字段。
        val match = contentRegex.find(body) ?: return body
        return unescape(match.groupValues[1])
    }

    private fun unescape(raw: String): String = raw
        .replace("\\n", "\n")
        .replace("\\\"", "\"")
        .replace("\\\\", "\\")

    @Serializable
    private data class OpenAiResponse(val choices: List<Choice> = emptyList())

    @Serializable
    private data class Choice(val message: Message? = null)

    @Serializable
    private data class Message(val content: String? = null)

    companion object {
        private val SYSTEM_PROMPT = """
            你是本地餐饮记录的离线辅助解析器。用户给你的是已经过本地脱敏的文本，可能来自外卖订单截屏或校园团餐群消息。
            只根据文本里出现的事实抽取字段，不要编造商家、金额或时间；不要复述任何手机号、订单号、住址。
            严格按下面的标签行输出，缺失的字段留空：
            商家：候选商家名
            时间：开团 / 取餐 / 截单时间表达式（可多行）
            实付：金额（元）
            优惠：用券或满减备注
            品名：多个品名用顿号分隔
            摘要：一句话活动或菜品摘要
        """.trimIndent()
    }
}
