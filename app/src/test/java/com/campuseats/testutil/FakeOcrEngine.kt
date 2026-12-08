package com.campuseats.testutil

import com.campuseats.capture.OcrEngine

/**
 * 注入固定 OCR 结果；`failWith` 用来验证失败态与重试。
 */
class FakeOcrEngine(
    var text: String = "",
    var failWith: Throwable? = null,
) : OcrEngine {
    val requestedUris = mutableListOf<String>()

    /** 多图场景按 URI 注入不同文本；未命中时回退到 [text]。 */
    val texts: MutableMap<String, String> = mutableMapOf()

    /** 指定 URI 单独失败，用于部分截图识别失败的降级路径。 */
    val failUris: MutableSet<String> = mutableSetOf()

    override suspend fun recognizeText(imageUri: String): Result<String> {
        requestedUris += imageUri
        val failure = failWith
        return when {
            failure != null -> Result.failure(failure)
            imageUri in failUris -> Result.failure(IllegalStateException("模拟 OCR 失败：$imageUri"))
            else -> Result.success(texts[imageUri] ?: text)
        }
    }
}
