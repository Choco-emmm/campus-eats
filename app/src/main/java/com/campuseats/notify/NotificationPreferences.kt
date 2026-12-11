package com.campuseats.notify

import com.campuseats.storage.UserPreferences

/** DataStore 偏好 → 渠道策略使用的本地捕获策略快照。 */
fun UserPreferences.toNotificationPolicy(): NotificationPolicy = NotificationPolicy(
    ignoredSources = ignoredSources,
)
