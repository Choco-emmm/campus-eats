package com.campuseats.notify

import com.campuseats.capture.GroupBuyCaptureOutcome

/**
 * 通知入库管线接缝：监听编排层只依赖本接口，便于在测试中替换为抛异常的 Fake，
 * 验证「写库失败时绝不清通知」红线。生产实现为 [com.campuseats.capture.GroupBuyCaptureService]。
 */
interface NotificationCaptureSink {
    suspend fun ingestNotification(
        groupKey: String,
        messageId: String,
        text: String,
        epochMillis: Long,
        channelTarget: String? = null,
        /** 消息由用户自己发出；监听链路回传前默认 false。 */
        isOwnMessage: Boolean = false,
    ): GroupBuyCaptureOutcome
}
