package com.campuseats.testutil

import com.campuseats.core.ExternalLaunchPort
import com.campuseats.core.LaunchAttemptResult

class FakeExternalLaunchPort : ExternalLaunchPort {
    data class OpenedUri(val uri: String, val targetPackage: String?)
    data class ClipboardCopy(val label: String, val text: String)

    val openedUris = mutableListOf<OpenedUri>()
    val clipboardCopies = mutableListOf<ClipboardCopy>()
    val launchedPackages = mutableListOf<String>()

    var installedPackages: MutableSet<String> = mutableSetOf(
        "com.sankuai.meituan",
        "com.taobao.taobao",
        "com.tencent.mm",
        "com.koudai.weidian.buyer",
    )

    var browserAvailable: Boolean = true

    override fun openUri(uri: String, targetPackage: String?): LaunchAttemptResult {
        openedUris.add(OpenedUri(uri, targetPackage))
        return when {
            targetPackage != null && targetPackage !in installedPackages -> LaunchAttemptResult.APP_NOT_INSTALLED
            uri.startsWith("tbopen://") && "com.taobao.taobao" !in installedPackages -> LaunchAttemptResult.APP_NOT_INSTALLED
            !browserAvailable && (uri.startsWith("http://") || uri.startsWith("https://")) -> LaunchAttemptResult.NO_HANDLER
            else -> LaunchAttemptResult.LAUNCHED
        }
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
}
