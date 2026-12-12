package com.campuseats.ui.capture

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.campuseats.capture.CaptureKind
import com.campuseats.capture.CaptureRedirect
import com.campuseats.capture.bannerMessage
import com.campuseats.capture.displayName

/**
 * 顶栏全局「+」智能捕获入口面板：选图 / 拍照 / 粘贴群文本，不再强制 4 选 1 前置弹窗。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartCaptureSheet(
    onPickImage: () -> Unit,
    onCaptureCamera: () -> Unit,
    onPasteText: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = BottomSheetDefaults.ContainerColor,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "智能捕获",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            SheetAction(
                tag = "smart_capture_pick",
                icon = Icons.Default.Image,
                label = "从相册选择截图",
                onClick = onPickImage,
            )
            SheetAction(
                tag = "smart_capture_camera",
                icon = Icons.Default.PhotoCamera,
                label = "拍照识别",
                onClick = onCaptureCamera,
            )
            SheetAction(
                tag = "smart_capture_paste",
                icon = Icons.Default.ContentPaste,
                label = "粘贴群文本",
                onClick = onPasteText,
            )
        }
    }
}

@Composable
private fun SheetAction(
    tag: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Text(label, modifier = Modifier.padding(start = 12.dp))
    }
}

/**
 * 跨类型自动纠偏轻提示条：点击一键切回先验类型；关闭则保留当前草稿。
 */
@Composable
fun CaptureRedirectBanner(
    redirect: CaptureRedirect,
    onSwitchBack: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("capture_redirect_banner"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = redirect.bannerMessage(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onSwitchBack, modifier = Modifier.testTag("capture_redirect_switch")) {
                Text("切回")
            }
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("capture_redirect_dismiss")) {
                Text("忽略")
            }
        }
    }
}

/**
 * 离线 / 无先验且未判别出类型时的紧凑类型切换条：不阻断主流程，选择后再走对应本地规则链路。
 */
@Composable
fun KindPickerRow(
    onPick: (CaptureKind) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("capture_kind_picker"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "识别类型",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(end = 4.dp),
            )
            CaptureKind.entries.forEach { kind ->
                TextButton(
                    onClick = { onPick(kind) },
                    modifier = Modifier.testTag("capture_kind_${kind.name.lowercase()}"),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 10.dp,
                        vertical = 4.dp,
                    ),
                ) {
                    Text(kind.displayName())
                }
            }
        }
    }
}
