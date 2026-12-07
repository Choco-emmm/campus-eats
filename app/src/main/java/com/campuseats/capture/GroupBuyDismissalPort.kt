package com.campuseats.capture

/**
 * 活动撤回接缝（Spec #17）：停接 / 处置流转 / 删除后，撤回尚未触发的闹钟并删除已同步日历事件。
 *
 * 捕获编排只依赖本纯 Kotlin 接口，不直接触碰 Android 闹钟 / 日历；
 * 落地实现由 `core/AppContainer` 装配到 `reminder/GroupBuyReminderScheduler`，单测可注入 Fake 断言。
 */
interface GroupBuyDismissalPort {
    /** 撤回指定活动的待触发提醒与日历事件。 */
    suspend fun dismissActivity(activityId: String)
}

/** 测试 / 装配兜底：不做任何撤回。 */
object NoOpGroupBuyDismissalPort : GroupBuyDismissalPort {
    override suspend fun dismissActivity(activityId: String) = Unit
}
