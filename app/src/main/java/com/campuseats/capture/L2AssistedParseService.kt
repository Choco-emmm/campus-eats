package com.campuseats.capture

import com.campuseats.core.Clock
import com.campuseats.parser.AiModule
import com.campuseats.parser.ByokConfig
import com.campuseats.parser.L2AssistOutcome
import com.campuseats.parser.L2NotConfiguredException
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.L2ResultParser
import com.campuseats.parser.ParseInput
import com.campuseats.parser.Redactor
import com.campuseats.parser.RedactionResult
import com.campuseats.parser.SecretStore
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.flow.first

/**
 * L2 手动兜底解析编排。
 *
 * 职责边界：
 * - [redactPreview] 纯本地脱敏，不碰网络，供界面在发送前展开预览；
 * - [assist] 只在用户手动点击后调用：先校验 BYOK 配置（未配齐直接失败，不构造任何请求），
 *   再本地脱敏，最后经 [L2ParserClient] 发请求；返回的文本整理成 [L2AssistOutcome] 待确认草稿；
 * - L2 失败或只返回半截字段时，本服务不落库，由上层回退到可编辑表单。
 */
class L2AssistedParseService(
    private val preferences: UserPreferencesRepository,
    private val secretStore: SecretStore,
    private val l2Client: L2ParserClient,
    private val clock: Clock,
) {

    suspend fun currentConfig(): ByokConfig {
        val prefs = preferences.observePreferences().first()
        return ByokConfig(
            baseUrl = prefs.l2BaseUrl.trim(),
            modelName = prefs.l2ModelName.trim(),
            apiKey = secretStore.read(),
        )
    }

    /** 纯本地脱敏预览：不发请求、不读远端配置。 */
    fun redactPreview(text: String): RedactionResult = Redactor.redact(text)

    suspend fun assist(rawText: String, imageUri: String? = null): Result<L2AssistOutcome> {
        val config = currentConfig()
        if (!config.isConfigured) {
            return Result.failure(
                L2NotConfiguredException("尚未配置 BYOK L2 端点、模型名或 API Key"),
            )
        }
        val prefs = preferences.observePreferences().first()
        // 脱敏必须发生在构造请求之前：进入 [L2ParserClient] 的文本已不含原文敏感字段；
        // 开关关闭时直发原文，由用户自行承担隐私边界。
        val redaction = if (prefs.aiRedactBeforeSend) Redactor.redact(rawText) else null
        val outboundText = redaction?.redactedText ?: rawText
        val result = l2Client.parse(
            ParseInput(
                outboundText,
                imageUri,
                module = AiModule.MANUAL_TEXT,
                redacted = prefs.aiRedactBeforeSend,
            ),
        )
        return result.mapCatching { content ->
            L2AssistOutcome(
                draft = L2ResultParser.parse(content, clock),
                redactedPreview = redaction?.redactedText ?: rawText,
                redactedFieldCount = redaction?.replacedCount ?: 0,
            )
        }
    }
}
