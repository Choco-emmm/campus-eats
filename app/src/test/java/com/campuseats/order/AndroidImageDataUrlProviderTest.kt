package com.campuseats.order

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

/**
 * 照片选择器给的是 content://；旧实现只按 File 读，导致 AI 直传前就报「图片读取失败」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidImageDataUrlProviderTest {

    @Test
    fun openStream_readsPickerContentUriThroughContentResolver() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uri = Uri.parse("content://com.campuseats.test/picker/photo.png")
        val payload = byteArrayOf(1, 2, 3, 4, 5)
        Shadows.shadowOf(context.contentResolver)
            .registerInputStream(uri, ByteArrayInputStream(payload))

        val stream = AndroidImageDataUrlProvider(context).openStream(uri.toString())

        assertThat(stream).isNotNull()
        assertThat(stream!!.use { it.readBytes() }).isEqualTo(payload)
    }

    @Test
    fun openStream_stillReadsPlainFilePaths() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "screenshot.png").apply { writeBytes(byteArrayOf(9, 8, 7)) }

        val stream = AndroidImageDataUrlProvider(context).openStream(file.absolutePath)

        assertThat(stream).isNotNull()
        assertThat(stream!!.use { it.readBytes() }).isEqualTo(byteArrayOf(9, 8, 7))
    }
}
