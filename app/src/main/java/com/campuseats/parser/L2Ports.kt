package com.campuseats.parser

/**
 * BYOK L2 配置（ADR-0002）：端点 URL 与模型名存 DataStore 非敏感偏好；
 * API Key 只经 [SecretStore] 进本机 Keystore，绝不入 Room、不入备份 JSON、不打日志。
 */
data class ByokConfig(
    val baseUrl: String,
    val modelName: String,
    val apiKey: String?,
) {
    val isConfigured: Boolean
        get() = baseUrl.isNotBlank() && modelName.isNotBlank() && !apiKey.isNullOrBlank()
}

/**
 * 密钥薄端口。JVM 测试注入内存实现；真机实现用 AndroidKeyStore 派生 AES/GCM 密钥，
 * 密文落私有 preferences，明文 Key 不落 DataStore、不落 Room。
 */
interface SecretStore {
    fun read(): String?
    fun write(value: String)
    fun clear()
}

/** L2 聊天补全请求：[L2ChatRequest.userText] 已经过本地脱敏，不含原文敏感字段。 */
data class L2ChatRequest(
    val endpoint: String,
    val apiKey: String,
    val model: String,
    val systemPrompt: String,
    val userText: String,
    /** 多模态直传图片 data URL；仅在用户开启开关并手动触发识图时非空。 */
    val imageDataUrl: String? = null,
    /** 功能模块维度，供审计日志与 Token 统计拆分。 */
    val module: AiModule = AiModule.MANUAL_TEXT,
    /** 本次外发的来源标识（如发团来源名、导入场景），可空。 */
    val sourceLabel: String? = null,
    /** 外发前是否已在本机脱敏；关闭开关直发原文时为 false。 */
    val redacted: Boolean = false,
    /** 不得外发的商家私人备注原文（ADR-0012），出口兜底剔除并排除出审计摘要。 */
    val privateNotes: List<String> = emptyList(),
)

/** 外网调用薄端口：测试注入 Fake 断言 URL / 模型 / 调用计数；真机实现用 HttpURLConnection。 */
interface L2Transport {
    suspend fun postChatCompletion(request: L2ChatRequest): Result<String>
}

/** 用户尚未在设置页配齐 BYOK 时抛出；界面引导前往配置，全程不发外网请求。 */
class L2NotConfiguredException(message: String) : RuntimeException(message)

/**
 * 外网调用返回非 2xx 时抛出：携带 HTTP 状态码供上层分类失败原因。
 * 文案只允许带状态码与响应片段，绝不包含请求方 API Key。
 */
class L2HttpException(
    val httpStatus: Int,
    message: String,
) : RuntimeException(message)
