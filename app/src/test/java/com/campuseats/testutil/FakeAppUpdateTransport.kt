package com.campuseats.testutil

import com.campuseats.update.AppUpdateTransport

/**
 * 内存更新传输：按 URL 返回预置清单原文，可控制抛错与调用次数，绝不发起真实网络请求。
 */
class FakeAppUpdateTransport(
    var manifestText: String? = null,
    var failure: Exception? = null,
) : AppUpdateTransport {
    var fetchCount: Int = 0
        private set
    val requestedUrls = mutableListOf<String>()

    override suspend fun fetchManifest(url: String): String {
        fetchCount += 1
        requestedUrls += url
        failure?.let { throw it }
        return manifestText ?: error("FakeAppUpdateTransport 未预置清单内容")
    }
}
