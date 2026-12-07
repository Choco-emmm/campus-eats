package com.campuseats.core

import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.testutil.FakeExternalLaunchPort
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test

class ChannelLauncherTest {

    private lateinit var port: FakeExternalLaunchPort
    private lateinit var launcher: ChannelLauncher

    @Before
    fun setUp() {
        port = FakeExternalLaunchPort()
        launcher = ChannelLauncher(port)
    }

    @Test
    fun meituanUrl_opensDirectlyInMeituanAndFallsBackToBrowserWhenNotInstalled() {
        val entry = sampleEntry(ChannelPlatform.MEITUAN, "https://dpurl.cn/demo123")

        val outcome = launcher.launch(entry)
        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris).containsExactly(
            FakeExternalLaunchPort.OpenedUri("https://dpurl.cn/demo123", "com.sankuai.meituan")
        )

        port.openedUris.clear()
        port.installedPackages.remove("com.sankuai.meituan")
        val fallback = launcher.launch(entry)
        assertThat(fallback.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris).containsExactly(
            FakeExternalLaunchPort.OpenedUri("https://dpurl.cn/demo123", "com.sankuai.meituan"),
            FakeExternalLaunchPort.OpenedUri("https://dpurl.cn/demo123", null),
        ).inOrder()
    }

    @Test
    fun taobaoShareCode_copiesCodeAndLaunchesTaobaoApp() {
        val entry = sampleEntry(ChannelPlatform.TAOBAO_SHANGOU, "￥DEMO_TB_CODE￥")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(port.clipboardCopies).hasSize(1)
        assertThat(port.clipboardCopies.first().text).isEqualTo("￥DEMO_TB_CODE￥")
        assertThat(port.launchedPackages).containsExactly("com.taobao.taobao")
    }

    @Test
    fun taobaoHttpsUrl_usesTbopenBridgeWithFallbackToHttps() {
        val entry = sampleEntry(ChannelPlatform.TAOBAO_SHANGOU, "https://m.tb.cn/h.demo1")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris.first().uri).startsWith(
            "tbopen://m.taobao.com/tbopen/index.html?action=ali.open.nav&module=h5&url="
        )
        assertThat(port.openedUris.first().uri).contains("https%3A%2F%2Fm.tb.cn%2Fh.demo1")

        port.openedUris.clear()
        port.installedPackages.remove("com.taobao.taobao")
        val fallback = launcher.launch(entry)
        assertThat(fallback.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris.last()).isEqualTo(
            FakeExternalLaunchPort.OpenedUri("https://m.tb.cn/h.demo1", null)
        )
    }

    @Test
    fun weidianPermanentUrl_opensDirectlyViaActionView() {
        val entry = sampleEntry(ChannelPlatform.WEIDIAN, "https://weidian.com/?userid=10001")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris).containsExactly(
            FakeExternalLaunchPort.OpenedUri("https://weidian.com/?userid=10001", null)
        )
    }

    @Test
    fun miniProgramShortLinkCopiesAndOpensWeChat_whileH5BridgeOpensDirectly() {
        val shortLink = sampleEntry(ChannelPlatform.KUAITUANTUAN, "#小程序://快团团/demo")
        val shortOutcome = launcher.launch(shortLink)

        assertThat(shortOutcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(port.clipboardCopies.last().text).isEqualTo("#小程序://快团团/demo")
        assertThat(port.launchedPackages).containsExactly("com.tencent.mm")

        val h5Bridge = sampleEntry(ChannelPlatform.QUNJIELONG, "https://wxaurl.cn/demoBridge")
        val h5Outcome = launcher.launch(h5Bridge)

        assertThat(h5Outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris).containsExactly(
            FakeExternalLaunchPort.OpenedUri("https://wxaurl.cn/demoBridge", null)
        )
    }

    @Test
    fun wechatGroup_copiesGroupNameAndLaunchesWeChat_andReportsCopiedOnlyWhenWeChatMissing() {
        val entry = sampleEntry(ChannelPlatform.WECHAT_GROUP, "校园团餐群A")

        val outcome = launcher.launch(entry)
        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(port.clipboardCopies.last().text).isEqualTo("校园团餐群A")
        assertThat(port.launchedPackages).containsExactly("com.tencent.mm")

        port.installedPackages.remove("com.tencent.mm")
        val missingAppOutcome = launcher.launch(entry)
        assertThat(missingAppOutcome.status).isEqualTo(ChannelLaunchStatus.COPIED_APP_NOT_INSTALLED)
    }

    @Test
    fun customLink_opensUrlOrCopiesPlainText() {
        val urlEntry = sampleEntry(ChannelPlatform.CUSTOM_LINK, "https://example.com/menu")
        assertThat(launcher.launch(urlEntry).status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)

        val textEntry = sampleEntry(ChannelPlatform.CUSTOM_LINK, "二食堂北门取餐")
        val textOutcome = launcher.launch(textEntry)
        assertThat(textOutcome.status).isEqualTo(ChannelLaunchStatus.COPIED_ONLY)
        assertThat(port.clipboardCopies.last().text).isEqualTo("二食堂北门取餐")
    }

    private fun sampleEntry(platform: ChannelPlatform, rawTarget: String): ChannelEntry =
        ChannelEntry(
            id = "ch-1",
            merchantId = "m-1",
            platform = platform,
            label = platform.displayName,
            rawTarget = rawTarget,
            isPreferred = true,
            createdAtEpochMillis = 1L,
        )
}
