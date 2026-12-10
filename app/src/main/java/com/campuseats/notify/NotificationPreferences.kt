package com.campuseats.notify

import com.campuseats.parser.LocalCaptureRules
import com.campuseats.storage.UserPreferences

/** DataStore 偏好 → 渠道策略使用的本地捕获策略快照。 */
fun UserPreferences.toNotificationPolicy(): NotificationPolicy = NotificationPolicy(
    ignoredSources = ignoredSources,
)

/** DataStore 偏好 → 通知健康卡展示的元数据快照。 */
fun UserPreferences.toNotificationHealthStatus(): NotificationHealthStatus = NotificationHealthStatus(
    lastNotifiedEpochMillis = lastNotifyHealthEpochMillis,
    sourceAppPackage = lastNotifyHealthSourceApp,
    bodyLength = lastNotifyHealthBodyLength,
    titlePresent = lastNotifyHealthTitlePresent,
    bodyPresent = lastNotifyHealthBodyPresent,
)

/** DataStore 偏好 → 本地规则识别使用的词表（三类词的自定义增删 + 内置词停用）。 */
fun UserPreferences.toLocalCaptureRules(): LocalCaptureRules = LocalCaptureRules(
    extraOpenKeywords = customOpenKeywords,
    extraStopKeywords = customStopKeywords,
    extraIgnoreKeywords = customIgnoreKeywords,
    disabledBuiltInOpen = disabledBuiltInOpenKeywords,
    disabledBuiltInStop = disabledBuiltInStopKeywords,
    disabledBuiltInNoise = disabledBuiltInNoiseKeywords,
)
