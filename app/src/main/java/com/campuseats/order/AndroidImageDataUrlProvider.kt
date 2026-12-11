package com.campuseats.order

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/**
 * 把本地图片转成 OpenAI 兼容的 `data:image/jpeg;base64,...`，限制最长边与体积，
 * 避免多模态请求过大。只在用户手动触发识图时调用。
 *
 * 输入可能是系统照片选择器返回的 `content://`（常见于「选截屏」）、分享进来的 `content://`，
 * 也可能是应用私有文件路径；两条来源都必须能读，否则会在 AI 直传前就报「图片读取失败」。
 */
class AndroidImageDataUrlProvider(
    private val context: Context,
) {
    suspend fun toDataUrl(source: String): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val scale = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / MAX_EDGE)
        val bitmap = openStream(source)?.use { stream ->
            BitmapFactory.decodeStream(
                stream,
                null,
                BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit(scale) },
            )
        } ?: return null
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

    /** 每次调用都新开流：先量尺寸再解码需要读两遍，content:// 的流不可回退。 */
    internal fun openStream(source: String): InputStream? = runCatching {
        val uri = Uri.parse(source)
        when (uri.scheme?.lowercase()) {
            "content" -> context.contentResolver.openInputStream(uri)
            "file" -> uri.path?.let { File(it).inputStream() }
            else -> File(source).inputStream()
        }
    }.getOrNull()

    private companion object {
        const val MAX_EDGE = 1280
        const val MAX_BYTES = 900 * 1024
    }
}
