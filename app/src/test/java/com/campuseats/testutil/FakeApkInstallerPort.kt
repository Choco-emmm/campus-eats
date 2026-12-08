package com.campuseats.testutil

import com.campuseats.update.ApkInstallerPort
import com.campuseats.update.InstallLaunchResult
import java.io.File

/** 内存安装端口：记录安装请求与授权页跳转，`canInstall` 可随时切换以模拟用户授权。 */
class FakeApkInstallerPort(
    var canInstall: Boolean = true,
) : ApkInstallerPort {
    var permissionSettingsOpened: Int = 0
        private set
    val installRequests = mutableListOf<File>()
    var launchResult: InstallLaunchResult = InstallLaunchResult.LAUNCHED

    override fun canRequestPackageInstalls(): Boolean = canInstall

    override fun openInstallPermissionSettings() {
        permissionSettingsOpened += 1
    }

    override fun launchInstaller(apkFile: File): InstallLaunchResult {
        installRequests += apkFile
        return launchResult
    }
}
