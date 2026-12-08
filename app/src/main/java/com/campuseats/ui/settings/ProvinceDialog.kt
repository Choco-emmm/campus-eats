package com.campuseats.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 默认收货省份设置：手动输入为主；点击「定位获取当前省份」才触发一次性粗略定位。
 */
@Composable
fun ProvinceDialog(
    initialProvince: String?,
    locating: Boolean,
    onLocate: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (String?) -> Unit,
) {
    var text by remember { mutableStateOf(initialProvince.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("默认收货省份", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "用于离线推演跟团订单的预计收货时间（同省 / 跨省 / 偏远）。手动填写即可，不必开定位。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("省份 / 直辖市") },
                    placeholder = { Text("如：广东 / 上海") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("province_input"),
                )
                TextButton(
                    onClick = onLocate,
                    enabled = !locating,
                    modifier = Modifier.testTag("province_locate"),
                ) {
                    Text(if (locating) "正在定位…" else "定位获取当前省份")
                }
                if (locating) {
                    Text("仅本次读取粗略位置，不保存坐标。", style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(text.trim().takeIf { it.isNotEmpty() }) },
                modifier = Modifier.testTag("province_save"),
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
