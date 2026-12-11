package com.campuseats.ui.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** 分享图片的去向（ADR-0007）：识团 / 录跟团订单 / 记一餐 / 批量导入收藏 / 识图入库。 */
enum class ShareImageIntent(val label: String, val description: String, val icon: ImageVector) {
    GROUP_CAPTURE(
        label = "识别开团",
        description = "群消息 / 排期截图 → 开团线索或活动",
        icon = Icons.AutoMirrored.Filled.EventNote,
    ),
    ORDER(
        label = "录跟团订单",
        description = "把已付款截图记到某场开团活动",
        icon = Icons.Default.ReceiptLong,
    ),
    MEAL(
        label = "记一餐",
        description = "账单 / 小票截图 → 用餐记录",
        icon = Icons.Default.Restaurant,
    ),
    FAVORITES(
        label = "导入收藏商家",
        description = "美团 / 淘宝闪购收藏页截图批量建档",
        icon = Icons.Default.PhotoLibrary,
    ),
    PANTRY_IMPORT(
        label = "识图入库",
        description = "订单截图 → 囤货批量核对入库",
        icon = Icons.Default.Inventory2,
    ),
}

/**
 * 系统分享图片后的分流面板：一次决策决定这批图交给哪条链路，
 * 不再把所有图片都默认塞进「记一餐」OCR。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareImageChooserSheet(
    imageCount: Int,
    onPick: (ShareImageIntent) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("share_image_chooser"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "这 ${imageCount} 张图用来做什么？",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("share_image_count"),
            )
            Text(
                text = "选好后只处理这批图片，不会改动其他数据。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            ShareImageIntent.entries.forEach { intent ->
                OutlinedButton(
                    onClick = { onPick(intent) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("share_intent_${intent.name}"),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(intent.icon, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(intent.label, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = intent.description,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
