package com.campuseats.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 「用餐记录」回看图落盘接缝：只在本地压缩留存，绝不上传（ADR-0003）。
 */
interface MealPhotoPort {
    suspend fun importCompressed(imageUri: String): String?
}

class AndroidMealPhotoPort(
    context: Context,
    private val maxEdgePx: Int = 1080,
    private val jpegQuality: Int = 80,
) : MealPhotoPort {
    private val appContext = context.applicationContext

    override suspend fun importCompressed(imageUri: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(imageUri)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }

            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (longest / sample > maxEdgePx * 2) {
                sample *= 2
            }

            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            } ?: return@withContext null

            val scaled = scaleToMaxEdge(decoded, maxEdgePx)
            val targetDir = File(appContext.filesDir, "meal_photos").apply { mkdirs() }
            val target = File(targetDir, "meal_${UUID.randomUUID()}.jpg")
            target.outputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
            }
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
            target.absolutePath
        }.getOrNull()
    }

    private fun scaleToMaxEdge(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / longest
        val width = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val height = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }
}
