package com.campuseats.ui.capture

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 「今天吃什么」翻牌主卡下方的次级快捷区：截屏记一餐 + 快捷入库（扁平表面，不与主卡争夺视觉重量）。
 */
@Composable
fun EatQuickCaptureBar(
    onPickImage: () -> Unit,
    onQuickImport: () -> Unit = {},
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("eat_quick_capture"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "截屏记一餐 · 快捷入库",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "选一张订单截屏离线识别店名与实付价，或粘贴团购口令自动认出店铺入口。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onPickImage,
                    modifier = Modifier.testTag("eat_quick_capture_pick"),
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null)
                    Text(" 选截屏")
                }
                OutlinedButton(
                    onClick = onQuickImport,
                    modifier = Modifier.testTag("eat_quick_import"),
                ) {
                    Icon(Icons.Default.ContentPaste, contentDescription = null)
                    Text(" 快捷入库")
                }
            }
        }
    }
}
