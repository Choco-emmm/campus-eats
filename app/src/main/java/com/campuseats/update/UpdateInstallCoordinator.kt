package com.campuseats.update

import java.io.File

/** 一次安装请求的结果，供界面决定是继续流程、提示授权还是回退浏览器下载。 */
enum class InstallOutcome {
    INSTALL_LAUNCHED,
    PERMISSION_REQUIRED,
    NOTHING_PENDING,
    INSTALL_FAILED,
}

/**
 * 未知来源授权与安装续接的协调逻辑：未授权时记住待安装包并跳系统设置，
 * 用户授权返回后再用同一份已校验的 APK 续调安装器，无需重新下载。
 */
class UpdateInstallCoordinator(
    private val installer: ApkInstallerPort,
) {
    private var pendingApk: File? = null

    fun requestInstall(apkFile: File): InstallOutcome {
        if (installer.canRequestPackageInstalls()) {
            pendingApk = null
            return launch(apkFile)
        }
        pendingApk = apkFile
        installer.openInstallPermissionSettings()
        return InstallOutcome.PERMISSION_REQUIRED
    }

    /** 从系统设置返回时调用：只有拿到权限且仍持有待安装包才续接。 */
    fun onReturnedToApp(): InstallOutcome {
        val apk = pendingApk ?: return InstallOutcome.NOTHING_PENDING
        if (!installer.canRequestPackageInstalls()) return InstallOutcome.PERMISSION_REQUIRED
        pendingApk = null
        return launch(apk)
    }

    fun hasPendingInstall(): Boolean = pendingApk != null

    private fun launch(apkFile: File): InstallOutcome =
        when (installer.launchInstaller(apkFile)) {
            InstallLaunchResult.LAUNCHED -> InstallOutcome.INSTALL_LAUNCHED
            InstallLaunchResult.NO_HANDLER, InstallLaunchResult.FAILED -> InstallOutcome.INSTALL_FAILED
        }
}
