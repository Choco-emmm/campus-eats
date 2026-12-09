package com.campuseats.ui.pantry

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.campuseats.storage.InflightOrderEntry
import com.campuseats.storage.ZoneSpaceSummary

/**
 * 温区现货摘要行：采购建议面板与囤货在途概览共用同一行口径，避免多处各自拼串。
 */
@Composable
fun ZoneSummaryLine(zone: ZoneSpaceSummary) {
    Text(
        text = "${zone.storageType.displayName}：现货 ${zone.currentItemCount} 份，${zone.effectiveStatus.displayName}",
        style = MaterialTheme.typography.bodySmall,
    )
}

/**
 * 在途团购订单行：采购建议面板与囤货在途概览共用同一行口径。
 */
@Composable
fun InflightOrderLine(order: InflightOrderEntry) {
    Text(
        text = "在途 ${order.merchantName ?: order.merchantId}：" +
            "${order.itemNames.joinToString("、")}（${order.totalItemCount} 份）",
        style = MaterialTheme.typography.bodySmall,
    )
}
