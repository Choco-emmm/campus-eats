package com.campuseats.order

import com.campuseats.capture.OcrEngine
import com.campuseats.core.Clock
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionRecognitionPolicy
import com.campuseats.parser.AiModule
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.ParseInput
import com.campuseats.parser.Redactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 订单截图识别失败：保留原文件，不写库；UI 只提示识别失败，不回显 Key。 */
class OrderScreenshotParseFailure(message: String) : Exception(message)

/**
 * 跟团订单截图识别：路径决策统一走 [VisionRecognitionPolicy]。
 * 自动档联网且能力支持时直传 AI、跳过 OCR；AI 失败 / 离线 / 不支持回落离线 OCR。
 */
class OrderRecognitionService(
    private val ocrEngine: OcrEngine,
    private val l2Client: L2ParserClient,
    private val clock: Clock,
    private val resolveVision: suspend () -> VisionEnvironment,
    /** 把本地图片转成 data URL；Android 实现读私有文件并压缩。 */
    private val imageDataUrlProvider: suspend (String) -> String? = { null },
) {

    suspend fun recognize(imagePath: String): Result<OrderRecognition> {
        val env = resolveVision()
        val decision = VisionRecognitionPolicy.decide(env.mode, env.configured, env.support, env.isOnline)
        return when (decision) {
            is VisionDecision.EntryDisabled ->
                Result.failure(VisionEntryDisabledException(decision.reason))

            VisionDecision.OfflineOcr -> runOcr(imagePath)

            is VisionDecision.DirectUpload -> {
                val ai = parseImage(imagePath)
                if (ai.isSuccess) return ai
                if (!decision.fallbackToOffline) return ai
                runOcr(imagePath).map { it.copy(fallbackHint = AI_FALLBACK_HINT) }
            }
        }
    }

    /** 手动对脱敏文本走 AI 辅助解析；不读取、不回显 API Key。 */
    suspend fun parseRedactedText(redactedText: String): Result<OrderPrefill> {
        val env = resolveVision()
        if (!env.configured) return Result.failure(IllegalStateException("尚未配置 AI 辅助解析"))
        return runCatching {
            val result = l2Client.parse(
                ParseInput(
                    systemPrompt = ORDER_SYSTEM_PROMPT,
                    text = redactedText,
                    module = AiModule.MANUAL_TEXT,
                ),
            )
            OrderAiResultParser.parse(result.getOrThrow(), clock.today())
                ?: throw IllegalStateException("AI 没有返回可识别的订单字段")
        }
    }

    /** 纯文本离线本地规则解析：不发起 OCR / AI，供智能捕获路由文本输入落到订单类型时复用。 */
    suspend fun parseOfflineText(text: String): Result<OrderRecognition> = withContext(Dispatchers.IO) {
        val prefill = OrderOfflineParser.parse(text, clock.today())
        Result.success(
            OrderRecognition(
                imagePath = "",
                rawText = text,
                redactedText = text,
                redactedFieldCount = 0,
                offline = prefill,
            ),
        )
    }

    private suspend fun runOcr(imagePath: String): Result<OrderRecognition> = withContext(Dispatchers.IO) {
        val raw = ocrEngine.recognizeText(imagePath).getOrElse {
            return@withContext Result.failure(OrderScreenshotParseFailure(it.message ?: "OCR 识别失败"))
        }
        val redacted = Redactor.redact(raw)
        val prefill = OrderOfflineParser.parse(redacted.redactedText, clock.today())
        Result.success(
            OrderRecognition(
                imagePath = imagePath,
                rawText = raw,
                redactedText = redacted.redactedText,
                redactedFieldCount = redacted.replacedCount,
                offline = prefill,
            ),
        )
    }

    private suspend fun parseImage(imagePath: String): Result<OrderRecognition> = withContext(Dispatchers.IO) {
        val dataUrl = imageDataUrlProvider(imagePath)
            ?: return@withContext Result.failure(OrderScreenshotParseFailure("图片读取失败"))
        val aiResult = runCatching {
            val result = l2Client.parse(
                ParseInput(
                    systemPrompt = ORDER_SYSTEM_PROMPT,
                    imageUri = dataUrl,
                    text = VISION_PROMPT,
                    module = AiModule.VISION,
                ),
            )
            OrderAiResultParser.parse(result.getOrThrow(), clock.today())
        }
        val prefill = aiResult.getOrElse {
            return@withContext Result.failure(OrderScreenshotParseFailure(it.message ?: "AI 识别失败"))
        } ?: return@withContext Result.failure(OrderScreenshotParseFailure("AI 没有返回可识别的订单字段"))
        Result.success(
            OrderRecognition(
                imagePath = imagePath,
                rawText = "",
                redactedText = "",
                redactedFieldCount = 0,
                offline = OrderPrefill(),
                aiPrefill = prefill,
            ),
        )
    }

    companion object {
        const val AI_FALLBACK_HINT = "AI 不可用，已回退离线识别"

        /** 订单识别专用系统提示：必须压过客户端的通用标签行提示，避免输出非 JSON。 */
        const val ORDER_SYSTEM_PROMPT =
            "你是团购订单截图解析器。只输出一个 JSON 对象，不要 Markdown、不要解释。" +
                "字段：items 数组（每项 name、quantity、unitPriceCents 整数分）、totalPaidCents（整数分）、" +
                "shipDate（yyyy-MM-dd）、courier（顺丰特快/冷链、中通、圆通、韵达、京东、普通快递之一）、origin。" +
                "shipDate 只填发货/发出/寄出日期；截单、开团、取餐时间不要填进 shipDate。" +
                "文本或截图里出现快递公司名（中通、圆通、韵达、顺丰、京东等）时填 courier，只写公司名也要填。" +
                "只使用截图中明确出现的商品、单价、金额和日期；看不清或没有的字段直接省略，严禁猜测或编造。"

        const val VISION_PROMPT =
            "请识别这张团购订单截图，只输出 JSON：{\"items\":[{\"name\":\"品名\",\"quantity\":1," +
                "\"unitPriceCents\":1800}],\"totalPaidCents\":3600,\"shipDate\":\"2025-10-10\"," +
                "\"courier\":\"顺丰特快/冷链\",\"origin\":\"杭州\"}。" +
                "截图没写的字段请省略，绝不猜测或编造。"
    }
}
