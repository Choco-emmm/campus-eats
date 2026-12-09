package com.campuseats.order

import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionSupport
import com.campuseats.parser.ByokConfig
import com.campuseats.parser.HttpUrlConnectionL2Transport
import com.campuseats.parser.L2ChatRequest
import com.campuseats.parser.L2Transport
import com.campuseats.parser.OpenAiCompatibleL2Client
import com.campuseats.parser.Redactor
import com.campuseats.storage.CourierType
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeOcrEngine
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.Base64

/**
 * 真实模型冒烟（默认跳过）：设置 CAMPUSEATS_AI_SMOKE=1、ZHIPU_API_KEY，可选 ORDER_TEST_IMAGE 后手动运行。
 *
 * 只发合成/脱敏文本；用于观察 glm-4.7-flash 在订单 JSON 提示下的字段准确率与延迟，
 * 不进 CI（无 key 时 assume 跳过）。结果同时写 build/ai-smoke-report.txt。
 */
class ManualOrderAiSmokeTest {

    private val baseUrl = System.getenv("AI_SMOKE_BASE_URL") ?: "https://open.bigmodel.cn/api/paas/v4"
    private val model = System.getenv("AI_SMOKE_MODEL") ?: "glm-4.7-flash"

    private class RecordingTransport(private val delegate: L2Transport) : L2Transport {
        val requests = mutableListOf<L2ChatRequest>()
        val callMillis = mutableListOf<Long>()
        override suspend fun postChatCompletion(request: L2ChatRequest): Result<String> {
            requests += request
            val started = System.currentTimeMillis()
            val result = delegate.postChatCompletion(request)
            callMillis += System.currentTimeMillis() - started
            return result
        }
    }

    private fun key(): String {
        assumeTrue("需要 CAMPUSEATS_AI_SMOKE=1", System.getenv("CAMPUSEATS_AI_SMOKE") == "1")
        val keyEnv = System.getenv("AI_SMOKE_KEY_ENV") ?: "ZHIPU_API_KEY"
        val value = System.getenv(keyEnv)
        assumeTrue("需要 $keyEnv", !value.isNullOrBlank())
        return value!!
    }

    private fun service(transport: L2Transport) = OrderRecognitionService(
        ocrEngine = FakeOcrEngine(""),
        l2Client = OpenAiCompatibleL2Client(
            configProvider = { ByokConfig(baseUrl, model, key()) },
            transport = transport,
        ),
        clock = FakeClock(1_760_000_000_000L),
        resolveVision = { VisionEnvironment(VisionMode.AUTO, configured = true, VisionSupport.SUPPORTED, isOnline = true) },
        imageDataUrlProvider = { path ->
            val bytes = File(path).readBytes()
            "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes)
        },
    )

    /** 限流时退避重试；真实网络错误直接返回。 */
    private suspend fun <T> retry(times: Int = 12, block: suspend () -> Result<T>): Result<T> {
        var last: Result<T>? = null
        repeat(times) { attempt ->
            val result = block()
            last = result
            val message = result.exceptionOrNull()?.message.orEmpty().lowercase()
            val transient = message.contains("429") || message.contains("timed out")
            if (result.isSuccess || !transient) return result
            // 真实等待限流窗口，不能只在协程里 delay。
            if (attempt < times - 1) Thread.sleep(20_000)
        }
        return last!!
    }

    private fun report(line: String) {
        println("[AI-SMOKE] $line")
        val file = File("build/ai-smoke-report.txt")
        file.parentFile?.mkdirs()
        file.appendText(line + "\n")
    }

    private fun summarize(prefill: OrderPrefill): String =
        "items=${prefill.items.map { "${it.name}x${it.quantity}=${it.unitPriceCents}" }} " +
            "total=${prefill.totalPaidCents} ship=${prefill.shipDateEpochDay} " +
            "courier=${prefill.courier} origin=${prefill.origin}"

    private fun textCase(): String = """
        生吐司 ¥18.00/份 x2
        碱水结 ¥8.50/份 3份
        实付 ¥61.50
        发货 2026-12-10
        顺丰冷链
        发货地：杭州
        收货人：张三 13800138000
        杭州市西湖区文三路100号
    """.trimIndent()

    @Test
    fun textOrderParsing_clearReceipt_isAccurateAndRedacted() = runBlocking {
        val transport = RecordingTransport(HttpUrlConnectionL2Transport())
        val subject = service(transport)
        val redacted = Redactor.redact(textCase()).redactedText

        val started = System.currentTimeMillis()
        val prefill = retry { subject.parseRedactedText(redacted) }.getOrThrow()
        val elapsed = transport.callMillis.lastOrNull() ?: (System.currentTimeMillis() - started)
        report("text clear ${elapsed}ms ${summarize(prefill)}")

        assertThat(prefill.items.map { it.name to it.quantity })
            .containsExactly("生吐司" to 2, "碱水结" to 3).inOrder()
        assertThat(prefill.items.map { it.unitPriceCents }).containsExactly(1800L, 850L).inOrder()
        assertThat(prefill.totalPaidCents).isEqualTo(6150L)
        assertThat(prefill.shipDateEpochDay).isEqualTo(LocalDate.of(2026, 12, 10).toEpochDay())
        assertThat(prefill.courier).isEqualTo(CourierType.SF_EXPRESS_COLD)
        assertThat(prefill.origin).isEqualTo("杭州")

        val outbound = transport.requests.last()
        assertThat(outbound.systemPrompt).isEqualTo(OrderRecognitionService.ORDER_SYSTEM_PROMPT)
        assertThat(outbound.userText).doesNotContain("13800138000")
        assertThat(outbound.userText).doesNotContain("文三路")
        assertThat(outbound.imageDataUrl).isNull()
    }

    @Test
    fun textOrderParsing_noisyReceipt_keepsFactsOnly() = runBlocking {
        val transport = RecordingTransport(HttpUrlConnectionL2Transport())
        val subject = service(transport)
        val raw = """
            截单 12/09 20:00
            盐可颂 ¥12.00/份 x1
            合计 ¥12.00
            中通
        """.trimIndent()

        val started = System.currentTimeMillis()
        val prefill = retry { subject.parseRedactedText(Redactor.redact(raw).redactedText) }.getOrThrow()
        val elapsed = transport.callMillis.lastOrNull() ?: (System.currentTimeMillis() - started)
        report("text noisy ${elapsed}ms ${summarize(prefill)}")

        assertThat(prefill.items.map { it.name to it.quantity }).containsExactly("盐可颂" to 1)
        assertThat(prefill.items.single().unitPriceCents).isEqualTo(1200L)
        assertThat(prefill.totalPaidCents).isEqualTo(1200L)
        assertThat(prefill.courier).isEqualTo(CourierType.STANDARD)
        assertThat(prefill.shipDateEpochDay).isNull()
        assertThat(prefill.origin).isNull()
    }

    @Test
    fun textOrderParsing_nonOrderText_doesNotFabricateOrder() = runBlocking {
        val subject = service(RecordingTransport(HttpUrlConnectionL2Transport()))
        val raw = "今晚八点群里接龙，记得备注少糖，先到先得。"

        val result = retry { subject.parseRedactedText(Redactor.redact(raw).redactedText) }

        val prefill = result.getOrNull()
        report("text non-order success=${result.isSuccess} prefill=$prefill")
        if (result.isSuccess) {
            assertThat(prefill!!.items).isEmpty()
            assertThat(prefill.totalPaidCents).isNull()
        }
    }

    /**
     * 支持图片输入的模型（如 deepseek-flash）：验证应用实际发送的 data URL 图片块能被正确识读。
     * 用 AI_SMOKE_VISION=1 启用。
     */
    @Test
    fun visionOrderParsing_supportedModelExtractsFields() = runBlocking {
        assumeTrue("需要 AI_SMOKE_VISION=1", System.getenv("AI_SMOKE_VISION") == "1")
        val path = System.getenv("ORDER_TEST_IMAGE")
        assumeTrue("需要 ORDER_TEST_IMAGE 指向合成小票 PNG", !path.isNullOrBlank() && File(path).isFile)
        val transport = RecordingTransport(HttpUrlConnectionL2Transport())
        val subject = service(transport)

        val result = retry { subject.recognize(path!!) }.getOrThrow()
        val prefill = requireNotNull(result.aiPrefill)
        val elapsed = transport.callMillis.lastOrNull() ?: 0
        report("vision supported-model ${elapsed}ms ${summarize(prefill)}")

        assertThat(prefill.items.map { it.name to it.quantity })
            .containsExactly("生吐司" to 2, "碱水结" to 3).inOrder()
        assertThat(prefill.items.map { it.unitPriceCents }).containsExactly(1800L, 850L).inOrder()
        assertThat(prefill.totalPaidCents).isEqualTo(6150L)
        assertThat(prefill.shipDateEpochDay).isEqualTo(LocalDate.of(2026, 12, 10).toEpochDay())
        assertThat(prefill.courier).isEqualTo(CourierType.SF_EXPRESS_COLD)
        assertThat(prefill.origin).isEqualTo("杭州")

        val outbound = transport.requests.last()
        assertThat(outbound.userText).isEqualTo(OrderRecognitionService.VISION_PROMPT)
        assertThat(outbound.systemPrompt).isEqualTo(OrderRecognitionService.ORDER_SYSTEM_PROMPT)
        assertThat(outbound.imageDataUrl).startsWith("data:image/png;base64,")
    }

    /**
     * 纯文本模型（如 glm-4.7-flash）会拒收 image_url 内容块。此用例确认：
     * 图片请求被干净拒绝、错误可读，方便界面回退到「本地 OCR + 脱敏文本」路径。
     * 用 AI_SMOKE_VISION=0 启用。
     */
    @Test
    fun visionOrderParsing_textOnlyModelRejectsImageWithReadableError() = runBlocking {
        assumeTrue("需要 AI_SMOKE_VISION=0", System.getenv("AI_SMOKE_VISION") == "0")
        val path = System.getenv("ORDER_TEST_IMAGE")
        assumeTrue("需要 ORDER_TEST_IMAGE 指向合成小票 PNG", !path.isNullOrBlank() && File(path).isFile)
        val transport = RecordingTransport(HttpUrlConnectionL2Transport())
        val subject = service(transport)

        val result = retry { subject.recognize(path!!) }

        val error = result.exceptionOrNull()?.message.orEmpty()
        report("vision text-only-model failure=${result.isFailure} error=$error")
        assertThat(result.isFailure).isTrue()
        assertThat(transport.requests.last().imageDataUrl).startsWith("data:image/png;base64,")
        assertThat(error).contains("HTTP 400")
    }
}
