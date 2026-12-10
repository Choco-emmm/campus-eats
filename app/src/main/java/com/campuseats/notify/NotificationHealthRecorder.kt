package com.campuseats.notify

import com.campuseats.storage.UserPreferencesRepository

/**
 * 通知健康元数据记录：从通知快照里只抽取时间、来源 App、正文长度与存在性标志，
 * 标题文本、正文文本、群名不离开监听管线，也不写入持久化层。
 */
class NotificationHealthRecorder(
    private val preferences: UserPreferencesRepository,
) {

    /** 记录一条通知的健康元数据；旧记录在仓储侧按 7 天窗口与最近 20 条裁剪。 */
    suspend fun record(snapshot: NotificationSnapshot) {
        val cleanedBody = resolveBodyText(snapshot).trim()
        preferences.recordNotificationHealth(
            epochMillis = snapshot.postTimeMillis,
            sourceAppPackage = snapshot.packageName,
            bodyLength = cleanedBody.length,
            titlePresent = !snapshot.title.isNullOrBlank(),
            bodyPresent = cleanedBody.isNotEmpty(),
        )
    }

    /** 清空健康卡：清空后不再展示旧的元数据。 */
    suspend fun clear() = preferences.clearNotificationHealth()

    /**
     * 正文口径：扩展长文本比基础摘要更完整时优先采用，否则回退基础摘要；
     * 标题不作为正文兜底，避免「正文为空」被标题误判为有正文。
     */
    private fun resolveBodyText(snapshot: NotificationSnapshot): String {
        val expanded = snapshot.expandedText.orEmpty()
        val base = snapshot.text.orEmpty()
        return if (expanded.trim().isNotEmpty() && expanded.trim().length > base.trim().length) {
            expanded
        } else {
            base
        }
    }
}
