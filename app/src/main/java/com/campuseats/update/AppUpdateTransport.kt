package com.campuseats.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/**
 * 更新网络端口：拉取清单与流式下载 APK 都走这里，
 * 生产实现用 [HttpURLConnection]，测试注入内存实现即可完全离线。
 */
interface AppUpdateTransport {
    suspend fun fetchManifest(url: String): String

    /**
     * 把 APK 流式写入 [destination]，期间按块回报已下载/总字节数。
     * 取消协程时应尽早停止写入（调用方负责删除残留文件）。
     */
    suspend fun downloadApk(
        url: String,
        destination: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    )
}

class HttpUrlConnectionAppUpdateTransport(
    private val connectTimeoutMillis: Int = 5_000,
    private val readTimeoutMillis: Int = 30_000,
) : AppUpdateTransport {

    override suspend fun fetchManifest(url: String): String = withContext(Dispatchers.IO) {
        val connection = openConnection(url)
        try {
            val status = connection.responseCode
            if (status !in 200..299) error("更新清单请求失败：HTTP $status")
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    override suspend fun downloadApk(
        url: String,
        destination: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ) = withContext(Dispatchers.IO) {
        destination.parentFile?.mkdirs()
        val connection = openConnection(url)
        try {
            val status = connection.responseCode
            if (status !in 200..299) error("安装包下载失败：HTTP $status")
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: 0L
            var downloaded = 0L
            connection.inputStream.use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, total)
                    }
                }
            }
            if (total > 0 && downloaded != total) error("安装包下载不完整：$downloaded/$total")
        } finally {
            connection.disconnect()
        }
    }

    private fun openConnection(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMillis
            readTimeout = readTimeoutMillis
            requestMethod = "GET"
            setRequestProperty("Cache-Control", "no-cache")
        }
}
