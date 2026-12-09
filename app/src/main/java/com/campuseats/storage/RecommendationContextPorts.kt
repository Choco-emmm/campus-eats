package com.campuseats.storage

/**
 * 推荐上下文读端口：只把当前现货囤货批次暴露给编排层，
 * 编排面向本接口编程，不直接依赖仓储实现，测试可替换为 fake。
 */
interface PantryContextSource {
    /** 当前有现货的囤货条目（已耗尽批次不进入结果）。 */
    suspend fun stockPantryItems(): List<PantryItem>
}

/**
 * 推荐上下文读端口：暴露全部关注单品（含三档状态），
 * 供 AI 推荐作为补充上下文与避雷线索。
 */
interface TrackedItemContextSource {
    suspend fun trackedItems(): List<TrackedItem>
}
