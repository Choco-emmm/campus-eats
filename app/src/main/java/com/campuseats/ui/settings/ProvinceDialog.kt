package com.campuseats.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.delivery.DeliveryEtaEstimator

/**
 * 默认收货省份设置：从 34 个标准省级行政区中筛选点选；定位结果仅回填为当前选中项，
 * 由用户点击「保存」才持久化，点「取消」或关闭弹窗不改动原有偏好。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProvinceDialog(
    selected: String?,
    locating: Boolean,
    locateMessage: String?,
    onSelectedChange: (String?) -> Unit,
    onLocate: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember(selected) { mutableStateOf(selected.orEmpty()) }

    val options = DeliveryEtaEstimator.STANDARD_PROVINCES.filter {
        query.isBlank() || it.contains(query.trim())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("默认收货省份", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "用于离线推演跟团订单的预计收货时间（同省 / 跨省 / 偏远）。可从列表筛选选择，也可点定位获取当前省份。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                ) {
                    TextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("省份 / 直辖市") },
                        placeholder = { Text("如：广东 / 上海") },
                        singleLine = true,
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!selected.isNullOrEmpty()) {
                                    TextButton(
                                        onClick = {
                                            onSelectedChange(null)
                                            query = ""
                                            expanded = false
                                        },
                                        modifier = Modifier.testTag("province_clear"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "清空已选省份",
                                        )
                                    }
                                }
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryEditable)
                            .testTag("province_input"),
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                    ) {
                        options.forEach { province ->
                            DropdownMenuItem(
                                text = { Text(province) },
                                onClick = {
                                    onSelectedChange(province)
                                    query = province
                                    expanded = false
                                },
                            )
                        }
                    }
                }
                TextButton(
                    onClick = onLocate,
                    enabled = !locating,
                    modifier = Modifier.testTag("province_locate"),
                ) {
                    Text(if (locating) "正在定位…" else "定位获取当前省份")
                }
                locateMessage?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(selected) },
                modifier = Modifier.testTag("province_save"),
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
