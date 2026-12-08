package com.campuseats.core

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri

enum class LaunchAttemptResult {
    LAUNCHED,
    APP_NOT_INSTALLED,
    NO_HANDLER,
    FAILED,
}

/**
 * Outer test seam #3: thin Android external-launch and clipboard bridge.
 * Tested via an in-memory fake in JVM/Robolectric tests without mocking internal logic.
 */
interface ExternalLaunchPort {
    fun openUri(uri: String, targetPackage: String? = null): LaunchAttemptResult
    fun copyToClipboard(label: String, text: String)
    fun launchApp(packageName: String): LaunchAttemptResult
    fun isAppInstalled(packageName: String): Boolean
}

class AndroidExternalLaunchPort(
    private val context: Context,
) : ExternalLaunchPort {

    override fun openUri(uri: String, targetPackage: String?): LaunchAttemptResult {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (!targetPackage.isNullOrBlank()) {
                    setPackage(targetPackage)
                }
            }
            val resolved = intent.resolveActivity(context.packageManager)
            if (resolved == null) {
                if (!targetPackage.isNullOrBlank()) LaunchAttemptResult.APP_NOT_INSTALLED
                else LaunchAttemptResult.NO_HANDLER
            } else {
                context.startActivity(intent)
                LaunchAttemptResult.LAUNCHED
            }
        } catch (_: Exception) {
            LaunchAttemptResult.FAILED
        }
    }

    override fun copyToClipboard(label: String, text: String) {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        manager?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    override fun launchApp(packageName: String): LaunchAttemptResult {
        return try {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
                ?: return LaunchAttemptResult.APP_NOT_INSTALLED
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            LaunchAttemptResult.LAUNCHED
        } catch (_: Exception) {
            LaunchAttemptResult.FAILED
        }
    }

    override fun isAppInstalled(packageName: String): Boolean =
        context.packageManager.getLaunchIntentForPackage(packageName) != null
}
