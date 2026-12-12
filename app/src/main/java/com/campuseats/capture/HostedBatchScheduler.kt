package com.campuseats.capture

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 托管批次的延迟触发接缝：协调器只决定何时到点，实际排程由本端口实现。
 * 单测注入假实现，直接在测试协程内同步执行待触发动作，不做真实 sleep。
 */
interface HostedBatchScheduler {

    /** 取消该来源已有待触发任务，并在 [delayMillis] 后执行 [action]。 */
    fun schedule(sourceKey: String, delayMillis: Long, action: suspend () -> Unit)

    /** 取消该来源的待触发任务。 */
    fun cancel(sourceKey: String)
}

/**
 * 生产排程：挂在进程级 Supervisor 作用域上，到期在后台协程执行批次动作。
 * 批次内的仓储读写经既有仓库接缝，失败由托管链路兜底本地规则。
 */
class CoroutineHostedBatchScheduler(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : HostedBatchScheduler {

    private val jobs = mutableMapOf<String, Job>()

    override fun schedule(sourceKey: String, delayMillis: Long, action: suspend () -> Unit) {
        jobs[sourceKey]?.cancel()
        jobs[sourceKey] = scope.launch {
            delay(delayMillis)
            action()
        }
    }

    override fun cancel(sourceKey: String) {
        jobs.remove(sourceKey)?.cancel()
    }
}
