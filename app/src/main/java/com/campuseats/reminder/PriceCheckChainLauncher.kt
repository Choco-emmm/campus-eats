package com.campuseats.reminder

import com.campuseats.core.ChannelLaunchOutcome
import com.campuseats.core.ChannelLauncher
import com.campuseats.storage.MerchantProfile
import kotlinx.coroutines.delay

/**
 * 「查价 3 秒连跳」：按顺序逐个拉起商家的首选渠道入口，中间留出让人看清页面的时间。
 * 休眠函数可注入，单测用假实现避免真的等 3 秒。
 */
class PriceCheckChainLauncher(
    private val launcher: ChannelLauncher,
    private val gapMillis: Long = DEFAULT_GAP_MILLIS,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun launchChain(targets: List<MerchantProfile>): List<ChannelLaunchOutcome> {
        val outcomes = mutableListOf<ChannelLaunchOutcome>()
        targets.forEachIndexed { index, profile ->
            outcomes += launcher.launchPreferred(profile, skipGuide = true)
            if (index != targets.lastIndex) sleeper(gapMillis)
        }
        return outcomes
    }

    companion object {
        const val DEFAULT_GAP_MILLIS = 3_000L
    }
}
