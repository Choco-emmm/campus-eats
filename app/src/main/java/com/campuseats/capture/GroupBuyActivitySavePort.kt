package com.campuseats.capture

/**
 * 活动保存后的提醒同步接缝：截单时间更新 / 状态变化后由编排层重排或撤销对应闹钟。
 */
interface GroupBuyActivitySavePort {
    /** 活动已落库（新建或更新），提醒编排据此重排未触发的闹钟。 */
    suspend fun onActivitySaved(activityId: String)
}

/** 测试 / 未装配环境的空实现。 */
object NoOpGroupBuyActivitySavePort : GroupBuyActivitySavePort {
    override suspend fun onActivitySaved(activityId: String) = Unit
}
