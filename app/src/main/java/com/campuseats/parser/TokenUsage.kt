package com.campuseats.parser

/** 单次外部模型调用的 Token 消耗；缺字段时记 0，不影响主流程。 */
data class TokenUsage(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
) {
    companion object {
        val ZERO = TokenUsage(0, 0, 0)
    }
}
