package com.campuseats.order

import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionSupport
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.FakeOcrEngine
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.net.SocketTimeoutException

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
        mode: VisionMode = VisionMode.OFFLINE_ONLY,
        configured: Boolean = true,
        support: VisionSupport = VisionSupport.SUPPORTED,
        isOnline: Boolean = true,
        provider: suspend (String) -> String? = { "data:image/jpeg;base64,TEST" },
    ) = Triple(
        OrderRecognitionService(
            ocrEngine = ocr,
            l2Client = l2,
            clock = FakeClock(1_760_000_000_000L),
            resolveVision = { VisionEnvironment(mode, configured, support, isOnline) },
            imageDataUrlProvider = provider,
        ),
        ocr,
        l2,
    )

    @Test
    fun offlineOnly_runsOcrAndNeverCallsAi() = runTest {
        val (subject, ocr, l2) = service()

        val result = subject.recognize("/images/order.jpg").getOrThrow()

        assertThat(ocr.requestedUris).containsExactly("/images/order.jpg")
        assertThat(l2.callCount).isEqualTo(0)
        assertThat(result.offline.items.single().name).isEqualTo("吐司")
        assertThat(result.offline.items.single().quantity).isEqualTo(2)
        assertThat(result.aiPrefill).isNull()
        assertThat(result.redactedFieldCount).isAtLeast(1)
        assertThat(result.redactedText).doesNotContain("13800138000")
        assertThat(result.rawText).contains("13800138000")
    }

    @Test
    fun autoSupportedOnline_directUploadSkipsOcr() = runTest {
        val (subject, ocr, l2) = service(
            mode = VisionMode.AUTO,
            support = VisionSupport.SUPPORTED,
            isOnline = true,
        )

        val result = subject.recognize("/images/order.jpg").getOrThrow()

        // 直传成功：FakeOcrEngine 从未被调用。
        assertThat(ocr.requestedUris).isEmpty()
        assertThat(l2.callCount).isEqualTo(1)
        assertThat(l2.calls.single().imageUri).isEqualTo("data:image/jpeg;base64,TEST")
        assertThat(result.aiPrefill).isNotNull()
        assertThat(result.aiPrefill!!.items.single().name).isEqualTo("吐司")
        assertThat(result.aiPrefill!!.totalPaidCents).isEqualTo(2760L)
        assertThat(result.fallbackHint).isNull()
    }

    @Test
    fun autoOffline_fallsBackToOcrWithoutAiCall() = runTest {
        val (subject, ocr, l2) = service(
            mode = VisionMode.AUTO,
            support = VisionSupport.SUPPORTED,
            isOnline = false,
        )

        val result = subject.recognize("/images/order.jpg").getOrThrow()

        assertThat(l2.callCount).isEqualTo(0)
        assertThat(ocr.requestedUris).containsExactly("/images/order.jpg")
        assertThat(result.offline.items.single().name).isEqualTo("吐司")
        assertThat(result.aiPrefill).isNull()
    }

    @Test
    fun autoNotSupported_fallsBackToOcrWithoutAiCall() = runTest {
        val (subject, ocr, l2) = service(
            mode = VisionMode.AUTO,
            support = VisionSupport.NOT_SUPPORTED,
            isOnline = true,
        )

        val result = subject.recognize("/images/order.jpg").getOrThrow()

        assertThat(l2.callCount).isEqualTo(0)
        assertThat(ocr.requestedUris).containsExactly("/images/order.jpg")
        assertThat(result.offline.items.single().name).isEqualTo("吐司")
    }

    @Test
    fun autoAiFailure_fallsBackToOcrWithVisibleHint() = runTest {
        val (subject, ocr, l2) = service(
            mode = VisionMode.AUTO,
            l2 = FakeL2ParserClient(Result.failure(SocketTimeoutException("read timed out"))),
        )

        val result = subject.recognize("/images/order.jpg").getOrThrow()

        assertThat(l2.callCount).isEqualTo(1)
        assertThat(ocr.requestedUris).containsExactly("/images/order.jpg")
        assertThat(result.offline.items.single().name).isEqualTo("吐司")
        assertThat(result.aiPrefill).isNull()
        assertThat(result.fallbackHint).isEqualTo("AI 不可用，已回退离线识别")
    }

    @Test
    fun aiOnlyNotConfigured_disablesEntryWithoutOcr() = runTest {
        val (subject, ocr, l2) = service(
            mode = VisionMode.AI_ONLY,
            configured = false,
        )

        val result = subject.recognize("/images/order.jpg")

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(VisionEntryDisabledException::class.java)
        assertThat(ocr.requestedUris).isEmpty()
        assertThat(l2.callCount).isEqualTo(0)
    }

    @Test
    fun aiOnlyNotSupported_disablesEntryWithoutOcr() = runTest {
        val (subject, ocr, l2) = service(
            mode = VisionMode.AI_ONLY,
            configured = true,
            support = VisionSupport.NOT_SUPPORTED,
        )

        val result = subject.recognize("/images/order.jpg")

        assertThat(result.isFailure).isTrue()
        assertThat(ocr.requestedUris).isEmpty()
        assertThat(l2.callCount).isEqualTo(0)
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
    fun aiGarbageResponseBecomesFailureNotFabricatedOrder() = runTest {
        val (subject, _, _) = service(l2 = FakeL2ParserClient(Result.success("我看不清这张图")))

        val result = subject.parseRedactedText("吐司 x2 ¥13.80")

        assertThat(result.isFailure).isTrue()
    }
}
