package com.campuseats.capture

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * ML Kit 内置（离线）中文 OCR 生产实现。业务侧只依赖 [OcrEngine]，单测注入 Fake。
 */
class MlKitChineseOcrEngine(
    private val context: Context,
) : OcrEngine {

    override suspend fun recognizeText(imageUri: String): Result<String> =
        suspendCancellableCoroutine { continuation ->
            // 分享进来的 content:// 授权可能已失效（进程重建 / 一次性 grant），
            // InputImage 会抛 SecurityException 或 IllegalArgumentException，统一降级为失败而不是崩溃。
            val image = try {
                InputImage.fromFilePath(context, Uri.parse(imageUri))
            } catch (error: Exception) {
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
