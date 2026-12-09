package com.campuseats.testutil

import com.campuseats.core.VisionOverrideStore
import com.campuseats.core.VisionSupport

/** 内存版识图手改标记端口：替代 DataStore 实现，JVM 单测不触碰持久化层。 */
class FakeVisionOverrideStore : VisionOverrideStore {
    val entries: MutableMap<String, VisionSupport> = mutableMapOf()

    override suspend fun get(key: String): VisionSupport? = entries[key]

    override suspend fun set(key: String, support: VisionSupport?) {
        if (support == null) entries.remove(key) else entries[key] = support
    }
}
