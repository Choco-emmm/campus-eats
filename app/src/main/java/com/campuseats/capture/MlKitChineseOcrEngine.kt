package com.campuseats.capture

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.IOException
import kotlin.coroutines.resume

/**
 * ML Kit 内置（离线）中文 OCR 生产实现（Spec #15）。业务侧只依赖 [OcrEngine]，单测注入 Fake。
 */
class MlKitChineseOcrEngine(
    private val context: Context,
) : OcrEngine {

    override suspend fun recognizeText(imageUri: String): Result<String> =
        suspendCancellableCoroutine { continuation ->
            val image = try {
                InputImage.fromFilePath(context, Uri.parse(imageUri))
            } catch (error: IOException) {
                continuation.resume(Result.failure(error))
                return@suspendCancellableCoroutine
            }
            val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            recognizer.process(image)
                .addOnSuccessListener { text ->
                    recognizer.close()
                    continuation.resume(Result.success(text.text))
                }
                .addOnFailureListener { error ->
                    recognizer.close()
                    continuation.resume(Result.failure(error))
                }
        }
}
