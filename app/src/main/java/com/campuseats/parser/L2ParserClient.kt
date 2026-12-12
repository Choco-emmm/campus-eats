package com.campuseats.parser

/**
 * Outer test seam #2b (ADR-0002): optional BYOK OpenAI-compatible L2 parser seam.
 * Keeps `imageUri` reserved for future Vision expansion while V1 starts with redacted text.
 */
data class ParseInput(
    val text: String,
    val imageUri: String? = null,
    /** 场景专用系统提示；为空时使用客户端的通用标签行解析提示。 */
    val systemPrompt: String? = null,
    /** 功能模块维度，供审计日志与 Token 统计拆分。 */
    val module: AiModule = AiModule.MANUAL_TEXT,
    /** 本次外发的来源标识，可空。 */
    val sourceLabel: String? = null,
    /** 外发前是否已在本机脱敏；关闭开关直发原文时为 false。 */
    val redacted: Boolean = false,
    /** 不得外发的商家私人备注原文（ADR-0012），出口兜底剔除。 */
    val privateNotes: List<String> = emptyList(),
)

interface L2ParserClient {
    suspend fun parse(input: ParseInput): Result<String>
}
