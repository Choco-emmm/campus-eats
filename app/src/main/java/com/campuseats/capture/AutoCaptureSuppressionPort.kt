package com.campuseats.capture

/**
 * 自动建场一次性抑制端口：删除自动建出的场次后，对同一场次身份抑制一次自动重建，
 * 避免下一条消息把刚删掉的场次建回来。载体为本地偏好，不新增 Room 列。
 */
interface AutoCaptureSuppressionPort {
    /** 记下被删除场次的身份键；后续一次同身份消息不再自动建场。 */
    suspend fun suppressSession(sessionKey: String)

    /** 命中即一次性释放：返回 true 表示该身份此前被抑制过。 */
    suspend fun consumeSuppression(sessionKey: String): Boolean
}

/** 测试 / 装配兜底：不记录也不命中任何抑制。 */
object NoOpAutoCaptureSuppressionPort : AutoCaptureSuppressionPort {
    override suspend fun suppressSession(sessionKey: String) = Unit
    override suspend fun consumeSuppression(sessionKey: String): Boolean = false
}
