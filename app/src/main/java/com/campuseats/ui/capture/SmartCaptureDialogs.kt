package com.campuseats.ui.capture

import androidx.compose.runtime.Composable
import com.campuseats.capture.ContextHint

@Composable
internal fun SmartCaptureDialogs(
    captureHost: SmartCaptureHostState,
    quickImportHint: ContextHint?,
    onHintChange: (ContextHint?) -> Unit,
    onCreateManually: () -> Unit,
    onPickImage: () -> Unit,
) {
    if (quickImportHint != null) {
        QuickImportDialog(
            onDismiss = { onHintChange(null) },
            onParse = { text ->
                onHintChange(null)
                // 粘贴文本先验由入口决定（今日快捷入库 = 店铺收藏；全局 + = 无先验）。
                captureHost.runCaptureText(text, quickImportHint)
            },
            onCreateManually = {
                onHintChange(null)
                onCreateManually()
            },
        )
    }

    // 顶栏全局「+」面板：选图 / 拍照 / 粘贴群文本。
    if (captureHost.smartCaptureSheetOpen) {
        SmartCaptureSheet(
            onPickImage = {
                captureHost.closeSheet()
                onPickImage()
            },
            onCaptureCamera = {
                captureHost.closeSheet()
                captureHost.launchCameraCapture()
            },
            onPasteText = {
                captureHost.closeSheet()
                onHintChange(ContextHint.NONE)
            },
            onDismiss = captureHost::closeSheet,
        )
    }
}
