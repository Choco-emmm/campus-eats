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
)

interface L2ParserClient {
    suspend fun parse(input: ParseInput): Result<String>
}
