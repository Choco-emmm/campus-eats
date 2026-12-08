package com.campuseats.core

import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.testutil.FakeExternalLaunchPort
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class ChannelLauncherTest {

    private lateinit var port: FakeExternalLaunchPort
    private lateinit var launcher: ChannelLauncher

    @Before
    fun setUp() {
        port = FakeExternalLaunchPort()
        launcher = ChannelLauncher(port)
    }

    @Test
    fun meituanHttpsLink_opensThroughMeituanInAppContainerBridge() {
        val entry = sampleEntry(ChannelPlatform.MEITUAN, "https://dpurl.cn/demo123")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(outcome.message).isEqualTo("正在打开美团")
        assertThat(port.openedUris).containsExactly(
            FakeExternalLaunchPort.OpenedUri(
                PlatformSchemes.buildMeituanH5BridgeUri(encoded("https://dpurl.cn/demo123")),
                null,
            )
        )
    }

    @Test
    fun meituanBridgeUnavailable_whileAppInstalled_copiesLinkAndLaunchesApp() {
        port.unhandledSchemes.add("imeituan")
        val entry = sampleEntry(ChannelPlatform.MEITUAN, "https://dpurl.cn/demo123")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(outcome.message).isEqualTo("已复制美团链接，正在打开美团")
        assertThat(port.clipboardCopies.map { it.text }).containsExactly("https://dpurl.cn/demo123")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.MEITUAN)
    }

    @Test
    fun meituanAppMissing_fallsBackToSystemBrowser() {
        port.installedPackages.remove(PlatformPackages.MEITUAN)
        val entry = sampleEntry(ChannelPlatform.MEITUAN, "https://dpurl.cn/demo123")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris.last())
            .isEqualTo(FakeExternalLaunchPort.OpenedUri("https://dpurl.cn/demo123", null))
    }

    @Test
    fun meituanShareCode_copiesCodeAndLaunchesMeituanApp() {
        val entry = sampleEntry(ChannelPlatform.MEITUAN, "【美团】甜品商家A 双拼套餐")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(port.clipboardCopies.first().text).isEqualTo("【美团】甜品商家A 双拼套餐")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.MEITUAN)
    }

    @Test
    fun taobaoHttpsUrl_opensThroughTbopenBridge() {
        val entry = sampleEntry(ChannelPlatform.TAOBAO_SHANGOU, "https://m.tb.cn/h.demo1")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris.first().uri)
            .isEqualTo(PlatformSchemes.buildTaobaoH5BridgeUri(encoded("https://m.tb.cn/h.demo1")))
        assertThat(port.openedUris.first().targetPackage).isNull()
    }

    @Test
    fun taobaoBridgeUnavailable_whileAppInstalled_copiesLinkAndLaunchesApp() {
        port.unhandledSchemes.add("tbopen")
        val entry = sampleEntry(ChannelPlatform.TAOBAO_SHANGOU, "https://m.tb.cn/h.demo1")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(outcome.message).isEqualTo("已复制淘宝链接，正在打开淘宝")
        assertThat(port.clipboardCopies.map { it.text }).containsExactly("https://m.tb.cn/h.demo1")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.TAOBAO)
    }

    @Test
    fun taobaoAppMissing_fallsBackToSystemBrowser() {
        port.installedPackages.remove(PlatformPackages.TAOBAO)
        val entry = sampleEntry(ChannelPlatform.TAOBAO_SHANGOU, "https://m.tb.cn/h.demo1")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris.last())
            .isEqualTo(FakeExternalLaunchPort.OpenedUri("https://m.tb.cn/h.demo1", null))
    }

    @Test
    fun taobaoShareCode_copiesCodeAndLaunchesTaobaoApp() {
        val entry = sampleEntry(ChannelPlatform.TAOBAO_SHANGOU, "￥DEMO_TB_CODE￥")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(port.clipboardCopies.first().text).isEqualTo("￥DEMO_TB_CODE￥")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.TAOBAO)
    }

    @Test
    fun weidianHttpsUrl_opensDirectlyInsideWeidianApp() {
        val entry = sampleEntry(ChannelPlatform.WEIDIAN, "https://weidian.com/?userid=10001")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(outcome.message).isEqualTo("正在打开微店")
        assertThat(port.openedUris).containsExactly(
            FakeExternalLaunchPort.OpenedUri("https://weidian.com/?userid=10001", PlatformPackages.WEIDIAN)
        )
    }

    @Test
    fun weidianAppInstalledButCannotHandleLink_copiesLinkAndLaunchesApp() {
        port.packagesMissingUriHandler.add(PlatformPackages.WEIDIAN)
        val entry = sampleEntry(ChannelPlatform.WEIDIAN, "https://weidian.com/?userid=10001")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(outcome.message).isEqualTo("已复制微店入口，正在打开微店")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.WEIDIAN)
    }

    @Test
    fun weidianAppMissing_fallsBackToSystemBrowser() {
        port.installedPackages.remove(PlatformPackages.WEIDIAN)
        val entry = sampleEntry(ChannelPlatform.WEIDIAN, "https://weidian.com/?userid=10001")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris.last())
            .isEqualTo(FakeExternalLaunchPort.OpenedUri("https://weidian.com/?userid=10001", null))
    }

    @Test
    fun weixinScheme_opensMiniProgramDirectlyInWeChat() {
        val entry = sampleEntry(ChannelPlatform.WECHAT_MINI_PROGRAM, "weixin://dl/business/?t=DemoT")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(outcome.message).isEqualTo("正在打开微信")
        assertThat(port.openedUris).containsExactly(
            FakeExternalLaunchPort.OpenedUri("weixin://dl/business/?t=DemoT", PlatformPackages.WECHAT)
        )
    }

    @Test
    fun wechatBridgeUrl_opensThroughBrowserSoTencentLandingPageHandsOff() {
        val entry = sampleEntry(ChannelPlatform.WECHAT_MINI_PROGRAM, "https://wxaurl.cn/demoBridge")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris).containsExactly(
            FakeExternalLaunchPort.OpenedUri("https://wxaurl.cn/demoBridge", null)
        )
        assertThat(port.clipboardCopies).isEmpty()
    }

    @Test
    fun miniProgramToken_copiesTokenAndLaunchesWeChatWithPasteHint() {
        val entry = sampleEntry(ChannelPlatform.WECHAT_MINI_PROGRAM, "#小程序://快团团/demo")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(outcome.message).isEqualTo("已复制小程序口令，在微信聊天框粘贴发送即可点击进入")
        assertThat(port.clipboardCopies.last().text).isEqualTo("#小程序://快团团/demo")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.WECHAT)
    }

    @Test
    fun wechatGroupName_copiesNameAndLaunchesWeChatWithSearchHint() {
        val entry = sampleEntry(ChannelPlatform.WECHAT_GROUP, "校园团餐群A")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(outcome.message).isEqualTo("已复制「校园团餐群A」，请在微信顶部搜索粘贴")
        assertThat(port.clipboardCopies.last().text).isEqualTo("校园团餐群A")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.WECHAT)
    }

    @Test
    fun wechatMissing_reportsCopiedAppNotInstalled() {
        port.installedPackages.remove(PlatformPackages.WECHAT)
        val entry = sampleEntry(ChannelPlatform.WECHAT_MINI_PROGRAM, "#小程序://快团团/demo")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_APP_NOT_INSTALLED)
        assertThat(outcome.message).isEqualTo("已复制小程序口令，未检测到微信")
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

    private fun encoded(url: String): String = URLEncoder.encode(url, StandardCharsets.UTF_8.name())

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
