package com.campuseats.capture

/**
 * Outer test seam #2a (ADR-0002 / Spec #10): thin offline OCR abstraction.
 * ML Kit Bundled Chinese OCR adapter will be bound here in Tickets #15 / #16.
 */
interface OcrEngine {
    suspend fun recognizeText(imageUri: String): Result<String>
}
