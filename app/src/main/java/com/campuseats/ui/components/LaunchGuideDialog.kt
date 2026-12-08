package com.campuseats.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.campuseats.core.LaunchGuide

/**
 * 复制跳转引导确认窗：内容已先复制到剪贴板，用户确认后才拉起目标外部 App。
 * 勾选「下次不再提示，直接跳转」由调用方写入偏好持久化。
 */
@Composable
fun LaunchGuideDialog(
    guide: LaunchGuide,
    neverAsk: Boolean,
    onNeverAskChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("已复制，前往${guide.appName}？") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "已复制「${guide.copiedText}」，打开${guide.appName}后粘贴或搜索即可直达。"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = neverAsk, onCheckedChange = onNeverAskChange)
                    Text("下次不再提示，直接跳转")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(guide.actionLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
