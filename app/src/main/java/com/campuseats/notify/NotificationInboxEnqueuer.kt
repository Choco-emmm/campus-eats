package com.campuseats.notify

import com.campuseats.storage.InboxEnqueueRequest

/**
 * 采集段入队接缝：通知编排层只依赖本端口，不直接触碰持久化收件箱仓储与消费调度。
 * 生产实现为持久化收件箱消费服务；测试可注入 Fake 验证「入队后不等网络 / 模型」。
 */
interface NotificationInboxEnqueuer {
    suspend fun enqueue(request: InboxEnqueueRequest)
}
