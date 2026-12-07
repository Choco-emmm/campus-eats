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

/**
 * Coordinates launching a merchant's 渠道入口 via the thin ExternalLaunchPort seam.
 * Strategy matches the researched platform guidelines (Meituan / Taobao / Weidian / WeChat).
 */
class ChannelLauncher(
    private val port: ExternalLaunchPort,
) {
    fun launchPreferred(profile: MerchantProfile): ChannelLaunchOutcome {
        val preferred = profile.preferredChannel
            ?: return ChannelLaunchOutcome(ChannelLaunchStatus.FAILED, "该商家尚未配置渠道入口")
        return launch(preferred)
    }

    fun launchNoteUrl(noteUrl: String): ChannelLaunchOutcome {
        val target = noteUrl.trim()
        if (target.isEmpty()) {
            return ChannelLaunchOutcome(ChannelLaunchStatus.FAILED, "备注外链为空")
        }
        return launchUrlOrCopy(target, "备注外链")
    }

    fun launch(entry: ChannelEntry): ChannelLaunchOutcome {
        val target = entry.rawTarget.trim()
        if (target.isEmpty()) {
            return ChannelLaunchOutcome(ChannelLaunchStatus.FAILED, "渠道入口内容为空")
        }

        return when (entry.platform) {
            ChannelPlatform.MEITUAN -> launchMeituan(target)
            ChannelPlatform.TAOBAO_SHANGOU -> launchTaobao(target)
            ChannelPlatform.WEIDIAN -> launchWeidian(target)
            ChannelPlatform.WECHAT_GROUP -> copyAndLaunchApp(
                label = "微信群名",
                text = target,
                packageName = "com.tencent.mm",
                appName = "微信",
            )
            ChannelPlatform.KUAITUANTUAN,
            ChannelPlatform.QUNJIELONG,
            -> launchMiniProgram(entry.platform.displayName, target)
            ChannelPlatform.CUSTOM_LINK -> launchUrlOrCopy(target, entry.label.ifBlank { "备注入口" })
        }
    }

    private fun launchMeituan(target: String): ChannelLaunchOutcome {
        return when {
            target.startsWith("imeituan://", ignoreCase = true) ||
                target.startsWith("meituanwaimai://", ignoreCase = true) -> {
                openDirectOrFail(target, null, "美团")
            }
            isHttpUrl(target) -> {
                val appResult = port.openUri(target, "com.sankuai.meituan")
                if (appResult == LaunchAttemptResult.LAUNCHED) {
                    ChannelLaunchOutcome(ChannelLaunchStatus.OPENED_DIRECT_LINK, "正在打开美团")
                } else {
                    openDirectOrFail(target, null, "美团链接")
                }
            }
            else -> copyAndLaunchApp("美团口令", target, "com.sankuai.meituan", "美团")
        }
    }

    private fun launchTaobao(target: String): ChannelLaunchOutcome {
        return when {
            target.startsWith("tbopen://", ignoreCase = true) -> {
                openDirectOrFail(target, null, "淘宝闪购")
            }
            isHttpUrl(target) -> {
                val encoded = URLEncoder.encode(target, StandardCharsets.UTF_8.name())
                val bridgeUri = "tbopen://m.taobao.com/tbopen/index.html?action=ali.open.nav&module=h5&url=$encoded"
                val bridgeResult = port.openUri(bridgeUri, null)
                if (bridgeResult == LaunchAttemptResult.LAUNCHED) {
                    ChannelLaunchOutcome(ChannelLaunchStatus.OPENED_DIRECT_LINK, "正在打开淘宝闪购")
                } else {
                    openDirectOrFail(target, null, "淘宝链接")
                }
            }
            else -> copyAndLaunchApp("淘宝闪购口令", target, "com.taobao.taobao", "淘宝")
        }
    }

    private fun launchWeidian(target: String): ChannelLaunchOutcome {
        return if (isHttpUrl(target) || target.startsWith("weidian://", ignoreCase = true)) {
            openDirectOrFail(target, null, "微店")
        } else {
            copyAndLaunchApp("微店入口", target, "com.koudai.weidian.buyer", "微店")
        }
    }

    private fun launchMiniProgram(platformName: String, target: String): ChannelLaunchOutcome {
        return if (isHttpUrl(target)) {
            openDirectOrFail(target, null, platformName)
        } else {
            copyAndLaunchApp("${platformName}口令", target, "com.tencent.mm", "微信")
        }
    }

    private fun launchUrlOrCopy(target: String, label: String): ChannelLaunchOutcome {
        return if (isHttpUrl(target) || target.contains("://")) {
            openDirectOrFail(target, null, label)
        } else {
            port.copyToClipboard(label, target)
            ChannelLaunchOutcome(ChannelLaunchStatus.COPIED_ONLY, "已复制「$label」到剪贴板")
        }
    }

    private fun openDirectOrFail(uri: String, targetPackage: String?, label: String): ChannelLaunchOutcome {
        return when (port.openUri(uri, targetPackage)) {
            LaunchAttemptResult.LAUNCHED ->
                ChannelLaunchOutcome(ChannelLaunchStatus.OPENED_DIRECT_LINK, "正在打开$label")
            else -> {
                port.copyToClipboard(label, uri)
                ChannelLaunchOutcome(ChannelLaunchStatus.COPIED_ONLY, "无法直接打开，已复制$label")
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
                "已复制$label，正在打开$appName",
            )
            LaunchAttemptResult.APP_NOT_INSTALLED -> ChannelLaunchOutcome(
                ChannelLaunchStatus.COPIED_APP_NOT_INSTALLED,
                "已复制$label，未检测到$appName",
            )
            else -> ChannelLaunchOutcome(
                ChannelLaunchStatus.COPIED_ONLY,
                "已复制$label，请手动打开$appName",
            )
        }
    }

    private fun isHttpUrl(value: String): Boolean {
        return value.startsWith("https://", ignoreCase = true) ||
            value.startsWith("http://", ignoreCase = true)
    }
}
