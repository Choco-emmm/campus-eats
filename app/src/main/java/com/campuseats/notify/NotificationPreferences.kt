package com.campuseats.notify

import com.campuseats.parser.LocalCaptureRules
import com.campuseats.storage.UserPreferences

/** DataStore 偏好 → 渠道策略使用的本地捕获策略快照。 */
fun UserPreferences.toNotificationPolicy(): NotificationPolicy = NotificationPolicy(
    ignoredSources = ignoredSources,
)

/** DataStore 偏好 → 本地规则识别使用的词表（内置默认 + 自定义触发 / 屏蔽词）。 */
fun UserPreferences.toLocalCaptureRules(): LocalCaptureRules = LocalCaptureRules(
    extraOpenKeywords = customOpenKeywords,
    extraIgnoreKeywords = customIgnoreKeywords,
)
