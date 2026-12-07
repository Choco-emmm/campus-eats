package com.campuseats.parser

import com.campuseats.testutil.FakeL2Transport
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

class OpenAiCompatibleL2ClientTest {

    private fun client(config: ByokConfig, transport: FakeL2Transport) =
        OpenAiCompatibleL2Client(configProvider = { config }, transport = transport)

    @Test
    fun notConfigured_failsWithoutAnyTransportCall() = runTest {
        val transport = FakeL2Transport()
        val underTest = client(ByokConfig(baseUrl = "", modelName = "", apiKey = null), transport)

        val result = underTest.parse(ParseInput("脱敏文本"))

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(L2NotConfiguredException::class.java)
        assertThat(transport.callCount).isEqualTo(0)
    }

    @Test
    fun configured_postsToChatCompletionsWithModelKeyAndRedactedText() = runTest {
        val transport = FakeL2Transport(
            Result.success("""{"choices":[{"message":{"content":"商家：测试商家"}}]}"""),
        )
        val underTest = client(
            ByokConfig(
                baseUrl = "https://api.example.com/v1/",
                modelName = "demo-model",
                apiKey = "sk-test-key",
            ),
            transport,
        )

        val result = underTest.parse(ParseInput("已脱敏的团购文本"))

        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrThrow()).isEqualTo("商家：测试商家")
        assertThat(transport.callCount).isEqualTo(1)
        val request = transport.requests.single()
        assertThat(request.endpoint).isEqualTo("https://api.example.com/v1/chat/completions")
        assertThat(request.model).isEqualTo("demo-model")
        assertThat(request.apiKey).isEqualTo("sk-test-key")
        assertThat(request.userText).isEqualTo("已脱敏的团购文本")
    }

    @Test
    fun transportFailure_propagatesFailure() = runTest {
        val transport = FakeL2Transport(Result.failure(IllegalStateException("网络不可用")))
        val underTest = client(
            ByokConfig("https://api.example.com/v1", "demo-model", "sk-test-key"),
            transport,
        )

        val result = underTest.parse(ParseInput("文本"))

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()?.message).isEqualTo("网络不可用")
    }

    @Test
    fun nonStandardResponse_fallsBackToRawBodyWhenNoContentField() = runTest {
        val transport = FakeL2Transport(Result.success("商家：兜底商家"))
        val underTest = client(
            ByokConfig("https://api.example.com/v1", "demo-model", "sk-test-key"),
            transport,
        )

        val result = underTest.parse(ParseInput("文本"))

        assertThat(result.getOrThrow()).isEqualTo("商家：兜底商家")
    }
}
