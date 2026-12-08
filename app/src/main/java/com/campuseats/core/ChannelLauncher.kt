package com.campuseats.core

import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MerchantProfile
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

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
        return launch(preferred)
    }

    fun launchNoteUrl(noteUrl: String): ChannelLaunchOutcome {
        val target = noteUrl.trim()
        if (target.isEmpty()) {
            return ChannelLaunchOutcome(ChannelLaunchStatus.FAILED, LaunchCopy.EMPTY_NOTE_URL)
        }
        return launchUrlOrCopy(target, LaunchCopy.NOTE_URL_LABEL)
    }

    fun launch(entry: ChannelEntry): ChannelLaunchOutcome {
        val target = entry.rawTarget.trim()
        if (target.isEmpty()) {
            return ChannelLaunchOutcome(ChannelLaunchStatus.FAILED, LaunchCopy.EMPTY_CHANNEL_TARGET)
        }

        return when (entry.platform) {
            ChannelPlatform.MEITUAN -> launchMeituan(target)
            ChannelPlatform.TAOBAO_SHANGOU -> launchTaobao(target)
            ChannelPlatform.WEIDIAN -> launchWeidian(target)
            ChannelPlatform.WECHAT_GROUP -> copyAndLaunchApp(
                label = LaunchCopy.WECHAT_GROUP_LABEL,
                text = target,
                packageName = PlatformPackages.WECHAT,
                appName = LaunchCopy.WECHAT_APP_NAME,
            )
            ChannelPlatform.KUAITUANTUAN,
            ChannelPlatform.QUNJIELONG,
            -> launchMiniProgram(entry.platform.displayName, target)
            ChannelPlatform.CUSTOM_LINK -> launchUrlOrCopy(
                target = target,
                label = entry.label.ifBlank { LaunchCopy.FALLBACK_CUSTOM_LABEL },
            )
        }
    }

    private fun launchMeituan(target: String): ChannelLaunchOutcome {
        val label = ChannelPlatform.MEITUAN.displayName
        return when {
            PlatformSchemes.isMeituanDirectUri(target) -> openDirectOrFail(target, null, label)
            PlatformSchemes.isHttpUrl(target) -> {
                val appResult = port.openUri(target, PlatformPackages.MEITUAN)
                if (appResult == LaunchAttemptResult.LAUNCHED) {
                    ChannelLaunchOutcome(ChannelLaunchStatus.OPENED_DIRECT_LINK, LaunchCopy.opening(label))
                } else {
                    openDirectOrFail(target, null, LaunchCopy.MEITUAN_LINK_LABEL)
                }
            }
            else -> copyAndLaunchApp(
                label = LaunchCopy.MEITUAN_CODE_LABEL,
                text = target,
                packageName = PlatformPackages.MEITUAN,
                appName = label,
            )
        }
    }

    private fun launchTaobao(target: String): ChannelLaunchOutcome {
        val label = ChannelPlatform.TAOBAO_SHANGOU.displayName
        return when {
            PlatformSchemes.isTaobaoDirectUri(target) -> openDirectOrFail(target, null, label)
            PlatformSchemes.isHttpUrl(target) -> {
                val encoded = URLEncoder.encode(target, StandardCharsets.UTF_8.name())
                val bridgeUri = PlatformSchemes.buildTaobaoH5BridgeUri(encoded)
                val bridgeResult = port.openUri(bridgeUri, null)
                if (bridgeResult == LaunchAttemptResult.LAUNCHED) {
                    ChannelLaunchOutcome(ChannelLaunchStatus.OPENED_DIRECT_LINK, LaunchCopy.opening(label))
                } else {
                    openDirectOrFail(target, null, LaunchCopy.TAOBAO_LINK_LABEL)
                }
            }
            else -> copyAndLaunchApp(
                label = LaunchCopy.TAOBAO_CODE_LABEL,
                text = target,
                packageName = PlatformPackages.TAOBAO,
                appName = LaunchCopy.TAOBAO_APP_NAME,
            )
        }
    }

    private fun launchWeidian(target: String): ChannelLaunchOutcome {
        val label = ChannelPlatform.WEIDIAN.displayName
        return if (PlatformSchemes.isHttpUrl(target) || PlatformSchemes.isWeidianDirectUri(target)) {
            openDirectOrFail(target, null, label)
        } else {
            copyAndLaunchApp(
                label = LaunchCopy.WEIDIAN_ENTRY_LABEL,
                text = target,
                packageName = PlatformPackages.WEIDIAN,
                appName = label,
            )
        }
    }

    private fun launchMiniProgram(platformName: String, target: String): ChannelLaunchOutcome {
        return if (PlatformSchemes.isHttpUrl(target)) {
            openDirectOrFail(target, null, platformName)
        } else {
            copyAndLaunchApp(
                label = LaunchCopy.shareCodeLabel(platformName),
                text = target,
                packageName = PlatformPackages.WECHAT,
                appName = LaunchCopy.WECHAT_APP_NAME,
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

    private fun openDirectOrFail(uri: String, targetPackage: String?, label: String): ChannelLaunchOutcome {
        return when (port.openUri(uri, targetPackage)) {
            LaunchAttemptResult.LAUNCHED ->
                ChannelLaunchOutcome(ChannelLaunchStatus.OPENED_DIRECT_LINK, LaunchCopy.opening(label))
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
    ): ChannelLaunchOutcome {
        port.copyToClipboard(label, text)
        return when (port.launchApp(packageName)) {
            LaunchAttemptResult.LAUNCHED -> ChannelLaunchOutcome(
                ChannelLaunchStatus.COPIED_AND_LAUNCHED_APP,
                LaunchCopy.copiedAndOpening(label, appName),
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
}
