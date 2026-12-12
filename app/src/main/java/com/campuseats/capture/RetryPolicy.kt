package com.campuseats.capture

import java.io.IOException

/**
 * 消费段失败分类：断网 / 超时 / 429 限流 / 5xx 视为可退避重试；其余异常不重试，直接走超限降级。
 * 异常消息口径复用既有 L2 传输抛出的文本（`HTTP 429` / `HTTP 5xx` / 超时），不另造错误类型。
 */
internal object RetryPolicy {

    /** 是否可按指数退避重试。 */
    fun isRetryable(t: Throwable): Boolean {
        // 连接中断 / 读超时等 IO 异常（含 SocketTimeoutException）可重试。
        if (t is IOException) return true
        val message = t.message.orEmpty()
        if (message.contains("429", ignoreCase = true)) return true
        if (message.contains("HTTP 5", ignoreCase = true)) return true
        if (message.contains("timeout", ignoreCase = true)) return true
        if (message.contains("超时", ignoreCase = true)) return true
        return false
    }
}
