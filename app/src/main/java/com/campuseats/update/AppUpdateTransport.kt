package com.campuseats.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 更新网络端口：拉取清单与下载 APK 都走这里，
 * 生产实现用 [HttpURLConnection]，测试注入内存实现即可完全离线。
 */
interface AppUpdateTransport {
    suspend fun fetchManifest(url: String): String
}

class HttpUrlConnectionAppUpdateTransport(
    private val connectTimeoutMillis: Int = 5_000,
    private val readTimeoutMillis: Int = 10_000,
) : AppUpdateTransport {

    override suspend fun fetchManifest(url: String): String = withContext(Dispatchers.IO) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMillis
            readTimeout = readTimeoutMillis
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) error("更新清单请求失败：HTTP $status")
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
