package com.campuseats.capture

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 持久化收件箱的消费扫描调度接缝（ADR-0017）：隔离系统后台调度，单测注入同步假实现，
 * 不在 Robolectric 测试里依赖真实协程时序或系统 WorkManager 约束。
 *
 * 生产实现以前台防抖协程为主；系统后台约束兜底（网络可达的 WorkManager 任务）预留接缝，
 * 后续接入时只替换本端口实现，不改消费段编排。
 */
interface DurableInboxScheduler {

    /** 入队 / 到点 / 重试后触发一次消费扫描；[delayMillis] 内做防抖延迟。 */
    fun scheduleScan(delayMillis: Long)

    /** 进程启动恢复：悬挂批次已由仓储重置，触发首轮消费扫描。 */
    fun recoverAndSchedule()
}

/**
 * 生产防抖扫描：挂在进程级 Supervisor 作用域上，到期在后台协程执行一次扫描动作。
 * 重复入队只保留最近一次防抖任务，避免连发消息触发密集扫描。
 */
class CoroutineDurableInboxScheduler(
    private val scanAction: suspend () -> Unit,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : DurableInboxScheduler {

    private var scanJob: Job? = null

    override fun scheduleScan(delayMillis: Long) {
        scanJob?.cancel()
        scanJob = scope.launch {
            delay(delayMillis)
            scanAction()
        }
    }

    override fun recoverAndSchedule() {
        scheduleScan(RECOVER_SCAN_DEBOUNCE_MILLIS)
    }

    companion object {
        /** 重启恢复后首轮扫描的短防抖，让启动期其它装配先落定。 */
        const val RECOVER_SCAN_DEBOUNCE_MILLIS: Long = 1_000L
    }
}
