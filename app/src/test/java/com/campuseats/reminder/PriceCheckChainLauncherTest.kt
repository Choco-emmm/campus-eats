package com.campuseats.reminder

import com.campuseats.core.ChannelLaunchStatus
import com.campuseats.core.ChannelLauncher
import com.campuseats.core.PlatformPackages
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
        val gaps = mutableListOf<Long>()
        val chain = PriceCheckChainLauncher(launcher = ChannelLauncher(port), sleeper = { gaps += it })

        val targets = listOf(profile("m-a", "甜品商家A"), profile("m-b", "商家X"), profile("m-c", "商家Y"))
        // 勾选「下次不再提示」后恢复直跳，三家按顺序唤起美团 App。
        val outcomes = chain.launchChain(targets, skipGuide = true)

        // 美团不再走 H5 桥接：复制店名并唤起美团 App。
        assertThat(port.openedUris).isEmpty()
        assertThat(port.clipboardCopies.map { it.text })
            .containsExactly("甜品商家A", "商家X", "商家Y").inOrder()
        assertThat(port.launchedPackages)
            .containsExactly(PlatformPackages.MEITUAN, PlatformPackages.MEITUAN, PlatformPackages.MEITUAN)
            .inOrder()
        assertThat(outcomes).hasSize(3)
        assertThat(outcomes.all { it.status == ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP }).isTrue()
        assertThat(gaps).containsExactly(3_000L, 3_000L).inOrder()
    }

    @Test
    fun launchChain_singleTargetDoesNotSleepAndEmptyListIsNoOp() = runTest {
        val port = FakeExternalLaunchPort()
        val gaps = mutableListOf<Long>()
        val chain = PriceCheckChainLauncher(ChannelLauncher(port), sleeper = { gaps += it })

        val single = chain.launchChain(listOf(profile("m-a", "甜品商家A")), skipGuide = true)
        val empty = chain.launchChain(emptyList())

        assertThat(single).hasSize(1)
        assertThat(empty).isEmpty()
        assertThat(gaps).isEmpty()
        assertThat(port.launchedPackages).hasSize(1)
    }

    @Test
    fun launchChain_reportsMerchantWithoutChannelAsFailureButKeepsGoing() = runTest {
        val port = FakeExternalLaunchPort()
        val chain = PriceCheckChainLauncher(ChannelLauncher(port), sleeper = { })
        val noChannel = profile("m-b", "商家X").copy(channels = emptyList())

        val outcomes = chain.launchChain(listOf(profile("m-a", "甜品商家A"), noChannel), skipGuide = true)

        assertThat(outcomes.map { it.status }).containsExactly(
            ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP,
            ChannelLaunchStatus.FAILED,
        ).inOrder()
    }

    @Test
    fun launchChain_stopsAtFirstGuideRequiredTargetWithoutDirectJump() = runTest {
        val port = FakeExternalLaunchPort()
        val gaps = mutableListOf<Long>()
        val chain = PriceCheckChainLauncher(launcher = ChannelLauncher(port), sleeper = { gaps += it })

        val targets = listOf(profile("m-a", "甜品商家A"), profile("m-b", "商家X"), profile("m-c", "商家Y"))
        val outcomes = chain.launchChain(targets)

        // 未勾选「下次不再提示」：首个需引导渠道停在待确认，其余目标本轮不拉起、不等待。
        assertThat(outcomes).hasSize(1)
        assertThat(outcomes.single().status).isEqualTo(ChannelLaunchStatus.AWAITING_CONFIRMATION)
        assertThat(outcomes.single().guide).isNotNull()
        assertThat(port.launchedPackages).isEmpty()
        assertThat(port.clipboardCopies).hasSize(1)
        assertThat(gaps).isEmpty()
    }
}
