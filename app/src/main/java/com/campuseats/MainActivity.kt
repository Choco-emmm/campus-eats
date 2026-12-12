package com.campuseats

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.campuseats.capture.AndroidCaptureAlertPort
import com.campuseats.notify.AndroidNotificationGateway
import com.campuseats.ui.CampusEatsApp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var sharedText by mutableStateOf<String?>(null)
    private var sharedImageUris by mutableStateOf<List<String>>(emptyList())
    private var openActivityId by mutableStateOf<String?>(null)
    private var openPurchaseAdvice by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as CampusEatsApplication).container
        // 升级清理：旧版本把被拒绝的普通私聊也写进了捕获日志，启动时抹掉。
        lifecycleScope.launch { runCatching { container.captureAuditLogRepository.purgeLegacyRejections() } }
        // 持久化收件箱恢复：悬挂 PROCESSING 条目回 PENDING 续跑，并清理过期原文。
        lifecycleScope.launch { runCatching { container.durableInboxConsumerService.recover() } }
        sharedText = extractSharedText(intent)
        sharedImageUris = extractSharedImages(intent)
        openActivityId = extractCaptureActivityId(intent)
        openPurchaseAdvice = extractOpenPurchaseAdvice(intent)
        requestNotificationPermissionIfNeeded()
        setContent {
            // Debug builds expose Compose testTag as accessibility resource-id so
            // `uiautomator dump` can target nodes precisely. Release keeps the tree clean.
            val debugSemantics = if (BuildConfig.DEBUG) {
                Modifier.semantics { testTagsAsResourceId = true }
            } else {
                Modifier
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(debugSemantics),
            ) {
                CampusEatsApp(
                    container = container,
                    sharedText = sharedText,
                    sharedImageUris = sharedImageUris,
                    openGroupActivityId = openActivityId,
                    openPurchaseAdvice = openPurchaseAdvice,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractSharedText(intent)?.let { sharedText = it }
        extractSharedImages(intent).takeIf { it.isNotEmpty() }?.let { sharedImageUris = it }
        extractCaptureActivityId(intent)?.let { openActivityId = it }
        if (extractOpenPurchaseAdvice(intent)) openPurchaseAdvice = true
    }

    private fun extractCaptureActivityId(intent: Intent?): String? =
        intent?.getStringExtra(AndroidCaptureAlertPort.EXTRA_CAPTURE_ACTIVITY_ID)
            ?.takeIf { it.isNotBlank() }

    private fun extractOpenPurchaseAdvice(intent: Intent?): Boolean =
        intent?.getBooleanExtra(AndroidNotificationGateway.EXTRA_OPEN_PURCHASE_ADVICE, false) == true

    private fun extractSharedText(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_SEND) return null
        if (intent.type?.startsWith("text/") != true) return null
        return intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** 系统分享图片：支持单图 ACTION_SEND 与多图 ACTION_SEND_MULTIPLE，按选择顺序去重。 */
    private fun extractSharedImages(intent: Intent?): List<String> {
        if (intent == null || intent.type?.startsWith("image/") != true) return emptyList()
        return when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.toString()
            )
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat
                .getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                .orEmpty()
                .mapNotNull { it?.toString() }
                .distinct()
            else -> emptyList()
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
    }

    companion object {
        private const val REQUEST_NOTIFICATIONS = 1001
    }
}
