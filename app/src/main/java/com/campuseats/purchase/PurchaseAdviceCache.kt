package com.campuseats.purchase

import com.campuseats.core.Clock
import com.campuseats.storage.UserPreferencesRepository

/**
 * 采购建议当日缓存：会话内命中内存条目，跨进程从 DataStore 读回最近一次 AI 成功结果。
 * 失效条件：跨自然日、需求快照不匹配、被标脏；解析失败或字段缺失按无缓存处理，不抛异常。
 * 本地兜底结果只留内存，不落持久缓存，避免配置模型后被过期兜底占用当日结果。
 */
class PurchaseAdviceCache(
    private val clock: Clock,
    private val preferences: UserPreferencesRepository,
) {

    private data class Entry(
        val epochDay: Long,
        val demand: String?,
        val result: PurchaseAdviceResult,
        var dirty: Boolean,
    )

    private var memory: Entry? = null

    /** 命中条件：未标脏、同一自然日、需求快照一致；持久记录解析失败按无缓存处理。 */
    suspend fun get(demand: String?): PurchaseAdviceResult? {
        memory?.let { cached ->
            if (!cached.dirty && cached.epochDay == clock.today().toEpochDay() && cached.demand == demand) {
                return cached.result
            }
        }

        val raw = preferences.readAdviceCacheJson() ?: return null
        val dto = AdviceCacheCodec.decode(raw) ?: return null
        if (dto.dirty) return null
        if (dto.epochDay != clock.today().toEpochDay()) return null
        if (dto.demandSnapshot != demand) return null
        return AdviceCacheCodec.toResult(dto)
    }

    /** 写入 / 覆盖当日结果并清掉标脏；仅 AI 成功结果落 DataStore。 */
    suspend fun store(demand: String?, result: PurchaseAdviceResult) {
        val epochDay = clock.today().toEpochDay()
        memory = Entry(epochDay, demand, result, dirty = false)
        if (result.source != AdviceSource.AI) return

        val dto = AdviceCacheCodec.fromResult(
            result = result,
            epochDay = epochDay,
            demand = demand,
            dirty = false,
        )
        preferences.writeAdviceCacheJson(AdviceCacheCodec.encode(dto), dirty = false)
    }

    /** 画像 / 记录 / 避雷 / 现货变更：内存与持久标记一并标脏，待下次回到视图或手动刷新再请求。 */
    suspend fun markDirty() {
        memory?.dirty = true
        preferences.setAdviceCacheDirty(true)
    }
}
