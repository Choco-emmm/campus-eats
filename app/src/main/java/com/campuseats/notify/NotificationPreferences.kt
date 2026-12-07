package com.campuseats.notify

import com.campuseats.storage.UserPreferences

/** DataStore 偏好 → 渠道策略使用的白名单快照。 */
fun UserPreferences.toNotificationWhitelist(): NotificationWhitelist = NotificationWhitelist(
    wechatGroupNames = wechatGroupWhitelist,
    wecomServiceNames = wecomServiceWhitelist,
    wechatServiceNoticeMiniPrograms = wechatServiceNoticeWhitelist,
    weidianMerchantNames = weidianMerchantWhitelist,
    weidianPushChannelEnabled = weidianPushChannelEnabled,
)

/** 分来源的「确认入库后自动清通知」开关。 */
fun UserPreferences.autoCleanFor(source: NotifySource): Boolean = when (source) {
    NotifySource.WECHAT_GROUP -> autoCleanWechatGroup
    NotifySource.WECHAT_SERVICE_NOTICE -> autoCleanServiceNotice
    NotifySource.WECOM_SERVICE -> autoCleanWecomService
    NotifySource.WEIDIAN -> autoCleanWeidian
}
