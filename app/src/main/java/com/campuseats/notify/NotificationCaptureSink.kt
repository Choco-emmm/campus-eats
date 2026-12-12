package com.campuseats.notify

import com.campuseats.capture.GroupBuyCaptureOutcome

/** 托管批次内的单条消息快照：消费段从持久化收件箱取出后原样回喂托管执行链路。 */
data class HostedBatchMessage(
    val id: String,
    val text: String,
    val epochMillis: Long,
    val channelTarget: String?,
    val isOwnMessage: Boolean,
)

/** 一次托管批次：本次待处理新消息 + 窗口内历史上下文（ADR-0017 来源级滑动窗口）。 */
data class HostedBatchRequest(
    val sourceKey: String,
    val current: List<HostedBatchMessage>,
    val history: List<HostedBatchMessage>,
)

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

    /**
     * 托管批次落地：按来源聚合本次新消息与滑动上下文，单次执行 `actions[]` 多动作。
     * 默认忽略；生产实现组装画像、进行中活动摘要并顺序落地动作。
     */
    suspend fun ingestHostedBatch(request: HostedBatchRequest): GroupBuyCaptureOutcome =
        GroupBuyCaptureOutcome.Ignored
}
