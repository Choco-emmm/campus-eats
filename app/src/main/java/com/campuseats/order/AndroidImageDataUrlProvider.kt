package com.campuseats.order

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 把本地私有图片转成 OpenAI 兼容的 `data:image/jpeg;base64,...`，限制最长边与体积，
 * 避免多模态请求过大。只在用户手动触发识图时调用。
 */
class AndroidImageDataUrlProvider(
    private val context: Context,
) {
    suspend fun toDataUrl(path: String): String? = runCatching {
        val file = File(path).takeIf { it.exists() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val scale = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / MAX_EDGE)
        val bitmap = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit(scale) },
        ) ?: return null
        val output = ByteArrayOutputStream()
        var quality = 85
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
        while (output.size() > MAX_BYTES && quality > 40) {
            output.reset()
            quality -= 15
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
        }
        bitmap.recycle()
        "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    }.getOrNull()

    private companion object {
        const val MAX_EDGE = 1280
        const val MAX_BYTES = 900 * 1024
    }
}
