package com.campuseats.testutil

import com.campuseats.core.VisionProbeCache
import com.campuseats.core.VisionSupport

/** 内存版识图探测缓存：替代 DataStore 实现，JVM 单测不触碰持久化层。 */
class FakeVisionProbeCache : VisionProbeCache {
    val entries: MutableMap<String, VisionSupport> = mutableMapOf()

    override suspend fun get(key: String): VisionSupport? = entries[key]

    override suspend fun put(key: String, support: VisionSupport) {
        entries[key] = support
    }
}
