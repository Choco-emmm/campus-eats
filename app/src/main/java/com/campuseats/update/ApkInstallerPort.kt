package com.campuseats.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File

enum class InstallLaunchResult {
    LAUNCHED,
    NO_HANDLER,
    FAILED,
}

/**
 * 系统安装端口：只做「有没有未知来源安装权限、跳授权页、调起系统包安装器」三件事，
 * 校验与下载留在更新服务里，测试注入内存实现即可不触碰真实安装流程。
 */
interface ApkInstallerPort {
    fun canRequestPackageInstalls(): Boolean
    fun openInstallPermissionSettings()
    fun launchInstaller(apkFile: File): InstallLaunchResult
}

class AndroidApkInstallerPort(
    private val context: Context,
    private val resolveApkUri: (Context, String, File) -> Uri = FileProvider::getUriForFile,
    private val onLaunchFailure: (Throwable) -> Unit = { error ->
        Log.w(TAG, "launchInstaller failed", error)
    },
) : ApkInstallerPort {

    override fun canRequestPackageInstalls(): Boolean =
        context.packageManager.canRequestPackageInstalls()

    override fun openInstallPermissionSettings() {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    override fun launchInstaller(apkFile: File): InstallLaunchResult = try {
        val uri = resolveApkUri(context, authority(context.packageName), apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        // 直接尝试启动再捕获异常：resolveActivity 会受包可见性过滤影响，反而误判为没有安装器。
        context.startActivity(intent)
        InstallLaunchResult.LAUNCHED
    } catch (_: ActivityNotFoundException) {
        InstallLaunchResult.NO_HANDLER
    } catch (e: Exception) {
        onLaunchFailure(e)
        InstallLaunchResult.FAILED
    }

    companion object {
        private const val TAG = "AndroidApkInstallerPort"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

        /** 与 AndroidManifest 中 FileProvider 的 authority 保持一致的包名后缀。 */
        const val AUTHORITY_SUFFIX = "updates"

        fun authority(packageName: String): String = "$packageName.$AUTHORITY_SUFFIX"
    }
}

object NoOpApkInstallerPort : ApkInstallerPort {
    override fun canRequestPackageInstalls(): Boolean = false
    override fun openInstallPermissionSettings() = Unit
    override fun launchInstaller(apkFile: File): InstallLaunchResult = InstallLaunchResult.NO_HANDLER
}
