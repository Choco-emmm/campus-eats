package com.campuseats.ui.pantry

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.capture.MealPhotoPort
import com.campuseats.core.VisionDecision
import com.campuseats.order.OrderRecognitionService
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PRIVATE_SOURCE_FALLBACK
import com.campuseats.storage.PantryFreshness
import com.campuseats.storage.PantryItem
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantrySpaceSnapshot
import com.campuseats.storage.PantrySpaceStatus
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.ReplenishmentEntry
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.expiryRelativeLabel
import com.campuseats.ui.theme.LocalSemanticColors
import kotlinx.coroutines.delay
import java.time.LocalDate

/**
 * 「囤货」页签主体：当前现货 / 已耗尽切换，批次卡片支持 -1 消耗、再次入库，
 * 消耗后底部轻提示提供「撤销」与可选「记一笔」。
 */
@Composable
fun PantryTabContent(
    stock: List<PantryItem>,
    depleted: List<PantryItem>,
    merchants: List<MerchantProfile>,
    replenishment: List<ReplenishmentEntry>,
    todayEpochDay: Int,
    contentPadding: PaddingValues,
    onConsume: (PantryItem) -> Unit,
    onUndo: (String) -> Unit,
    onSaveDraft: (PantryItemDraft) -> Unit,
    onOpenMerchant: (String) -> Unit,
    onOpenActivity: (String) -> Unit = {},
    onLogMeal: (PantryItem) -> Unit,
    onLaunchReplenishment: (ReplenishmentEntry) -> Unit,
    onStapleFromPantry: (PantryItem) -> Unit,
    spaceSnapshot: PantrySpaceSnapshot,
    onSetSpaceStatus: (PantryStorageType, PantrySpaceStatus) -> Unit,
    onSetSpaceCap: (PantryStorageType, Int?) -> Unit,
    onSetSpaceNote: (PantryStorageType, String?) -> Unit,
    modifier: Modifier = Modifier,
    onQuickCreateMerchant: (suspend (String, SupplyMode) -> String?)? = null,
    recognition: OrderRecognitionService? = null,
    photoPort: MealPhotoPort? = null,
    visionDecision: VisionDecision? = null,
    onOpenAiSettings: () -> Unit = {},
    onImportPantryItems: (List<PantryItemDraft>) -> Unit = {},
) {
    var showDepleted by rememberSaveable { mutableStateOf(false) }
    var showEditor by rememberSaveable { mutableStateOf(false) }
    var showImport by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PantryItem?>(null) }
    var restockFrom by remember { mutableStateOf<PantryItem?>(null) }
    var notice by remember { mutableStateOf<PantryItem?>(null) }

    LaunchedEffect(notice) {
        if (notice != null) {
            delay(4000)
            notice = null
        }
    }

    val merchantNames = remember(merchants) {
        merchants.associate { it.merchant.id to it.merchant.name }
    }
    val list = if (showDepleted) depleted else stock

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(contentPadding),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SpaceInflightOverviewBar(
                    onOpenActivity = onOpenActivity,
                    snapshot = spaceSnapshot,
                    onSetStatus = onSetSpaceStatus,
                    onSetCap = onSetSpaceCap,
                    onSetNote = onSetSpaceNote,
                )
            }

            item {
                ReplenishmentSection(
                    entries = replenishment,
                    onLaunch = onLaunchReplenishment,
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !showDepleted,
                            onClick = { showDepleted = false },
                            label = { Text("当前现货 ${stock.size}") },
                            modifier = Modifier.testTag("pantry_toggle_stock"),
                        )
                        FilterChip(
                            selected = showDepleted,
                            onClick = { showDepleted = true },
                            label = { Text("历史批次 ${depleted.size}") },
                            modifier = Modifier.testTag("pantry_toggle_depleted"),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { showImport = true },
                            modifier = Modifier.testTag("pantry_import_button"),
                        ) {
                            Text("截图识别")
                        }
                        TextButton(
                            onClick = {
                                editing = null
                                restockFrom = null
                                showEditor = true
                            },
                            modifier = Modifier.testTag("pantry_add_button"),
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("入库")
                        }
                    }
                }
            }

            if (list.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = if (showDepleted) "还没有已耗尽的批次" else "当前没有现货",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = if (showDepleted) "耗尽的批次会收在这里，可一键再次补货入库。" else "把买回来的零售食品 / 团购到货按批次入库，跟踪存放方式、生产日期与到期日。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            items(list, key = { it.id }) { item ->
                PantryItemCard(
                    item = item,
                    merchantName = item.merchantId?.let { merchantNames[it] },
                    todayEpochDay = todayEpochDay,
                    depleted = showDepleted,
                    onConsume = {
                        onConsume(item)
                        notice = item
                    },
                    onRestock = {
                        editing = null
                        restockFrom = item
                        showEditor = true
                    },
                    onOpenMerchant = { item.merchantId?.let(onOpenMerchant) },
                    onLogMeal = { onLogMeal(item) },
                    onStapleFromPantry = { onStapleFromPantry(item) },
                )
            }
        }

        notice?.let { current ->
            PantryConsumeNotice(
                item = current,
                onUndo = {
                    onUndo(current.id)
                    notice = null
                },
                onLogMeal = {
                    onLogMeal(current)
                    notice = null
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    if (showEditor) {
        PantryEditorDialog(
            existing = editing,
            merchants = merchants,
            todayEpochDay = todayEpochDay,
            restockSource = restockFrom,
            onDismiss = {
                showEditor = false
                editing = null
                restockFrom = null
            },
            onSave = { draft ->
                onSaveDraft(draft)
                showEditor = false
                editing = null
                restockFrom = null
            },
            onQuickCreateMerchant = onQuickCreateMerchant,
        )
    }

    if (showImport) {
        PantryScreenshotImportDialog(
            merchants = merchants,
            todayEpochDay = todayEpochDay,
            recognition = recognition,
            photoPort = photoPort,
            visionDecision = visionDecision,
            onOpenAiSettings = onOpenAiSettings,
            onDismiss = { showImport = false },
            onConfirm = { drafts ->
                onImportPantryItems(drafts)
                showImport = false
            },
            onQuickCreateMerchant = onQuickCreateMerchant,
        )
    }
}

@Composable
private fun PantryItemCard(
    item: PantryItem,
    merchantName: String?,
    todayEpochDay: Int,
    depleted: Boolean,
    onConsume: () -> Unit,
    onRestock: () -> Unit,
    onOpenMerchant: () -> Unit,
    onLogMeal: () -> Unit,
    onStapleFromPantry: () -> Unit,
) {
    val freshness = item.freshness(todayEpochDay)
    val semantic = LocalSemanticColors.current
    val affiliation = when {
        item.merchantId != null -> merchantName
        else -> item.sourceLabel?.takeIf { it.isNotBlank() } ?: PRIVATE_SOURCE_FALLBACK
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pantry_card_${item.id}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = item.itemName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        PantryFreshnessPill(freshness = freshness, semantic = semantic)
                    }
                    Text(
                        text = buildString {
                            append(item.storageType.displayName)
                            affiliation?.let { append(" · $it") }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .testTag("pantry_merchant_${item.id}")
                            .let {
                                if (item.merchantId != null && merchantName != null) {
                                    it.clickable(onClick = onOpenMerchant)
                                } else {
                                    it
                                }
                            },
                    )
                }
                Text(
                    text = "${item.quantity} ${item.unit}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("pantry_quantity_${item.id}"),
                )
            }

            Text(
                text = pantryDateLine(item, todayEpochDay),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (item.referencePriceCents != null) {
                Text(
                    text = "参考价 ${item.referencePriceText}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (depleted) {
                    TextButton(
                        onClick = onRestock,
                        modifier = Modifier.testTag("pantry_restock_${item.id}"),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("补货入库")
                    }
                    TextButton(
                        onClick = onStapleFromPantry,
                        modifier = Modifier.testTag("pantry_staple_${item.id}"),
                    ) {
                        Icon(Icons.Default.Favorite, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("加入常回购")
                    }
                } else {
                    IconButton(
                        onClick = onConsume,
                        enabled = item.quantity > 0,
                        modifier = Modifier.testTag("pantry_consume_${item.id}"),
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = "消耗一份")
                    }
                    TextButton(
                        onClick = onLogMeal,
                        modifier = Modifier.testTag("pantry_log_${item.id}"),
                    ) {
                        Text("记一笔")
                    }
                }
            }
        }
    }
}

private fun pantryDateLine(item: PantryItem, todayEpochDay: Int): String {
    val parts = mutableListOf<String>()
    item.producedOnEpochDay?.let { produced ->
        val stored = todayEpochDay - produced
        parts += "生产 ${LocalDate.ofEpochDay(produced.toLong()).format(PANTRY_DAY_FORMATTER)}（已存 ${stored} 天）"
    }
    item.expiresOnEpochDay?.let { expiry ->
        val label = expiryRelativeLabel(item.daysUntilExpiry(todayEpochDay))
        parts += "到期 ${LocalDate.ofEpochDay(expiry.toLong()).format(PANTRY_DAY_FORMATTER)} · $label"
    }
    if (parts.isEmpty()) parts += "无到期日"
    return parts.joinToString("，")
}

@Composable
private fun PantryConsumeNotice(
    item: PantryItem,
    onUndo: () -> Unit,
    onLogMeal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp)
            .testTag("pantry_consume_notice"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "已消耗「${item.itemName}」",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onUndo, modifier = Modifier.testTag("pantry_notice_undo")) {
                Text("撤销")
            }
            TextButton(onClick = onLogMeal, modifier = Modifier.testTag("pantry_notice_log")) {
                Text("记一笔")
            }
        }
    }
}

