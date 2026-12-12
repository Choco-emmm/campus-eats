package com.campuseats.ui.capture

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.campuseats.capture.CaptureKind
import com.campuseats.capture.CaptureRedirect
import com.campuseats.capture.ContextHint
import com.campuseats.capture.FavoritesImportAnalysis
import com.campuseats.capture.GroupBuyActiveOutcome
import com.campuseats.capture.MealCaptureResult
import com.campuseats.capture.PendingCaptureInput
import com.campuseats.capture.SmartCaptureResult
import com.campuseats.capture.SmartCaptureRouter
import com.campuseats.capture.asHint
import com.campuseats.core.AppContainer
import com.campuseats.order.OrderRecognition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * 智能捕获协调宿主（ADR-0017 §3）：持有路由结果分桶、待处理输入、纠偏条 / 类型选择条 /
 * 顶表面板与相机 URI 状态，承接路由编排（图片 / 多图 / 文本 → 智能捕获路由器 → 分桶预填）。
 *
 * 装配层只通过回调接入：[onNavigate] 按目标类型与输入切路由，[onShowMessage] 提示失败；
 * 宿主不持有导航控制器与具体路由串。
 */
class SmartCaptureHostState(
    private val router: SmartCaptureRouter,
    private val scope: CoroutineScope,
    private val onNavigate: (CaptureKind, PendingCaptureInput) -> Unit,
    private val onShowMessage: (String) -> Unit,
) {
    // 按目标类型分桶的预填草稿 / 落库结果，供对应编辑页直接消费。
    var prefilledGroupBuy by mutableStateOf<GroupBuyActiveOutcome?>(null)
        private set
    var prefilledMeal by mutableStateOf<MealCaptureResult?>(null)
        private set
    var prefilledOrder by mutableStateOf<OrderRecognition?>(null)
        private set
    var prefilledFavorites by mutableStateOf<FavoritesImportAnalysis?>(null)
        private set

    var captureRedirect by mutableStateOf<CaptureRedirect?>(null)
        private set
    var pendingCaptureInput by mutableStateOf<PendingCaptureInput?>(null)
        private set
    var captureKindPickerOpen by mutableStateOf(false)
        private set
    var smartCaptureSheetOpen by mutableStateOf(false)
        private set

    private var cameraUri: Uri? = null
    private var cameraLauncher: ((Uri) -> Unit)? = null
    private var appContext: Context? = null

    fun bindCamera(context: Context, launcher: (Uri) -> Unit) {
        appContext = context
        cameraLauncher = launcher
    }

    fun openSheet() { smartCaptureSheetOpen = true }
    fun closeSheet() { smartCaptureSheetOpen = false }

    fun dismissRedirect() { captureRedirect = null }

    fun clearPrefillGroupBuy() { prefilledGroupBuy = null }
    fun clearPrefillMeal() { prefilledMeal = null }
    fun clearPrefillOrder() { prefilledOrder = null }
    fun clearPrefillFavorites() { prefilledFavorites = null }

    fun presentCapture(result: SmartCaptureResult, input: PendingCaptureInput) {
        when (result) {
            is SmartCaptureResult.NeedsKindSelection -> {
                pendingCaptureInput = input
                captureKindPickerOpen = true
            }
            is SmartCaptureResult.Routed -> {
                pendingCaptureInput = input
                captureRedirect = if (result.redirected) {
                    CaptureRedirect(result.kind, result.originalHint)
                } else {
                    null
                }
                when (result.kind) {
                    CaptureKind.GROUP_BUY -> prefilledGroupBuy = result.payload?.groupBuy
                    CaptureKind.MEAL -> prefilledMeal = result.payload?.meal
                    CaptureKind.ORDER -> prefilledOrder = result.payload?.order
                    CaptureKind.FAVORITES -> prefilledFavorites = result.payload?.favorites
                }
                onNavigate(result.kind, input)
            }
        }
    }

    fun runCaptureImage(uri: String, hint: ContextHint) {
        scope.launch {
            val result = runCatching { router.routeImage(uri, hint) }
            withContext(Dispatchers.Main.immediate) {
                result.onSuccess { presentCapture(it, PendingCaptureInput(imageUri = uri)) }
                    .onFailure { onShowMessage(it.message ?: "识别失败") }
            }
        }
    }

    fun runCaptureImages(uris: List<String>, hint: ContextHint) {
        scope.launch {
            val result = runCatching { router.routeImages(uris, hint) }
            withContext(Dispatchers.Main.immediate) {
                result.onSuccess {
                    presentCapture(
                        it,
                        PendingCaptureInput(imageUri = uris.firstOrNull(), imageUris = uris),
                    )
                }
                    .onFailure { onShowMessage(it.message ?: "识别失败") }
            }
        }
    }

    fun runCaptureText(text: String, hint: ContextHint) {
        scope.launch {
            val result = runCatching { router.routeText(text, hint) }
            withContext(Dispatchers.Main.immediate) {
                result.onSuccess { presentCapture(it, PendingCaptureInput(text = text)) }
                    .onFailure { onShowMessage(it.message ?: "识别失败") }
            }
        }
    }

    /** 纠偏提示条 / 类型选择条「切回」：按先验类型重跑同一份输入。 */
    fun recaptureAs(kind: CaptureKind) {
        val input = pendingCaptureInput ?: return
        captureRedirect = null
        captureKindPickerOpen = false
        scope.launch {
            val result = runCatching {
                when {
                    input.imageUris.size > 1 -> router.routeImages(input.imageUris, kind.asHint())
                    input.isImage -> router.routeImage(input.imageUri!!, kind.asHint())
                    else -> router.routeText(input.text!!, kind.asHint())
                }
            }
            withContext(Dispatchers.Main.immediate) {
                result.onSuccess { presentCapture(it, input) }
                    .onFailure { onShowMessage(it.message ?: "识别失败") }
            }
        }
    }

    fun launchCameraCapture() {
        val context = appContext ?: return
        runCatching {
            val dir = File(context.filesDir, "camera").apply { mkdirs() }
            val file = File(dir, "capture-${UUID.randomUUID()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.camera", file)
            cameraUri = uri
            cameraLauncher?.invoke(uri)
        }.onFailure { onShowMessage("相机不可用，请改用相册选择") }
    }
}

/**
 * 装配侧宿主工厂：绑定相机拍照启动器，返回可被各路由页读取分桶预填的宿主状态。
 */
@Composable
fun rememberSmartCaptureHost(
    container: AppContainer,
    scope: CoroutineScope,
    onNavigate: (CaptureKind, PendingCaptureInput) -> Unit,
    onShowMessage: (String) -> Unit,
): SmartCaptureHostState {
    val state = remember(container, scope) {
        SmartCaptureHostState(
            router = container.smartCaptureRouter,
            scope = scope,
            onNavigate = onNavigate,
            onShowMessage = onShowMessage,
        )
    }
    val context = LocalContext.current
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) cameraUri?.let { state.runCaptureImage(it.toString(), ContextHint.NONE) }
    }
    state.bindCamera(context) { uri ->
        cameraUri = uri
        cameraLauncher.launch(uri)
    }
    return state
}
