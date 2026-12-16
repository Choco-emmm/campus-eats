package com.campuseats.ui.merchant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.campuseats.notify.ActiveNotificationSourceItem
import com.campuseats.storage.GroupListSourceDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.components.MerchantSelectorField
import java.time.Instant
import java.time.ZoneId

/** 向导单行状态：勾选、候选会话元数据、归属商家（可后续快建）。 */
private data class WizardRowState(
    val selected: Boolean = true,
    val candidate: ActiveNotificationSourceItem,
    val merchantId: String? = null,
)

/**
 * 冷启动导群多选向导：候选来自通知栏活跃会话 + 近 7 天本地未绑定群通知元数据（双来源已在编排层去重合并）。
 *
 * 隐私边界：候选模型只含群名 / 来源 App / 最近活跃时间，正文不进入本页；确认后按勾选批量建发团来源，
 * 可关联已有商家或在面板内快建新商家，整批在一个事务内落库。截图导入入口并排保留。
 */
@Composable
fun NotificationSourceWizardDialog(
    candidates: List<ActiveNotificationSourceItem>,
    merchants: List<MerchantProfile>,
    zoneId: ZoneId,
    onQuickCreateMerchant: (suspend (name: String, SupplyMode) -> String?)?,
    onConfirm: (List<GroupListSourceDraft>) -> Unit,
    onDismiss: () -> Unit,
    onOpenScreenshotImport: () -> Unit,
) {
    var rows by remember(candidates) {
        mutableStateOf(candidates.map { WizardRowState(candidate = it) })
    }
    var error by remember { mutableStateOf<String?>(null) }

    fun updateRow(index: Int, transform: (WizardRowState) -> WizardRowState) {
        rows = rows.toMutableList().also { it[index] = transform(it[index]) }
    }

    fun submit() {
        val selected = rows.filter { it.selected }
        val incomplete = selected.filter { it.merchantId.isNullOrBlank() }
        when {
            selected.isEmpty() -> error = "请至少勾选一个会话"
            incomplete.isNotEmpty() -> error = "请为勾选的会话选择归属商家（或快建新商家）"
            else -> onConfirm(
                selected.map { row ->
                    GroupListSourceDraft(
                        merchantId = row.merchantId!!,
                        sourceName = row.candidate.groupName.trim(),
                    )
                },
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("从通知栏 / 最近群聊选群") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "已绑定或已屏蔽的来源不会显示在此列表中",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (rows.isEmpty()) {
                    Text(
                        "当前没有可新建的来源。你可以去「发团来源」列表管理已有来源，也可以上传微信群列表截图导入。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "勾选会话并关联已有商家或新建商家。只读取群名与来源，不保存聊天正文。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                rows.forEachIndexed { index, row ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = row.selected,
                                onCheckedChange = { checked ->
                                    updateRow(index) { it.copy(selected = checked) }
                                },
                                modifier = Modifier.testTag("wizard_row_$index"),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    row.candidate.groupName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "${row.candidate.sourceApp} · ${formatActiveTime(row.candidate.lastActiveEpochMillis, zoneId)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        MerchantSelectorField(
                            merchants = merchants,
                            selectedMerchantId = row.merchantId,
                            label = "归属商家",
                            onSelect = { merchantId ->
                                updateRow(index) { it.copy(merchantId = merchantId) }
                            },
                            quickCreate = onQuickCreateMerchant,
                            tagPrefix = "wizard_merchant_$index",
                        )
                    }
                }

            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onOpenScreenshotImport,
                        modifier = Modifier.testTag("wizard_screenshot_import"),
                    ) { Text("上传截图导入") }
                    FilledTonalButton(
                        onClick = { submit() },
                        modifier = Modifier.testTag("wizard_confirm"),
                    ) { Text("批量创建") }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private fun formatActiveTime(millis: Long, zone: ZoneId): String {
    if (millis <= 0L) return "暂无时间"
    val zdt = Instant.ofEpochMilli(millis).atZone(zone)
    return "%02d-%02d %02d:%02d".format(zdt.monthValue, zdt.dayOfMonth, zdt.hour, zdt.minute)
}
