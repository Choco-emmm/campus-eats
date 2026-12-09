package com.campuseats.purchase

import com.campuseats.core.Clock
import java.time.LocalDate

/**
 * 采购建议当日缓存：记录生成时间与当时一次性需求；跨自然日自然失效，
 * 需求快照不匹配不命中；画像 / 避雷 / 现货等变更仅本地标脏。
 */
class PurchaseAdviceCache(private val clock: Clock) {

    private data class Entry(
        val date: LocalDate,
        val demand: String?,
        val result: PurchaseAdviceResult,
        var dirty: Boolean,
    )

    private var entry: Entry? = null

    fun get(demand: String?): PurchaseAdviceResult? {
        val current = entry ?: return null
        if (current.dirty || current.date != clock.today()) return null
        if (current.demand != demand) return null
        return current.result
    }

    fun store(demand: String?, result: PurchaseAdviceResult) {
        entry = Entry(clock.today(), demand, result, dirty = false)
    }

    /** 画像 / 记录 / 避雷 / 现货变更：仅本地标脏，待下次回到视图或手动刷新再请求。 */
    fun markDirty() {
        entry?.dirty = true
    }
}
