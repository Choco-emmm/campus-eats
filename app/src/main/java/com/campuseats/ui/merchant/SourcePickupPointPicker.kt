package com.campuseats.ui.merchant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.campuseats.storage.PickupPoint
import kotlinx.coroutines.launch

/**
 * 发团来源「支持取餐点」编辑块：多选常用取餐点，并能就地新增常用点
 * （新点加入后自动勾选，不必绕去设置页；保存随来源一并持久化）。
 *
 * 对来源已配置的点与本次新增的点合并去重展示；未配置任何点时给出配置提示，
 * 仍可直接在下方输入新增，避免对话框内没有可操作入口。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SourcePickupPointPicker(
    points: List<PickupPoint>,
    selectedIds: Set<String>,
    onToggle: (String) -> Unit,
    onAddPickupPoint: suspend (String) -> PickupPoint?,
    tagPrefix: String,
    merchantDefaultPointIds: List<String> = emptyList(),
    onRestoreMerchantDefault: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var addedPoints by remember { mutableStateOf<List<PickupPoint>>(emptyList()) }
    var draftName by remember { mutableStateOf("") }
    val allPoints = remember(points, addedPoints) {
        (points + addedPoints).distinctBy { it.id }
    }
    val distinctDefaults = remember(merchantDefaultPointIds) { merchantDefaultPointIds.distinct() }
    val inheritedNames = remember(distinctDefaults, allPoints) {
        distinctDefaults.mapNotNull { id -> allPoints.firstOrNull { it.id == id }?.name }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (selectedIds.isEmpty()) {
            Text(
                "未单独指定时继承商家默认（${distinctDefaults.size} 个）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("${tagPrefix}_inherit_badge"),
            )
            if (inheritedNames.isNotEmpty()) {
                Text(
                    "当前继承：${inheritedNames.joinToString("、")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "当前为本群单独指定（${selectedIds.size} 个）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("${tagPrefix}_override_badge"),
                )
                if (onRestoreMerchantDefault != null) {
                    TextButton(
                        onClick = onRestoreMerchantDefault,
                        modifier = Modifier.testTag("${tagPrefix}_restore_default"),
                    ) {
                        Text("恢复继承商家默认")
                    }
                }
            }
        }
        if (allPoints.isEmpty()) {
            Text(
                "尚无可选取餐点，可在下方新增常用点。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("${tagPrefix}_points_empty"),
            )
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                allPoints.forEach { point ->
                    FilterChip(
                        selected = point.id in selectedIds,
                        onClick = { onToggle(point.id) },
                        label = { Text(point.name) },
                        modifier = Modifier.testTag("${tagPrefix}_point_${point.id}"),
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = draftName,
                onValueChange = { draftName = it },
                label = { Text("新增常用点") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("${tagPrefix}_new_point_input"),
            )
            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = {
                    val name = draftName.trim()
                    if (name.isEmpty()) return@TextButton
                    scope.launch {
                        onAddPickupPoint(name)?.let { point ->
                            addedPoints = addedPoints + point
                            onToggle(point.id)
                        }
                        draftName = ""
                    }
                },
                modifier = Modifier.testTag("${tagPrefix}_new_point_confirm"),
            ) {
                Text("新增")
            }
        }
    }
}
