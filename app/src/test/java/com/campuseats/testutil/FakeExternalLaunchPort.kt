package com.campuseats.testutil

import com.campuseats.core.ExternalLaunchPort
import com.campuseats.core.LaunchAttemptResult
import com.campuseats.core.PlatformPackages

class FakeExternalLaunchPort : ExternalLaunchPort {
    data class OpenedUri(val uri: String, val targetPackage: String?)
    data class ClipboardCopy(val label: String, val text: String)

    val openedUris = mutableListOf<OpenedUri>()
    val clipboardCopies = mutableListOf<ClipboardCopy>()
    val launchedPackages = mutableListOf<String>()

    var installedPackages: MutableSet<String> = mutableSetOf(
        PlatformPackages.MEITUAN,
        PlatformPackages.TAOBAO,
        PlatformPackages.WECHAT,
        PlatformPackages.WEIDIAN,
    )

    var browserAvailable: Boolean = true

    /** 已安装但未注册该 scheme / 链接的应用：模拟 `resolveActivity` 返回空处理者。 */
    var packagesMissingUriHandler: MutableSet<String> = mutableSetOf()

    /** 没有任何应用处理的 scheme：模拟内嵌容器协议不可用。 */
    var unhandledSchemes: MutableSet<String> = mutableSetOf()

    override fun openUri(uri: String, targetPackage: String?): LaunchAttemptResult {
        openedUris.add(OpenedUri(uri, targetPackage))
        if (targetPackage != null) {
            return when {
                targetPackage !in installedPackages -> LaunchAttemptResult.APP_NOT_INSTALLED
                targetPackage in packagesMissingUriHandler -> LaunchAttemptResult.NO_HANDLER
                else -> LaunchAttemptResult.LAUNCHED
            }
        }
        val scheme = uri.substringBefore("://", missingDelimiterValue = "").lowercase()
        if (scheme in unhandledSchemes) return LaunchAttemptResult.NO_HANDLER
        if ((uri.startsWith("http://") || uri.startsWith("https://")) && !browserAvailable) {
            return LaunchAttemptResult.NO_HANDLER
        }
        return LaunchAttemptResult.LAUNCHED
    }

    override fun copyToClipboard(label: String, text: String) {
        clipboardCopies.add(ClipboardCopy(label, text))
    }

    override fun launchApp(packageName: String): LaunchAttemptResult {
        launchedPackages.add(packageName)
        return if (packageName in installedPackages) {
            LaunchAttemptResult.LAUNCHED
        } else {
            LaunchAttemptResult.APP_NOT_INSTALLED
        }
    }

    override fun isAppInstalled(packageName: String): Boolean = packageName in installedPackages
}
