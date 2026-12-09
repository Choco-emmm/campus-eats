package com.campuseats.storage

/**
 * 临期汇总编排的现货读端口：只暴露当前临期 / 已过期批次，
 * 编排层面向本接口编程，不直接依赖仓储实现。
 */
interface PantryStockSource {
    /** 当前现货中已过期或临期的批次（无到期日条目不进入结果）。 */
    suspend fun urgentStock(): List<PantryItem>
}
