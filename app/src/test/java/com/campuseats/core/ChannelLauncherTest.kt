package com.campuseats.core

import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.testutil.FakeExternalLaunchPort
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test

class ChannelLauncherTest {

    /** 真实淘宝整段分享文本：口令符号、短链、尾码与中文文案必须整段复制。 */
    private val taobaoSample =
        "67💲ulUK6kUQ4Oi£ https://m.tb.cn/h.jtYJsYz  HU591 我分享给你了一个超赞的内容，快来看看吧"

    private lateinit var port: FakeExternalLaunchPort
    private lateinit var launcher: ChannelLauncher

    @Before
    fun setUp() {
        port = FakeExternalLaunchPort()
        launcher = ChannelLauncher(port)
    }

    @Test
    fun meituanDirectUriStillOpensNatively() {
        val entry = sampleEntry(ChannelPlatform.MEITUAN, "imeituan://www.meituan.com/merchant?id=1")

        val outcome = launcher.launch(entry, merchantName = "甜品商家A")

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris.single().targetPackage).isEqualTo(PlatformPackages.MEITUAN)
    }

    @Test
    fun meituanStoreName_awaitsConfirmation_beforeUserConfirms() {
        val entry = sampleEntry(ChannelPlatform.MEITUAN, "https://dpurl.cn/demo123")

        val outcome = launcher.launch(entry, merchantName = "甜品商家A")

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.AWAITING_CONFIRMATION)
        assertThat(outcome.guide).isNotNull()
        val guide = outcome.guide!!
        assertThat(guide.appName).isEqualTo("美团")
        assertThat(guide.actionLabel).isEqualTo("前往美团")
        assertThat(port.clipboardCopies.map { it.text }).containsExactly("甜品商家A")
        assertThat(port.launchedPackages).isEmpty()
        assertThat(port.openedUris).isEmpty()
    }

    @Test
    fun meituanStoreName_confirmedLaunchOpensMeituan() {
        val entry = sampleEntry(ChannelPlatform.MEITUAN, "https://dpurl.cn/demo123")
        val outcome = launcher.launch(entry, merchantName = "甜品商家A")
        val guide = outcome.guide!!

        val confirmed = launcher.launchConfirmed(guide)

        assertThat(confirmed.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.MEITUAN)
    }

    @Test
    fun meituanStoreName_skipGuide_copiesAndLaunchesImmediately() {
        val entry = sampleEntry(ChannelPlatform.MEITUAN, "https://dpurl.cn/demo123")

        val outcome = launcher.launch(entry, merchantName = "甜品商家A", skipGuide = true)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(outcome.message).isEqualTo("已复制店名「甜品商家A」，正在打开美团，粘贴搜索即可直达")
        assertThat(port.clipboardCopies.map { it.text }).containsExactly("甜品商家A")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.MEITUAN)
        assertThat(port.openedUris).isEmpty()
    }

    @Test
    fun meituanAppMissing_withSkipGuide_reportsCopiedWithoutFallingIntoBrowser() {
        port.installedPackages.remove(PlatformPackages.MEITUAN)
        val entry = sampleEntry(ChannelPlatform.MEITUAN, "甜品商家A")

        val outcome = launcher.launch(entry, merchantName = "甜品商家A", skipGuide = true)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_APP_NOT_INSTALLED)
        assertThat(port.clipboardCopies.single().text).isEqualTo("甜品商家A")
        assertThat(port.openedUris).isEmpty()
    }

    @Test
    fun meituanShareText_stillCopiesStoreNameRatherThanRawCode() {
        val entry = sampleEntry(ChannelPlatform.MEITUAN, "【美团】甜品商家A 双拼套餐")

        val outcome = launcher.launch(entry, merchantName = "甜品商家A", skipGuide = true)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(port.clipboardCopies.first().text).isEqualTo("甜品商家A")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.MEITUAN)
    }

    @Test
    fun taobaoHttpsUrl_copiesShareLinkAndLaunchesTaobaoForNativePopup() {
        val entry = sampleEntry(ChannelPlatform.TAOBAO_SHANGOU, "https://m.tb.cn/h.demo1")

        val outcome = launcher.launch(entry, merchantName = "甜品商家A")

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(outcome.message).isEqualTo(LaunchCopy.TAOBAO_PASTE_HINT)
        assertThat(outcome.taobaoShareHint).isTrue()
        assertThat(port.clipboardCopies.map { it.text }).containsExactly("https://m.tb.cn/h.demo1")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.TAOBAO)
        assertThat(port.openedUris).isEmpty()
    }

    @Test
    fun taobaoWholeShareText_copiesSegmentVerbatimAndLaunchesTaobao() {
        val entry = sampleEntry(ChannelPlatform.TAOBAO_SHANGOU, taobaoSample)

        val outcome = launcher.launch(entry, merchantName = "甜品商家A")

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(outcome.message).isEqualTo(LaunchCopy.TAOBAO_PASTE_HINT)
        assertThat(outcome.taobaoShareHint).isTrue()
        assertThat(port.clipboardCopies.map { it.text }).containsExactly(taobaoSample)
        assertThat(port.clipboardCopies.single().text).contains("💲")
        assertThat(port.clipboardCopies.single().text).contains("£")
        assertThat(port.clipboardCopies.single().text).contains("HU591")
        assertThat(port.clipboardCopies.single().text)
            .contains("我分享给你了一个超赞的内容，快来看看吧")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.TAOBAO)
        assertThat(port.openedUris).isEmpty()
    }

    @Test
    fun taobaoPlainTarget_keepsRawTargetInsteadOfSubstitutingMerchantName() {
        val entry = sampleEntry(ChannelPlatform.TAOBAO_SHANGOU, "美团甜品店")

        val outcome = launcher.launch(entry, merchantName = "甜品商家A")

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(outcome.message).isEqualTo(LaunchCopy.TAOBAO_PASTE_HINT)
        assertThat(port.clipboardCopies.single().text).isEqualTo("美团甜品店")
        assertThat(port.clipboardCopies.single().text).isNotEqualTo("甜品商家A")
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
        assertThat(outcome.message).isEqualTo(LaunchCopy.TAOBAO_PASTE_HINT)
        assertThat(outcome.taobaoShareHint).isTrue()
        assertThat(port.clipboardCopies.first().text).isEqualTo("￥DEMO_TB_CODE￥")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.TAOBAO)
    }

    @Test
    fun taobaoChannels_neverRequireGuide() {
        val codeEntry = sampleEntry(ChannelPlatform.TAOBAO_SHANGOU, "￥DEMO_TB_CODE￥")
        val nameEntry = sampleEntry(ChannelPlatform.TAOBAO_SHANGOU, "美团甜品店")
        assertThat(launcher.requiresGuide(codeEntry)).isFalse()
        assertThat(launcher.requiresGuide(nameEntry)).isFalse()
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
        val entry = sampleEntry(ChannelPlatform.MINI_PROGRAM, "weixin://dl/business/?t=DemoT")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(outcome.message).isEqualTo("正在打开微信")
        assertThat(port.openedUris).containsExactly(
            FakeExternalLaunchPort.OpenedUri("weixin://dl/business/?t=DemoT", PlatformPackages.WECHAT)
        )
    }

    @Test
    fun wechatBridgeUrl_opensThroughBrowserSoTencentLandingPageHandsOff() {
        val entry = sampleEntry(ChannelPlatform.MINI_PROGRAM, "https://wxaurl.cn/demoBridge")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris).containsExactly(
            FakeExternalLaunchPort.OpenedUri("https://wxaurl.cn/demoBridge", null)
        )
        assertThat(port.clipboardCopies).isEmpty()
    }

    @Test
    fun miniProgramToken_awaitsConfirmation_beforeUserConfirms() {
        val entry = sampleEntry(ChannelPlatform.MINI_PROGRAM, "#小程序://快团团/demo")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.AWAITING_CONFIRMATION)
        val guide = outcome.guide!!
        assertThat(guide.appName).isEqualTo("微信")
        assertThat(guide.actionLabel).isEqualTo("前往微信")
        assertThat(port.clipboardCopies.last().text).isEqualTo("#小程序://快团团/demo")
        assertThat(port.launchedPackages).isEmpty()
    }

    @Test
    fun miniProgramToken_confirmedLaunchOpensWeChat() {
        val entry = sampleEntry(ChannelPlatform.MINI_PROGRAM, "#小程序://快团团/demo")
        val guide = launcher.launch(entry).guide!!

        val confirmed = launcher.launchConfirmed(guide)

        assertThat(confirmed.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.WECHAT)
    }

    @Test
    fun miniProgramToken_skipGuide_copiesTokenAndLaunchesWeChatWithPasteHint() {
        val entry = sampleEntry(ChannelPlatform.MINI_PROGRAM, "#小程序://快团团/demo")

        val outcome = launcher.launch(entry, skipGuide = true)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(outcome.message).isEqualTo("已复制小程序口令，在微信聊天框粘贴发送即可点击进入")
        assertThat(port.clipboardCopies.last().text).isEqualTo("#小程序://快团团/demo")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.WECHAT)
    }

    @Test
    fun wechatGroupName_awaitsConfirmation_beforeUserConfirms() {
        val entry = sampleEntry(ChannelPlatform.WECHAT_GROUP, "校园团餐群A")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.AWAITING_CONFIRMATION)
        val guide = outcome.guide!!
        assertThat(guide.actionLabel).isEqualTo("前往微信")
        assertThat(port.clipboardCopies.last().text).isEqualTo("校园团餐群A")
        assertThat(port.launchedPackages).isEmpty()
    }

    @Test
    fun wechatGroupName_skipGuide_copiesNameAndLaunchesWeChatWithSearchHint() {
        val entry = sampleEntry(ChannelPlatform.WECHAT_GROUP, "校园团餐群A")

        val outcome = launcher.launch(entry, skipGuide = true)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(outcome.message).isEqualTo("已复制「校园团餐群A」，请在微信顶部搜索粘贴")
        assertThat(port.clipboardCopies.last().text).isEqualTo("校园团餐群A")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.WECHAT)
    }

    @Test
    fun wechatMissing_withSkipGuide_reportsCopiedAppNotInstalled() {
        port.installedPackages.remove(PlatformPackages.WECHAT)
        val entry = sampleEntry(ChannelPlatform.MINI_PROGRAM, "#小程序://快团团/demo")

        val outcome = launcher.launch(entry, skipGuide = true)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_APP_NOT_INSTALLED)
        assertThat(outcome.message).isEqualTo("已复制小程序口令，未检测到微信")
    }

    @Test
    fun taobaoTmallLink_copiesShareLinkAndLaunchesTaobaoApp() {
        val entry = sampleEntry(ChannelPlatform.TAOBAO_TMALL, "https://detail.tmall.com/item.htm?id=1")

        val outcome = launcher.launch(entry, merchantName = "农心旗舰店")

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(outcome.message).isEqualTo(LaunchCopy.TAOBAO_PASTE_HINT)
        assertThat(port.clipboardCopies.map { it.text }).containsExactly("https://detail.tmall.com/item.htm?id=1")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.TAOBAO)
        assertThat(port.openedUris).isEmpty()
    }

    @Test
    fun jdLink_installed_copiesLinkAndLaunchesJdApp() {
        port.installedPackages.add(PlatformPackages.JD)
        val entry = sampleEntry(ChannelPlatform.JD, "https://item.jd.com/10001.html")

        val outcome = launcher.launch(entry, merchantName = "农心旗舰店")

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(outcome.message).isEqualTo("已复制电商链接，正在打开京东")
        assertThat(port.clipboardCopies.map { it.text }).containsExactly("https://item.jd.com/10001.html")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.JD)
        assertThat(port.openedUris).isEmpty()
    }

    @Test
    fun jdLink_appMissing_fallsBackToSystemBrowser() {
        port.installedPackages.remove(PlatformPackages.JD)
        val entry = sampleEntry(ChannelPlatform.JD, "https://item.jd.com/10001.html")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris.last())
            .isEqualTo(FakeExternalLaunchPort.OpenedUri("https://item.jd.com/10001.html", null))
        assertThat(port.launchedPackages).isEmpty()
    }

    @Test
    fun jdPlainNote_appMissing_reportsCopiedWithoutBrowserFallback() {
        port.installedPackages.remove(PlatformPackages.JD)
        val entry = sampleEntry(ChannelPlatform.JD, "农心辛拉面")

        val outcome = launcher.launch(entry, merchantName = "农心旗舰店")

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_APP_NOT_INSTALLED)
        assertThat(port.clipboardCopies.single().text).isEqualTo("农心辛拉面")
        assertThat(port.openedUris).isEmpty()
    }

    @Test
    fun pddStoreName_installed_copiesNameAndLaunchesPddApp() {
        port.installedPackages.add(PlatformPackages.PDD)
        val entry = sampleEntry(ChannelPlatform.PDD, "农心辛拉面五连包")

        val outcome = launcher.launch(entry, merchantName = "农心旗舰店")

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP)
        assertThat(outcome.message).isEqualTo("已复制「农心旗舰店」，正在打开拼多多，粘贴搜索即可直达")
        assertThat(port.clipboardCopies.single().text).isEqualTo("农心旗舰店")
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.PDD)
    }

    @Test
    fun offlineMarketUrl_opensInBrowserWithoutTargetAppPackage() {
        val entry = sampleEntry(ChannelPlatform.OFFLINE_MARKET, "https://example.com/nearby-store")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.OPENED_DIRECT_LINK)
        assertThat(port.openedUris)
            .containsExactly(FakeExternalLaunchPort.OpenedUri("https://example.com/nearby-store", null))
        assertThat(port.clipboardCopies).isEmpty()
        assertThat(port.launchedPackages).isEmpty()
    }

    @Test
    fun offlineMarketPlainNote_copiesOnlyAndNeverLaunchesAnApp() {
        val entry = sampleEntry(ChannelPlatform.OFFLINE_MARKET, "学校南门永辉超市")

        val outcome = launcher.launch(entry)

        assertThat(outcome.status).isEqualTo(ChannelLaunchStatus.COPIED_ONLY)
        assertThat(port.clipboardCopies.single().text).isEqualTo("学校南门永辉超市")
        assertThat(port.launchedPackages).isEmpty()
        assertThat(port.openedUris).isEmpty()
    }

    @Test
    fun newEcommerceAndOfflineChannels_neverRequireGuide() {
        val tmall = sampleEntry(ChannelPlatform.TAOBAO_TMALL, "https://detail.tmall.com/item.htm?id=1")
        val jd = sampleEntry(ChannelPlatform.JD, "农心辛拉面")
        val pdd = sampleEntry(ChannelPlatform.PDD, "农心辛拉面")
        val offline = sampleEntry(ChannelPlatform.OFFLINE_MARKET, "学校南门永辉超市")

        assertThat(launcher.requiresGuide(tmall)).isFalse()
        assertThat(launcher.requiresGuide(jd)).isFalse()
        assertThat(launcher.requiresGuide(pdd)).isFalse()
        assertThat(launcher.requiresGuide(offline)).isFalse()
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
