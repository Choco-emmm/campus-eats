package com.campuseats.core

import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MerchantProfile

enum class ChannelLaunchStatus {
    OPENED_DIRECT_LINK,
    COPIED_AND_LAUNCHED_APP,
    COPIED_APP_NOT_INSTALLED,
    COPIED_ONLY,
    FAILED,
}

data class ChannelLaunchOutcome(
    val status: ChannelLaunchStatus,
    val message: String,
)

class ChannelLauncher(
    private val port: ExternalLaunchPort,
) {
    fun launchPreferred(profile: MerchantProfile): ChannelLaunchOutcome {
        val preferred = profile.preferredChannel
            ?: return ChannelLaunchOutcome(ChannelLaunchStatus.FAILED, LaunchCopy.MISSING_PREFERRED_CHANNEL)
        return launch(preferred, merchantName = profile.merchant.name)
    }

    fun launchNoteUrl(noteUrl: String): ChannelLaunchOutcome {
        val target = noteUrl.trim()
        if (target.isEmpty()) {
            return ChannelLaunchOutcome(ChannelLaunchStatus.FAILED, LaunchCopy.EMPTY_NOTE_URL)
        }
        return launchUrlOrCopy(target, LaunchCopy.NOTE_URL_LABEL)
    }

    fun launch(entry: ChannelEntry, merchantName: String? = null): ChannelLaunchOutcome {
        val target = entry.rawTarget.trim()
        if (target.isEmpty()) {
            return ChannelLaunchOutcome(ChannelLaunchStatus.FAILED, LaunchCopy.EMPTY_CHANNEL_TARGET)
        }

        return when (entry.platform) {
            ChannelPlatform.MEITUAN -> launchMeituan(target, merchantName, entry.label)
            ChannelPlatform.TAOBAO_SHANGOU -> launchTaobao(target, merchantName, entry.label)
            ChannelPlatform.WEIDIAN -> launchWeidian(target)
            ChannelPlatform.WECHAT_GROUP,
            ChannelPlatform.WECHAT_MINI_PROGRAM,
            ChannelPlatform.KUAITUANTUAN,
            ChannelPlatform.QUNJIELONG,
            -> launchWechat(target)
            ChannelPlatform.CUSTOM_LINK -> launchUrlOrCopy(
                target = target,
                label = entry.label.ifBlank { LaunchCopy.FALLBACK_CUSTOM_LABEL },
            )
        }
    }

    /**
     * 美团不支持剪贴板口令识别，内置 H5 桥接页又缺定位权限导致无法下单，
     * 因此所有非直达协议的入口统一降级为「复制商家店名 + 唤起美团原生 App」。
     */
    private fun launchMeituan(target: String, merchantName: String?, label: String): ChannelLaunchOutcome {
        val appName = ChannelPlatform.MEITUAN.displayName
        if (PlatformSchemes.isMeituanDirectUri(target)) {
            return openDirectOrFail(target, PlatformPackages.MEITUAN, appName)
        }
        val storeName = merchantName?.trim()?.takeIf { it.isNotEmpty() }
            ?: label.trim().takeIf { it.isNotEmpty() && it != appName }
        val text = storeName ?: target
        return copyAndLaunchApp(
            label = LaunchCopy.MEITUAN_STORE_LABEL,
            text = text,
            packageName = PlatformPackages.MEITUAN,
            appName = appName,
            launchedMessage = LaunchCopy.copiedMeituanStoreHint(text),
        )
    }

    /**
     * 淘宝优先级：直达协议 > 口令/分享原文/链接（复制后唤起淘宝原生口令弹窗）> 纯店名（复制店名搜索）。
     */
    private fun launchTaobao(target: String, merchantName: String?, label: String): ChannelLaunchOutcome {
        val appName = LaunchCopy.TAOBAO_APP_NAME
        if (PlatformSchemes.isTaobaoDirectUri(target)) {
            return openDirectOrFail(target, PlatformPackages.TAOBAO, appName)
        }
        if (!port.isAppInstalled(PlatformPackages.TAOBAO)) {
            return if (PlatformSchemes.isHttpUrl(target)) {
                openInBrowser(target, appName)
            } else {
                copyAndLaunchApp(
                    label = LaunchCopy.TAOBAO_CODE_LABEL,
                    text = target,
                    packageName = PlatformPackages.TAOBAO,
                    appName = appName,
                )
            }
        }
        if (PlatformSchemes.isHttpUrl(target)) {
            return copyAndLaunchApp(
                label = LaunchCopy.TAOBAO_LINK_LABEL,
                text = target,
                packageName = PlatformPackages.TAOBAO,
                appName = appName,
                launchedMessage = LaunchCopy.copiedTaobaoShareHint(LaunchCopy.TAOBAO_LINK_LABEL),
            )
        }
        val looksLikeShareCode = target.contains("￥") || target.contains("淘口令") || target.startsWith("【")
        val storeName = merchantName?.trim()?.takeIf { it.isNotEmpty() }
            ?: label.trim().takeIf { it.isNotEmpty() && it != ChannelPlatform.TAOBAO_SHANGOU.displayName }
        val text = if (looksLikeShareCode) target else (storeName ?: target)
        return copyAndLaunchApp(
            label = LaunchCopy.TAOBAO_CODE_LABEL,
            text = text,
            packageName = PlatformPackages.TAOBAO,
            appName = appName,
            launchedMessage = if (looksLikeShareCode) {
                LaunchCopy.copiedAndOpening(LaunchCopy.TAOBAO_CODE_LABEL, appName)
            } else {
                LaunchCopy.copiedTaobaoStoreHint(text)
            },
        )
    }

    private fun launchWeidian(target: String): ChannelLaunchOutcome {
        val appName = ChannelPlatform.WEIDIAN.displayName
        val openableLink = PlatformSchemes.isHttpUrl(target) || PlatformSchemes.isWeidianDirectUri(target)
        if (!openableLink) return copyAndLaunchWeidian(target, appName)

        if (!port.isAppInstalled(PlatformPackages.WEIDIAN)) {
            return if (PlatformSchemes.isHttpUrl(target)) {
                openInBrowser(target, appName)
            } else {
                copyAndLaunchWeidian(target, appName)
            }
        }
        return when (port.openUri(target, PlatformPackages.WEIDIAN)) {
            LaunchAttemptResult.LAUNCHED -> opened(appName)
            else -> copyAndLaunchWeidian(target, appName)
        }
    }

    private fun copyAndLaunchWeidian(target: String, appName: String): ChannelLaunchOutcome =
        copyAndLaunchApp(
            label = LaunchCopy.WEIDIAN_ENTRY_LABEL,
            text = target,
            packageName = PlatformPackages.WEIDIAN,
            appName = appName,
        )

    /**
     * 微信系入口按目标形态分三路：`weixin://` 直达小程序，`wxaurl.cn` 交给浏览器官方中转，
     * 其余（小程序口令、群名、小程序名）只能复制后拉起微信并在气泡里给出粘贴指引。
     */
    private fun launchWechat(target: String): ChannelLaunchOutcome {
        return when {
            PlatformSchemes.isWeixinScheme(target) -> openOrCopyAndLaunch(
                uri = target,
                targetPackage = PlatformPackages.WECHAT,
                appName = LaunchCopy.WECHAT_APP_NAME,
                copyLabel = LaunchCopy.WECHAT_ENTRY_LABEL,
            )
            PlatformSchemes.isWechatBridgeUrl(target) -> openInBrowser(target, LaunchCopy.WECHAT_APP_NAME)
            PlatformSchemes.isWechatMiniProgramToken(target) -> copyAndLaunchApp(
                label = LaunchCopy.MINI_PROGRAM_TOKEN_LABEL,
                text = target,
                packageName = PlatformPackages.WECHAT,
                appName = LaunchCopy.WECHAT_APP_NAME,
                launchedMessage = LaunchCopy.MINI_PROGRAM_TOKEN_COPIED,
            )
            PlatformSchemes.isHttpUrl(target) -> openInBrowser(target, LaunchCopy.WECHAT_APP_NAME)
            else -> copyAndLaunchApp(
                label = LaunchCopy.WECHAT_GROUP_LABEL,
                text = target,
                packageName = PlatformPackages.WECHAT,
                appName = LaunchCopy.WECHAT_APP_NAME,
                launchedMessage = LaunchCopy.copiedWechatSearchHint(target),
            )
        }
    }

    private fun launchUrlOrCopy(target: String, label: String): ChannelLaunchOutcome {
        return if (PlatformSchemes.hasAnyScheme(target)) {
            openDirectOrFail(target, null, label)
        } else {
            port.copyToClipboard(label, target)
            ChannelLaunchOutcome(ChannelLaunchStatus.COPIED_ONLY, LaunchCopy.copiedToClipboard(label))
        }
    }

    /**
     * 先用 App 内嵌容器协议打开 HTTPS 链接；协议不可用时复制链接并拉起 App，
     * 只有对应 App 未安装时才降级到系统浏览器。
     */
    private fun openOrCopyAndLaunch(
        uri: String,
        targetPackage: String,
        appName: String,
        copyLabel: String,
    ): ChannelLaunchOutcome {
        if (port.openUri(uri, targetPackage) == LaunchAttemptResult.LAUNCHED) {
            return opened(appName)
        }
        return copyAndLaunchApp(
            label = copyLabel,
            text = uri,
            packageName = targetPackage,
            appName = appName,
        )
    }

    private fun openInBrowser(url: String, label: String): ChannelLaunchOutcome {
        if (port.openUri(url, null) == LaunchAttemptResult.LAUNCHED) {
            return opened(label)
        }
        port.copyToClipboard(label, url)
        return ChannelLaunchOutcome(
            ChannelLaunchStatus.COPIED_ONLY,
            LaunchCopy.directOpenFallback(label),
        )
    }

    private fun openDirectOrFail(uri: String, targetPackage: String?, label: String): ChannelLaunchOutcome {
        return when (port.openUri(uri, targetPackage)) {
            LaunchAttemptResult.LAUNCHED -> opened(label)
            else -> {
                port.copyToClipboard(label, uri)
                ChannelLaunchOutcome(ChannelLaunchStatus.COPIED_ONLY, LaunchCopy.directOpenFallback(label))
            }
        }
    }

    private fun copyAndLaunchApp(
        label: String,
        text: String,
        packageName: String,
        appName: String,
        launchedMessage: String = LaunchCopy.copiedAndOpening(label, appName),
    ): ChannelLaunchOutcome {
        port.copyToClipboard(label, text)
        return when (port.launchApp(packageName)) {
            LaunchAttemptResult.LAUNCHED -> ChannelLaunchOutcome(
                ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP,
                launchedMessage,
            )
            LaunchAttemptResult.APP_NOT_INSTALLED -> ChannelLaunchOutcome(
                ChannelLaunchStatus.COPIED_APP_NOT_INSTALLED,
                LaunchCopy.copiedMissingApp(label, appName),
            )
            else -> ChannelLaunchOutcome(
                ChannelLaunchStatus.COPIED_ONLY,
                LaunchCopy.copiedManualOpen(label, appName),
            )
        }
    }

    private fun opened(label: String): ChannelLaunchOutcome =
        ChannelLaunchOutcome(ChannelLaunchStatus.OPENED_DIRECT_LINK, LaunchCopy.opening(label))
}
