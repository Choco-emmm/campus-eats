package com.campuseats.reminder

import com.campuseats.core.ChannelLaunchStatus
import com.campuseats.core.ChannelLauncher
import com.campuseats.core.PlatformSchemes
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.FakeExternalLaunchPort
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * 查价 3 秒连跳：按计划顺序拉起每家首选入口，中间留 3 秒。
 */
class PriceCheckChainLauncherTest {

    private val now = 1_760_000_000_000L

    private fun profile(id: String, name: String): MerchantProfile = MerchantProfile(
        merchant = Merchant(
            id = id,
            name = name,
            aliases = emptyList(),
            supplyMode = SupplyMode.DELIVERY,
            stance = MerchantStance.TO_EXPLORE,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        ),
        channels = listOf(
            ChannelEntry(
                id = "c-$id",
                merchantId = id,
                platform = ChannelPlatform.MEITUAN,
                label = "美团店",
                rawTarget = "https://dpurl.cn/$id",
                isPreferred = true,
                createdAtEpochMillis = now,
            )
        ),
        groups = emptyList(),
    )

    @Test
    fun launchChain_opensEveryTargetInOrderWithThreeSecondGaps() = runTest {
        val port = FakeExternalLaunchPort()
        val launcher = PriceCheckChainLauncher(ChannelLauncher(port))
        val gaps = mutableListOf<Long>()
        val chain = PriceCheckChainLauncher(launcher = ChannelLauncher(port), sleeper = { gaps += it })

        val targets = listOf(profile("m-a", "甜品商家A"), profile("m-b", "商家X"), profile("m-c", "商家Y"))
        val outcomes = chain.launchChain(targets)

        assertThat(port.openedUris.map { it.uri }).containsExactly(
            meituanBridge("https://dpurl.cn/m-a"),
            meituanBridge("https://dpurl.cn/m-b"),
            meituanBridge("https://dpurl.cn/m-c"),
        ).inOrder()
        assertThat(outcomes).hasSize(3)
        assertThat(outcomes.all { it.status == ChannelLaunchStatus.OPENED_DIRECT_LINK }).isTrue()
        assertThat(gaps).containsExactly(3_000L, 3_000L).inOrder()
    }

    private fun meituanBridge(url: String): String =
        PlatformSchemes.buildMeituanH5BridgeUri(URLEncoder.encode(url, StandardCharsets.UTF_8.name()))

    @Test
    fun launchChain_singleTargetDoesNotSleepAndEmptyListIsNoOp() = runTest {
        val port = FakeExternalLaunchPort()
        val gaps = mutableListOf<Long>()
        val chain = PriceCheckChainLauncher(ChannelLauncher(port), sleeper = { gaps += it })

        val single = chain.launchChain(listOf(profile("m-a", "甜品商家A")))
        val empty = chain.launchChain(emptyList())

        assertThat(single).hasSize(1)
        assertThat(empty).isEmpty()
        assertThat(gaps).isEmpty()
        assertThat(port.openedUris).hasSize(1)
    }

    @Test
    fun launchChain_reportsMerchantWithoutChannelAsFailureButKeepsGoing() = runTest {
        val port = FakeExternalLaunchPort()
        val chain = PriceCheckChainLauncher(ChannelLauncher(port), sleeper = { })
        val noChannel = profile("m-b", "商家X").copy(channels = emptyList())

        val outcomes = chain.launchChain(listOf(profile("m-a", "甜品商家A"), noChannel))

        assertThat(outcomes.map { it.status }).containsExactly(
            ChannelLaunchStatus.OPENED_DIRECT_LINK,
            ChannelLaunchStatus.FAILED,
        ).inOrder()
    }
}
