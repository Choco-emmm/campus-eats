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

    override suspend fun recognizeText(imageUri: String): Result<String> {
        requestedUris += imageUri
        val failure = failWith
        return if (failure != null) Result.failure(failure) else Result.success(text)
    }
}
