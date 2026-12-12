package com.campuseats.parser

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class UsageParserTest {

    @Test
    fun parse_readsPromptCompletionAndTotalTokens() {
        val body = """{"choices":[],"usage":{"prompt_tokens":12,"completion_tokens":8,"total_tokens":20}}"""

        val usage = UsageParser.parse(body)

        assertThat(usage.promptTokens).isEqualTo(12)
        assertThat(usage.completionTokens).isEqualTo(8)
        assertThat(usage.totalTokens).isEqualTo(20)
    }

    @Test
    fun parse_missingUsageRecordsZeroWithoutThrowing() {
        val body = """{"choices":[{"message":{"content":"商家：测试商家"}}]}"""

        val usage = UsageParser.parse(body)

        assertThat(usage).isEqualTo(TokenUsage.ZERO)
    }

    @Test
    fun parse_partialUsageDefaultsMissingFieldsToZero() {
        val body = """{"usage":{"prompt_tokens":9,"total_tokens":9}}"""

        val usage = UsageParser.parse(body)

        assertThat(usage.promptTokens).isEqualTo(9)
        assertThat(usage.completionTokens).isEqualTo(0)
        assertThat(usage.totalTokens).isEqualTo(9)
    }

    @Test
    fun parse_garbageBodyFallsBackToZero() {
        assertThat(UsageParser.parse("not-a-json").promptTokens).isEqualTo(0)
        assertThat(UsageParser.parse("").totalTokens).isEqualTo(0)
    }
}
