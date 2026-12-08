package com.campuseats.ui.capture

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
 * 「快捷入库」弹窗：粘贴团购 / 店铺口令后复用分享解析，或直接手动新建商家。
 */
@Composable
fun QuickImportDialog(
    onDismiss: () -> Unit,
    onParse: (String) -> Unit,
    onCreateManually: () -> Unit,
) {
    var text by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("快捷入库", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "把团购 / 微店 / 美团的口令或分享文本粘进来，能认出店铺入口就自动带入；认不出也可以手动建档。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("粘贴口令 / 分享文本") },
                    minLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_import_input"),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onParse(text.trim()) },
                enabled = text.isNotBlank(),
                modifier = Modifier.testTag("quick_import_parse"),
            ) { Text("解析并导入") }
        },
        dismissButton = {
            Column {
                TextButton(
                    onClick = onCreateManually,
                    modifier = Modifier.testTag("quick_import_manual"),
                ) { Text("手动新建商家") }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}
