package com.campuseats.order

import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.FakeOcrEngine
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

class OrderRecognitionServiceTest {

    private val ocrText = """
        张三 13800138000
        吐司 x2 ¥13.80
        实付 ¥27.60
        收货地址：杭州市西湖区文三路 100 号
    """.trimIndent()

    private val aiJson = """
        {"items":[{"name":"吐司","quantity":2,"unitPriceCents":1380}],"totalPaidCents":2760}
    """.trimIndent()

    private fun service(
        ocr: FakeOcrEngine = FakeOcrEngine(ocrText),
        l2: FakeL2ParserClient = FakeL2ParserClient(Result.success(aiJson)),
        configured: Boolean = true,
        vision: Boolean = false,
        provider: suspend (String) -> String? = { "data:image/jpeg;base64,TEST" },
    ) = Triple(
        OrderRecognitionService(
            ocrEngine = ocr,
            l2Client = l2,
            clock = FakeClock(1_760_000_000_000L),
            aiConfigured = { configured },
            visionDirectEnabled = { vision },
            imageDataUrlProvider = provider,
        ),
        ocr,
        l2,
    )

    @Test
    fun recognizeReturnsOfflinePrefillAndNeverCallsAi() = runTest {
        val (subject, ocr, l2) = service()

        val result = subject.recognize("/images/order.jpg").getOrThrow()

        assertThat(ocr.requestedUris).containsExactly("/images/order.jpg")
        assertThat(l2.callCount).isEqualTo(0)
        assertThat(result.offline.items.single().name).isEqualTo("吐司")
        assertThat(result.offline.items.single().quantity).isEqualTo(2)
        assertThat(result.redactedFieldCount).isAtLeast(1)
        assertThat(result.redactedText).doesNotContain("13800138000")
        assertThat(result.rawText).contains("13800138000")
    }

    @Test
    fun parseRedactedTextSendsOnlyMaskedPayload() = runTest {
        val (subject, _, l2) = service()
        val recognized = subject.recognize("/images/order.jpg").getOrThrow()

        val prefill = subject.parseRedactedText(recognized.redactedText).getOrThrow()

        assertThat(prefill.items.single().unitPriceCents).isEqualTo(1380L)
        assertThat(prefill.totalPaidCents).isEqualTo(2760L)
        assertThat(l2.callCount).isEqualTo(1)
        assertThat(l2.calls.single().text).isEqualTo(recognized.redactedText)
        assertThat(l2.calls.single().text).doesNotContain("13800138000")
        assertThat(l2.calls.single().imageUri).isNull()
    }

    @Test
    fun parseRedactedTextFailsWithoutAiConfigurationAndStaysOffline() = runTest {
        val (subject, _, l2) = service(configured = false)

        val result = subject.parseRedactedText("吐司 x2 ¥13.80")

        assertThat(result.isFailure).isTrue()
        assertThat(l2.callCount).isEqualTo(0)
    }

    @Test
    fun parseWithImageRequiresExplicitVisionOptIn() = runTest {
        val (subject, _, l2) = service(vision = false)

        val result = subject.parseWithImage("/images/order.jpg")

        assertThat(result.isFailure).isTrue()
        assertThat(l2.callCount).isEqualTo(0)
    }

    @Test
    fun parseWithImageSendsCompressedDataUrlWhenOptedIn() = runTest {
        var providerArg: String? = null
        val (subject, _, l2) = service(
            vision = true,
            provider = { path ->
                providerArg = path
                "data:image/jpeg;base64,COMPRESSED"
            },
        )

        val prefill = subject.parseWithImage("/images/order.jpg").getOrThrow()

        assertThat(providerArg).isEqualTo("/images/order.jpg")
        assertThat(prefill.items.single().name).isEqualTo("吐司")
        assertThat(l2.calls.single().imageUri).isEqualTo("data:image/jpeg;base64,COMPRESSED")
        assertThat(l2.calls.single().text).isEqualTo(OrderRecognitionService.VISION_PROMPT)
    }

    @Test
    fun aiGarbageResponseBecomesFailureNotFabricatedOrder() = runTest {
        val (subject, _, _) = service(l2 = FakeL2ParserClient(Result.success("我看不清这张图")))

        val result = subject.parseRedactedText("吐司 x2 ¥13.80")

        assertThat(result.isFailure).isTrue()
    }
}
