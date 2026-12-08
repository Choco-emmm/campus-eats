package com.campuseats.capture

/**
 * Outer test seam #2a (ADR-0002 / Spec #10): thin offline OCR abstraction.
 * ML Kit Bundled Chinese OCR adapter will be bound here in Tickets #15 / #16.
 */
interface OcrEngine {
    suspend fun recognizeText(imageUri: String): Result<String>
}

/** 未接入 OCR 时的保底实现：明确告知调用方，而不是静默返回空文本。 */
object NoOpOcrEngine : OcrEngine {
    override suspend fun recognizeText(imageUri: String): Result<String> =
        Result.failure(IllegalStateException("当前环境未配置离线 OCR 引擎"))
}
