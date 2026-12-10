package com.campuseats.notify

import android.content.Context
import android.os.PowerManager

/**
 * 通知处理期间的 WakeLock 薄端口：编排层只依赖此接口，测试注入 Fake，
 * 不在 Robolectric 测试里依赖真实 PowerManager 时序。
 */
interface WakeLockPort {
    /** 持锁最长 [timeoutMillis] 毫秒；超时由系统自动释放。 */
    fun acquire(timeoutMillis: Long)

    /** 释放持有的 WakeLock；未持锁时调用为空操作。 */
    fun release()
}

object NoOpWakeLockPort : WakeLockPort {
    override fun acquire(timeoutMillis: Long) = Unit
    override fun release() = Unit
}

class AndroidWakeLockPort(
    context: Context,
) : WakeLockPort {

    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private var wakeLock: PowerManager.WakeLock? = null

    override fun acquire(timeoutMillis: Long) {
        releaseIfHeld()
        val manager = powerManager ?: return
        val lock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG)
        wakeLock = lock
        lock.acquire(timeoutMillis)
    }

    override fun release() {
        releaseIfHeld()
    }

    private fun releaseIfHeld() {
        wakeLock?.let { lock ->
            if (lock.isHeld) lock.release()
        }
        wakeLock = null
    }

    private companion object {
        const val TAG = "campus-eats:notify-wake-lock"
    }
}
