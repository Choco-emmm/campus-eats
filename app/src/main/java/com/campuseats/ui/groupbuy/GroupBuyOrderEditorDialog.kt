package com.campuseats.ui.groupbuy

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.campuseats.capture.MealPhotoPort
import com.campuseats.core.Money
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionEntryDisabledReason
import com.campuseats.delivery.DeliveryEtaEstimator
import com.campuseats.delivery.DistanceTier
import com.campuseats.order.OrderPrefill
import com.campuseats.order.OrderRecognition
import com.campuseats.order.OrderRecognitionService
import com.campuseats.storage.CourierType
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.MAX_ORDER_IMAGES
import com.campuseats.storage.PickupPoint
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private data class ItemRow(
    val name: String = "",
    val quantity: String = "1",
    val price: String = "",
) {
    fun toItem(): GroupBuyOrderItem = GroupBuyOrderItem(
        name = name.trim(),
        quantity = quantity.trim().toIntOrNull()?.coerceAtLeast(1) ?: 1,
        unitPriceCents = Money.parseYuanToCents(price) ?: 0L,
    )
}

/**
 * 新建 / 编辑一笔「跟团订单」：商品明细、实付总价、发货日期、快递类型与发货地。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GroupBuyOrderEditorDialog(
    activityId: String,
    existing: GroupBuyOrder?,
    zoneId: ZoneId,
    nowEpochMillis: Long,
    defaultDestinationProvince: String? = null,
    photoPort: MealPhotoPort? = null,
    recognition: OrderRecognitionService? = null,
    /** 智能捕获路由已识别出的订单预填；为空时保持既有手动截图识别流程。 */
    initialPrefill: OrderPrefill? = null,
    aiConfigured: Boolean = false,
    visionDecision: VisionDecision? = null,
    onOpenAiSettings: () -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (GroupBuyOrderDraft) -> Unit,
    onDelete: ((GroupBuyOrder) -> Unit)? = null,
    /** 该活动所属发团来源支持的常用取餐点。 */
    pickupSupportedPoints: List<PickupPoint> = emptyList(),
    /** 该来源上次选择的取餐点 id。 */
    rememberedPickupPointId: String? = null,
    /** 把未匹配的原文加入常用取餐点；返回新建的点，选择器自动选中。 */
    onAddPickupFavorite: suspend (String) -> PickupPoint? = { null },
) {
    val today = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId).toLocalDate()

    var rows by remember(existing?.id) {
        mutableStateOf(
            existing?.items?.map { ItemRow(it.name, it.quantity.toString(), Money.formatYuanPlain(it.unitPriceCents)) }
                ?.ifEmpty { listOf(ItemRow()) }
                ?: listOf(ItemRow())
        )
    }
    var totalText by remember(existing?.id) {
        mutableStateOf(existing?.totalPaidCents?.let { Money.formatYuanPlain(it) }.orEmpty())
    }
    var shipDateEpochDay by remember(existing?.id) { mutableStateOf(existing?.shipDateEpochDay) }
    var courier by remember(existing?.id) { mutableStateOf(existing?.courier) }
    var origin by remember(existing?.id) { mutableStateOf(existing?.origin.orEmpty()) }
    var destinationProvince by remember(existing?.id) {
        mutableStateOf(existing?.destinationProvince ?: defaultDestinationProvince.orEmpty())
    }
    var distanceTierOverride by remember(existing?.id) { mutableStateOf(existing?.distanceTierOverride) }
    var etaStartEpochDay by remember(existing?.id) { mutableStateOf(existing?.etaStartEpochDay) }
    var etaEndEpochDay by remember(existing?.id) { mutableStateOf(existing?.etaEndEpochDay) }
    var etaManual by remember(existing?.id) { mutableStateOf(existing?.etaManuallyOverridden ?: false) }
    var calendarSyncEnabled by remember(existing?.id) { mutableStateOf(existing?.calendarSyncEnabled ?: true) }
    var showEtaPicker by remember { mutableStateOf(false) }
    var notes by remember(existing?.id) { mutableStateOf(existing?.notes.orEmpty()) }
    var pickupPointId by remember(existing?.id) { mutableStateOf(existing?.pickupPointId) }
    var pickupPointRaw by remember(existing?.id) { mutableStateOf(existing?.pickupPointRaw) }
    var showDatePicker by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val imagePaths = remember(existing?.id) {
        mutableStateListOf<String>().apply { addAll(existing?.orderImagePaths.orEmpty()) }
    }
    var previewPath by remember { mutableStateOf<String?>(null) }
    var pendingRecognition by remember { mutableStateOf<OrderRecognition?>(null) }
    var confirmText by remember { mutableStateOf("") }
    var rawOcrText by remember { mutableStateOf<String?>(null) }
    var showRawOcr by remember { mutableStateOf(false) }
    var scanBusy by remember { mutableStateOf(false) }
    var imageHint by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun applyPrefill(prefill: OrderPrefill) {
        if (prefill.items.isNotEmpty()) {
            rows = prefill.items.map {
                ItemRow(it.name, it.quantity.toString(), Money.formatYuanPlain(it.unitPriceCents))
            }
        }
        prefill.totalPaidCents?.let { totalText = Money.formatYuanPlain(it) }
        prefill.shipDateEpochDay?.let { shipDateEpochDay = it }
        prefill.courier?.let { courier = it }
        prefill.origin?.let { origin = it }
    }

    LaunchedEffect(initialPrefill) {
        initialPrefill?.let(::applyPrefill)
    }

    val pickScreenshot = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null || photoPort == null || recognition == null) return@rememberLauncherForActivityResult
        scope.launch {
            scanBusy = true
            val saved = photoPort.importCompressed(uri.toString())
            scanBusy = false
            if (saved == null) {
                imageHint = "这张截图读取失败，换一张试试"
                return@launch
            }
            if (imagePaths.size < MAX_ORDER_IMAGES) imagePaths.add(saved)
            val result = recognition.recognize(saved)
                .getOrElse {
                    imageHint = when (it) {
                        is VisionEntryDisabledException ->
                            "当前档位下 AI 识图不可用，可去配置或切换离线识别"
                        else -> it.message ?: "识别失败"
                    }
                    return@launch
                }
            rawOcrText = result.rawText
            result.fallbackHint?.let { imageHint = it }
            applyPrefill(result.aiPrefill ?: result.offline)
            if (result.aiPrefill == null && result.rawText.isNotBlank()) showRawOcr = true
        }
    }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null || photoPort == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = photoPort.importCompressed(uri.toString())
            when {
                saved == null -> imageHint = "这张图读取失败，换一张试试"
                imagePaths.size >= MAX_ORDER_IMAGES -> imageHint = "最多 $MAX_ORDER_IMAGES 张订单截图"
                else -> {
                    imagePaths.add(saved)
                    imageHint = null
                }
            }
        }
    }

    val autoTier = remember(origin, destinationProvince, distanceTierOverride) {
        distanceTierOverride ?: DeliveryEtaEstimator.tierOf(origin, destinationProvince)
    }
    val autoEta = remember(shipDateEpochDay, courier, autoTier) {
        val ship = shipDateEpochDay
        val type = courier
        if (ship != null && type != null && autoTier != null) {
            DeliveryEtaEstimator.estimate(ship, type, autoTier)
        } else {
            null
        }
    }
    val effectiveEtaStart = if (etaManual) etaStartEpochDay else autoEta?.startEpochDay
    val effectiveEtaEnd = if (etaManual) etaEndEpochDay else autoEta?.endEpochDay

    val autoTotalCents = rows.sumOf { it.toItem().subtotalCents }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (existing == null) "记录跟团订单" else "编辑跟团订单", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (recognition != null && photoPort != null) {
                    val entryDisabled = visionDecision is VisionDecision.EntryDisabled
                    OutlinedButton(
                        onClick = { pickScreenshot.launch("image/*") },
                        enabled = !scanBusy && !entryDisabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("order_scan_screenshot"),
                    ) {
                        Text(if (scanBusy) "识别中…" else "从截图识别订单")
                    }
                    when (visionDecision) {
                        is VisionDecision.EntryDisabled -> {
                            Text(
                                if (visionDecision.reason == VisionEntryDisabledReason.NOT_CONFIGURED) {
                                    "尚未配置 AI 模型：当前档位不能直传，可去配置或切回离线识别。"
                                } else {
                                    "当前模型不支持图片输入：可去配置或切回离线识别。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(
                                onClick = onOpenAiSettings,
                                modifier = Modifier.testTag("order_open_ai_settings"),
                            ) { Text("去「AI 模型设置」配置") }
                        }
                        null, VisionDecision.OfflineOcr, is VisionDecision.DirectUpload -> Unit
                    }
                    if (!aiConfigured && visionDecision !is VisionDecision.EntryDisabled) {
                        Text(
                            "未配置 AI 模型：先用本机 OCR 预填，可在下方展开识别原文。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (photoPort != null) {
                    Text(
                        "订单截图（${imagePaths.size}/$MAX_ORDER_IMAGES，仅存本机）",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        imagePaths.forEachIndexed { index, path ->
                            AssistChip(
                                onClick = { previewPath = path },
                                label = { Text("图 ${index + 1}") },
                                trailingIcon = {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "移除第 ${index + 1} 张图",
                                        modifier = Modifier
                                            .size(14.dp)
                                            .testTag("order_image_delete_$index")
                                            .clickable { imagePaths.removeAt(index) },
                                    )
                                },
                                modifier = Modifier.testTag("order_image_$index"),
                            )
                        }
                        if (imagePaths.size < MAX_ORDER_IMAGES) {
                            OutlinedButton(
                                onClick = { pickPhoto.launch("image/*") },
                                modifier = Modifier.testTag("order_add_photo"),
                            ) {
                                Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("添加")
                            }
                        }
                    }
                    imageHint?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }

                rawOcrText?.let { raw ->
                    TextButton(
                        onClick = { showRawOcr = !showRawOcr },
                        modifier = Modifier.testTag("order_toggle_raw_ocr"),
                    ) {
                        Text(if (showRawOcr) "收起识别原文" else "展开 OCR 原文")
                    }
                    if (showRawOcr) {
                        Text(
                            raw,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("order_raw_ocr"),
                        )
                    }
                }

                Text("商品明细", style = MaterialTheme.typography.labelMedium)
                rows.forEachIndexed { index, row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = row.name,
                            onValueChange = { value ->
                                rows = rows.toMutableList().also { it[index] = it[index].copy(name = value) }
                            },
                            label = { Text("品名", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("order_item_name_$index"),
                        )
                        OutlinedTextField(
                            value = row.quantity,
                            onValueChange = { value ->
                                rows = rows.toMutableList().also { it[index] = it[index].copy(quantity = value) }
                            },
                            label = { Text("数量", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(0.7f)
                                .testTag("order_item_qty_$index"),
                        )
                        OutlinedTextField(
                            value = row.price,
                            onValueChange = { value ->
                                rows = rows.toMutableList().also { it[index] = it[index].copy(price = value) }
                            },
                            label = { Text("单价", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(0.9f)
                                .testTag("order_item_price_$index"),
                        )
                        if (rows.size > 1) {
                            IconButton(
                                onClick = { rows = rows.toMutableList().also { it.removeAt(index) } },
                                modifier = Modifier.testTag("order_remove_item_$index"),
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "删除商品", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                TextButton(
                    onClick = { rows = rows + ItemRow() },
                    modifier = Modifier.testTag("order_add_item"),
                ) {
                    Text("＋ 添加商品")
                }

                OutlinedTextField(
                    value = totalText,
                    onValueChange = { totalText = it },
                    label = { Text("实付总价（元）") },
                    placeholder = { Text("自动汇总 ${Money.formatYuanPlain(autoTotalCents)}") },
                    supportingText = { Text("商品清单自动汇总 ${Money.formatYuan(autoTotalCents)}，手改后以手改价为准") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("order_total_input"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.testTag("order_ship_date"),
                    ) {
                        Text(
                            shipDateEpochDay?.let {
                                "发货日 " + LocalDate.ofEpochDay(it).format(DateTimeFormatter.ofPattern("M/d"))
                            } ?: "选择发货日期（可选）"
                        )
                    }
                    if (shipDateEpochDay != null) {
                        TextButton(
                            onClick = { shipDateEpochDay = null },
                            modifier = Modifier.testTag("order_ship_date_clear"),
                        ) { Text("×") }
                    }
                }

                Text("快递类型", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CourierType.entries.forEach { type ->
                        FilterChip(
                            selected = courier == type,
                            onClick = { courier = if (courier == type) null else type },
                            label = { Text(type.displayName) },
                            modifier = Modifier.testTag("order_courier_${type.name}"),
                        )
                    }
                }

                OutlinedTextField(
                    value = origin,
                    onValueChange = { origin = it },
                    label = { Text("发货地（城市或省份）") },
                    placeholder = { Text("如：杭州 / 广州天河 / 浙江") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("order_origin"),
                )

                OutlinedTextField(
                    value = destinationProvince,
                    onValueChange = { destinationProvince = it },
                    label = { Text("收货省份（默认来自「我的」设置）") },
                    placeholder = { Text("如：广东") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("order_dest_province"),
                )

                Text("距离档位", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = distanceTierOverride == null,
                        onClick = { distanceTierOverride = null },
                        label = { Text("自动判断") },
                        modifier = Modifier.testTag("order_distance_auto"),
                    )
                    DistanceTier.entries.forEach { tier ->
                        FilterChip(
                            selected = distanceTierOverride == tier,
                            onClick = { distanceTierOverride = tier },
                            label = { Text(tier.displayName) },
                            modifier = Modifier.testTag("order_distance_${tier.name}"),
                        )
                    }
                }

                Text(
                    text = when {
                        effectiveEtaStart == null ->
                            "预计收货：补全发货日、快递类型与距离后可自动推演"
                        etaManual ->
                            "预计收货（手动）：${etaLabel(effectiveEtaStart, effectiveEtaEnd)}"
                        else ->
                            "预计收货（${autoTier?.displayName ?: "自动"}）：${etaLabel(effectiveEtaStart, effectiveEtaEnd)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("order_eta_text"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { showEtaPicker = true },
                        modifier = Modifier.testTag("order_eta_pick"),
                    ) { Text("手动设置预计收货日") }
                    if (etaManual) {
                        TextButton(
                            onClick = {
                                etaManual = false
                                etaStartEpochDay = null
                                etaEndEpochDay = null
                            },
                            modifier = Modifier.testTag("order_eta_reset"),
                        ) { Text("恢复自动推演") }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("同步预计收货到系统日历", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = calendarSyncEnabled,
                        onCheckedChange = { calendarSyncEnabled = it },
                        modifier = Modifier.testTag("order_calendar_sync"),
                    )
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("订单备注（可选）") },
                    placeholder = { Text("如：吐司切 6 片 / 放自提柜") },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("order_notes"),
                )

                PickupPointSelector(
                    supportedPoints = pickupSupportedPoints,
                    selectedPointId = pickupPointId,
                    rememberedPointId = rememberedPickupPointId,
                    recognizedText = pickupPointRaw,
                    onSelect = { pickupPointId = it },
                    onAddFavorite = onAddPickupFavorite,
                    tagPrefix = "order_pickup_point",
                )

                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val items = rows.map { it.toItem() }.filter { it.name.isNotEmpty() }
                    if (items.isEmpty()) {
                        error = "请至少填写一个商品品名"
                        return@TextButton
                    }
                    val typedTotal = Money.parseYuanToCents(totalText)
                    val auto = items.sumOf { it.subtotalCents }
                    onSave(
                        GroupBuyOrderDraft(
                            id = existing?.id,
                            activityId = activityId,
                            items = items,
                            totalPaidCents = typedTotal?.takeIf { it != auto },
                            shipDateEpochDay = shipDateEpochDay,
                            courier = courier,
                            origin = origin,
                            destinationProvince = destinationProvince,
                            distanceTierOverride = distanceTierOverride,
                            etaStartEpochDay = effectiveEtaStart,
                            etaEndEpochDay = effectiveEtaEnd,
                            etaManuallyOverridden = etaManual,
                            calendarSyncEnabled = calendarSyncEnabled,
                            notes = notes,
                            orderImagePaths = imagePaths.toList(),
                            pickupPointId = pickupPointId,
                            pickupPointRaw = pickupPointRaw,
                        )
                    )
                },
                modifier = Modifier.testTag("order_save"),
            ) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (existing != null && onDelete != null) {
                    TextButton(
                        onClick = { onDelete(existing) },
                        modifier = Modifier.testTag("order_delete"),
                    ) { Text("删除", color = MaterialTheme.colorScheme.error) }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )

    if (showEtaPicker) {
        val initialMillis = (effectiveEtaStart?.let { LocalDate.ofEpochDay(it) } ?: today)
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val etaState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showEtaPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        etaState.selectedDateMillis?.let { millis ->
                            val day = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                            etaStartEpochDay = day
                            etaEndEpochDay = day
                            etaManual = true
                        }
                        showEtaPicker = false
                    },
                    modifier = Modifier.testTag("order_eta_confirm"),
                ) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showEtaPicker = false }) { Text("取消") } },
        ) {
            DatePicker(state = etaState)
        }
    }

    if (showDatePicker) {
        val initialMillis = (shipDateEpochDay?.let { LocalDate.ofEpochDay(it) } ?: today)
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val dateState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        dateState.selectedDateMillis?.let { millis ->
                            shipDateEpochDay = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                        }
                        showDatePicker = false
                    },
                    modifier = Modifier.testTag("order_ship_date_confirm"),
                ) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("取消") } },
        ) {
            DatePicker(state = dateState)
        }
    }

    previewPath?.let { path ->
        AlertDialog(
            onDismissRequest = { previewPath = null },
            title = { Text("订单截图预览") },
            text = {
                val bitmap = remember(path) {
                    runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "订单截图",
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .testTag("order_image_preview"),
                    )
                } else {
                    Text("图片已不可读（可能被系统清理）")
                }
            },
            confirmButton = { TextButton(onClick = { previewPath = null }) { Text("关闭") } },
        )
    }

    pendingRecognition?.let { result ->
        AlertDialog(
            onDismissRequest = {
                pendingRecognition = null
                confirmText = ""
            },
            title = { Text("发送前脱敏确认") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "已在本机隐藏 ${result.redactedFieldCount} 处手机号 / 订单号 / 住址。请核对下面的文本，确认后才会发送给 AI 模型；取消不会发起任何外网请求。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = confirmText,
                        onValueChange = { confirmText = it },
                        minLines = 6,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .testTag("order_redacted_text"),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val text = confirmText.trim()
                        val target = result
                        pendingRecognition = null
                        confirmText = ""
                        if (text.isEmpty()) {
                            imageHint = "脱敏文案不能为空"
                        } else {
                            scope.launch {
                                scanBusy = true
                                recognition?.parseRedactedText(text)
                                    ?.onSuccess { applyPrefill(it) }
                                    ?.onFailure { imageHint = it.message ?: "AI 解析失败，可先用手填" }
                                scanBusy = false
                            }
                        }
                    },
                    modifier = Modifier.testTag("order_redacted_send"),
                ) { Text("发送给 AI") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingRecognition = null
                        confirmText = ""
                    },
                    modifier = Modifier.testTag("order_redacted_cancel"),
                ) { Text("取消") }
            },
        )
    }
}

private fun etaLabel(start: Long?, end: Long?): String {
    val formatter = DateTimeFormatter.ofPattern("M/d")
    val first = start?.let { LocalDate.ofEpochDay(it).format(formatter) } ?: return "待定"
    val last = end?.let { LocalDate.ofEpochDay(it).format(formatter) } ?: first
    return if (first == last) first else "$first–$last"
}
