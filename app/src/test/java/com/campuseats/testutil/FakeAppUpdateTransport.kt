package com.campuseats.testutil

import com.campuseats.update.AppUpdateTransport
import kotlinx.coroutines.delay
import java.io.File

/**
 * 内存更新传输：按 URL 返回预置清单原文，并按块写出预置 APK 字节；
 * 可控制抛错、块数与块间延迟，绝不发起真实网络请求。
 */
class FakeAppUpdateTransport(
    var manifestText: String? = null,
    var failure: Exception? = null,
) : AppUpdateTransport {
    var fetchCount: Int = 0
        private set
    val requestedUrls = mutableListOf<String>()

    var apkBytes: ByteArray = "fake-apk".toByteArray()
    var downloadFailure: Exception? = null
    var downloadChunkCount: Int = 2
    var downloadChunkDelayMillis: Long = 0L
    var downloadCount: Int = 0
        private set
    var lastDownloadUrl: String? = null
        private set
    val reportedProgress = mutableListOf<Pair<Long, Long>>()

    override suspend fun fetchManifest(url: String): String {
        fetchCount += 1
        requestedUrls += url
        failure?.let { throw it }
        return manifestText ?: error("FakeAppUpdateTransport 未预置清单内容")
    }

    override suspend fun downloadApk(
        url: String,
        destination: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ) {
        downloadCount += 1
        lastDownloadUrl = url
        downloadFailure?.let { throw it }

        destination.parentFile?.mkdirs()
        val total = apkBytes.size.toLong()
        val chunkSize = (apkBytes.size / downloadChunkCount.coerceAtLeast(1)).coerceAtLeast(1)
        destination.outputStream().use { output ->
            var written = 0
            while (written < apkBytes.size) {
                if (downloadChunkDelayMillis > 0) delay(downloadChunkDelayMillis)
                val end = minOf(written + chunkSize, apkBytes.size)
                output.write(apkBytes, written, end - written)
                written = end
                onProgress(written.toLong(), total)
                reportedProgress += written.toLong() to total
            }
        }
    }
}
