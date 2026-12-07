package com.campuseats.parser

/**
 * Outer test seam #2b (ADR-0002 / Spec #10): optional BYOK OpenAI-compatible L2 parser seam.
 * Keeps `imageUri` reserved for future Vision expansion while V1 starts with redacted text.
 */
data class ParseInput(
    val text: String,
    val imageUri: String? = null,
)

interface L2ParserClient {
    suspend fun parse(input: ParseInput): Result<String>
}
