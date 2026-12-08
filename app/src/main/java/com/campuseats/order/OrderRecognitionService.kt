package com.campuseats.order

import com.campuseats.capture.OcrEngine
import com.campuseats.core.Clock
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.ParseInput
import com.campuseats.parser.Redactor

/**
 * 订单截图识别编排：OCR（本地）→ 脱敏 → 用户确认后的文本或压缩图片才可外发。
 *
 * 全程不后台自动触发；未配置 AI 时 [recognize] 仍返回离线预填，界面据此降级。
 */
class OrderRecognitionService(
    private val ocrEngine: OcrEngine,
    private val l2Client: L2ParserClient,
    private val clock: Clock,
    private val aiConfigured: suspend () -> Boolean,
    private val visionDirectEnabled: suspend () -> Boolean,
    /** 把本地图片转成 data URL；Android 实现读私有文件并压缩。 */
    private val imageDataUrlProvider: suspend (String) -> String? = { null },
) {

    suspend fun recognize(imagePath: String): Result<OrderRecognition> {
        val recognized = ocrEngine.recognizeText(imagePath)
        val text = recognized.getOrElse { return Result.failure(it) }
        val redaction = Redactor.redact(text)
        return Result.success(
            OrderRecognition(
                imagePath = imagePath,
                rawText = text,
                redactedText = redaction.redactedText,
                redactedFieldCount = redaction.replacedCount,
                offline = OrderOfflineParser.parse(text, clock.today()),
            )
        )
    }

    /** 用户确认脱敏文案后，按纯文本请求 AI 解析。 */
    suspend fun parseRedactedText(redactedText: String): Result<OrderPrefill> {
        if (!aiConfigured()) return Result.failure(IllegalStateException("尚未配置 AI 辅助解析"))
        val raw = l2Client.parse(
            ParseInput(text = redactedText, imageUri = null, systemPrompt = ORDER_SYSTEM_PROMPT)
        )
            .getOrElse { return Result.failure(it) }
        val parsed = OrderAiResultParser.parse(raw, clock.today())
            ?: return Result.failure(IllegalStateException("AI 没有返回可识别的订单字段"))
        return Result.success(parsed)
    }

    /** 多模态直传：仅在用户已确认开启且手动点「从截图识别订单」时调用。 */
    suspend fun parseWithImage(imagePath: String): Result<OrderPrefill> {
        if (!aiConfigured()) return Result.failure(IllegalStateException("尚未配置 AI 辅助解析"))
        if (!visionDirectEnabled()) return Result.failure(IllegalStateException("未开启多模态直传识图"))
        val dataUrl = imageDataUrlProvider(imagePath)
            ?: return Result.failure(IllegalStateException("图片读取失败"))
        val raw = l2Client.parse(
            ParseInput(text = VISION_PROMPT, imageUri = dataUrl, systemPrompt = ORDER_SYSTEM_PROMPT)
        ).getOrElse { return Result.failure(it) }
        val parsed = OrderAiResultParser.parse(raw, clock.today())
            ?: return Result.failure(IllegalStateException("AI 没有返回可识别的订单字段"))
        return Result.success(parsed)
    }

    companion object {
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
