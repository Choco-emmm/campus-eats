package com.campuseats.ui.meal

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.capture.MealCaptureService
import com.campuseats.capture.MealPhotoPort
import com.campuseats.capture.ParsedBillOrder
import com.campuseats.core.Money
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.parser.L2Draft
import com.campuseats.storage.MealInsights
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.capture.MealCaptureScreen
import com.campuseats.ui.capture.MealCaptureUiState
import com.campuseats.ui.capture.MealL2AssistUi
import com.campuseats.ui.components.MerchantSelectorField
import com.campuseats.ui.components.MealPhotoPreviewDialog
import com.campuseats.ui.components.MealPhotoThumbnail
import com.campuseats.ui.components.StatusPill
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val MEAL_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MealRecordEditorScreen(
    merchant: MerchantProfile? = null,
    existing: MealRecord?,
    nowEpochMillis: Long,
    zoneId: ZoneId,
    onBack: () -> Unit,
    onSave: (MealRecordDraft) -> Unit,
    onDelete: ((String) -> Unit)? = null,
    photoPort: MealPhotoPort? = null,
    prefill: MealRecordDraft? = null,
    suggestions: List<String> = emptyList(),
    availableMerchants: List<MerchantProfile> = emptyList(),
    // 识图入口：与首页快捷区共用同一套 MealCaptureService 与 MealCaptureScreen，不复制解析逻辑。
    mealCaptureService: MealCaptureService? = null,
    visionDecision: VisionDecision? = null,
    initialCaptureUri: String? = null,
    onOpenByokSettings: () -> Unit = {},
    mealL2State: MealL2AssistUi = MealL2AssistUi.Idle,
    onRequestMealL2: (String) -> Unit = {},
    onApplyMealL2Draft: (L2Draft) -> Unit = {},
    onDismissMealL2: () -> Unit = {},
    onCreateMealMerchant: (suspend (ParsedBillOrder, String) -> String?)? = null,
    onQuickCreateMealMerchant: (suspend (String, SupplyMode) -> String?)? = null,
) {
    val baseKey = existing?.id ?: prefill?.id ?: "new"
    // 已绑定商家 id；null 表示未归属餐，商家线索只保留文本快照（#208）。
    var boundMerchantId by remember(baseKey) {
        mutableStateOf<String?>(existing?.merchantId ?: prefill?.merchantId ?: merchant?.merchant?.id)
    }
    var snapshotText by remember(baseKey) {
        mutableStateOf(existing?.merchantNameSnapshot ?: prefill?.merchantNameSnapshot.orEmpty())
    }
    val selectedProfile = availableMerchants.firstOrNull { it.merchant.id == boundMerchantId } ?: merchant
    val baseEatenAt = existing?.eatenAtEpochMillis ?: prefill?.eatenAtEpochMillis
    val baseSlot = existing?.mealSlot ?: prefill?.mealSlot
    val baseItems = existing?.itemNames ?: prefill?.itemNames
    val basePrice = existing?.paidPriceCents ?: prefill?.paidPriceCents
    val baseCoupon = existing?.couponNote ?: prefill?.couponNote
    val baseReview = existing?.reviewNote ?: prefill?.reviewNote
    val baseSentiment = existing?.sentiment ?: prefill?.sentiment
    val baseChannelId = existing?.channelEntryId ?: prefill?.channelEntryId
    val basePhotos = existing?.photoPaths ?: prefill?.photoPaths.orEmpty()
    val baseExclude = existing?.excludeFromTasteProfile ?: prefill?.excludeFromTasteProfile ?: false
    // 从截屏带入的源截图：仅在编辑器内暂存 URI，保存时按需压缩，取消则不产生本地文件。
    val sourcePhotoUri = existing?.let { null } ?: prefill?.sourcePhotoUri
    // 编辑器内识图入口选中的截图：回填当前草稿，保存时按需压缩为回看图。
    var capturedSourceUri by remember(baseKey) { mutableStateOf<String?>(null) }
    var keepSourcePhoto by remember(baseKey) { mutableStateOf(sourcePhotoUri != null) }
    var previewIndex by remember { mutableStateOf<Int?>(null) }
    var pendingDeleteIndex by remember { mutableStateOf<Int?>(null) }

    val prefillHour = Instant.ofEpochMilli(baseEatenAt ?: nowEpochMillis).atZone(zoneId).hour
    var eatenAt: Long? by remember(baseKey) { mutableStateOf(baseEatenAt ?: nowEpochMillis) }
    var mealSlot by remember(baseKey) {
        mutableStateOf(baseSlot ?: MealSlot.slotForHour(prefillHour))
    }
    // 餐段一旦手动选择就不再随时间自动覆盖；已有记录自带餐段时视为已手动选定。
    var slotManual by remember(baseKey) { mutableStateOf(baseSlot != null) }
    var showDateTimePicker by remember { mutableStateOf(false) }
    var priceText by remember(baseKey) { mutableStateOf(basePrice?.let { Money.formatYuanPlain(it) } ?: "") }
    val chips = remember(baseKey) {
        mutableStateListOf<String>().apply { addAll(MealItemChips.parseLegacy(baseItems.orEmpty())) }
    }
    var draftText by remember(baseKey) { mutableStateOf("") }

    fun commitDraft() {
        MealItemChips.parseEntry(draftText).forEach { name ->
            if (name !in chips) chips.add(name)
        }
        draftText = ""
    }
    var couponText by remember(baseKey) { mutableStateOf(baseCoupon.orEmpty()) }
    var reviewText by remember(baseKey) { mutableStateOf(baseReview.orEmpty()) }
    var sentiment by remember(baseKey) { mutableStateOf(baseSentiment) }
    var channelId by remember(baseKey) { mutableStateOf<String?>(baseChannelId) }
    val photoPaths = remember(baseKey) { mutableStateListOf<String>().apply { addAll(basePhotos) } }
    var photoHint by remember { mutableStateOf<String?>(null) }
    var priceError by remember { mutableStateOf<String?>(null) }
    var moreExpanded by remember { mutableStateOf(false) }
    var excludeFromTasteProfile by remember(baseKey) { mutableStateOf(baseExclude) }

    fun applyTimed(millis: Long) {
        eatenAt = millis
        if (!slotManual) {
            val hour = Instant.ofEpochMilli(millis).atZone(zoneId).hour
            mealSlot = MealSlot.slotForHour(hour)
        }
    }

    fun pickSlot(slot: MealSlot?) {
        slotManual = true
        mealSlot = slot
    }

    val scope = rememberCoroutineScope()
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && photoPort != null) {
            scope.launch {
                val saved = photoPort.importCompressed(uri.toString())
                if (saved == null) {
                    photoHint = "这张图读取失败，换一张试试"
                } else if (photoPaths.size >= MealInsights.MAX_PHOTOS) {
                    photoHint = "最多保留 ${MealInsights.MAX_PHOTOS} 张回看图"
                } else {
                    photoPaths.add(saved)
                    photoHint = null
                }
            }
        }
    }

    // 识图覆盖层：选中截图后复用既有 MealCaptureScreen 流程；识别结果回填当前草稿，取消不改动草稿。
    var captureUri by remember(baseKey) { mutableStateOf(initialCaptureUri) }
    var captureRetryToken by remember(baseKey) { mutableStateOf(0) }
    val captureState by produceState<MealCaptureUiState>(
        initialValue = MealCaptureUiState.Loading,
        captureUri,
        captureRetryToken,
    ) {
        val service = mealCaptureService ?: return@produceState
        val uri = captureUri
        if (uri.isNullOrBlank()) {
            value = MealCaptureUiState.Loading
            return@produceState
        }
        value = MealCaptureUiState.Loading
        value = runCatching { service.analyze(uri) }.fold(
            onSuccess = { result ->
                result.fold(
                    onSuccess = { MealCaptureUiState.Ready(it) },
                    onFailure = { it.toCaptureUiState() },
                )
            },
            onFailure = { it.toCaptureUiState() },
        )
    }

    val capturePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) captureUri = uri.toString()
    }

    // 识别结果并入当前草稿：人工已填的价格 / 用券备注 / 短评保留，识别品名并入已有标签，不覆盖人工输入。
    fun applyCapturedOrder(order: ParsedBillOrder, merchantId: String, sourcePhotoUri: String?) {
        boundMerchantId = merchantId
        if (order.merchantName.isNotBlank()) snapshotText = order.merchantName
        if (priceText.isBlank() && order.paidPriceCents != null) {
            priceText = Money.formatYuanPlain(order.paidPriceCents)
        }
        if (couponText.isBlank()) {
            order.couponNote?.let { couponText = it }
        }
        order.itemNames.forEach { name ->
            if (name !in chips) chips.add(name)
        }
        if (!sourcePhotoUri.isNullOrBlank()) {
            capturedSourceUri = sourcePhotoUri
            keepSourcePhoto = true
        }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Text(
                        text = when {
                            existing != null -> "编辑用餐记录"
                            selectedProfile != null -> "记一餐 · ${selectedProfile.merchant.name}"
                            else -> "记一餐"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MerchantSelectorField(
                        merchants = availableMerchants,
                        selectedMerchantId = boundMerchantId,
                        label = "商家（可暂不绑定）",
                        onSelect = { boundMerchantId = it; channelId = null },
                        tagPrefix = "meal_merchant",
                    )
                    if (boundMerchantId == null) {
                        OutlinedTextField(
                            value = snapshotText,
                            onValueChange = { snapshotText = it },
                            label = { Text("商家名（可选，先随手记一下，之后可补绑）") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("meal_merchant_snapshot"),
                        )
                        Text(
                            "暂不绑定商家时只记名称快照：不创建商家、不参与商家匹配。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        OutlinedButton(
                            onClick = { boundMerchantId = null; channelId = null },
                            modifier = Modifier.testTag("meal_merchant_unbind"),
                        ) { Text("暂不绑定商家") }
                    }
                }
            }

            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "用餐时间",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = eatenAt?.let {
                            Instant.ofEpochMilli(it).atZone(zoneId).format(MEAL_TIME_FORMATTER)
                        } ?: "未记时间",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(
                            onClick = { applyTimed(nowEpochMillis) },
                            label = { Text("刚刚") },
                            modifier = Modifier.testTag("meal_time_now"),
                        )
                        AssistChip(
                            onClick = { showDateTimePicker = true },
                            label = { Text("选择日期时间") },
                            modifier = Modifier.testTag("meal_time_pick"),
                        )
                        FilterChip(
                            selected = eatenAt == null,
                            onClick = { eatenAt = null },
                            label = { Text("不记时间") },
                            modifier = Modifier.testTag("meal_time_none"),
                        )
                    }

                    Text(
                        text = "餐段（可留空）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = mealSlot == null,
                            onClick = { pickSlot(null) },
                            label = { Text("留空") },
                            modifier = Modifier.testTag("meal_slot_NONE"),
                        )
                        MealSlot.entries.forEach { slot ->
                            FilterChip(
                                selected = mealSlot == slot,
                                onClick = { pickSlot(slot) },
                                label = { Text(slot.displayName) },
                                modifier = Modifier.testTag("meal_slot_${slot.name}"),
                            )
                        }
                    }
                }
            }

            val boundChannels = selectedProfile?.channels.orEmpty()
            if (boundChannels.isNotEmpty()) {
                Text("渠道入口（可选）", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = channelId == null,
                        onClick = { channelId = null },
                        label = { Text("不指定") },
                    )
                    boundChannels.forEachIndexed { index, entry ->
                        FilterChip(
                            selected = channelId == entry.id,
                            onClick = { channelId = if (channelId == entry.id) null else entry.id },
                            label = { Text("${entry.platform.displayName}·${entry.label}") },
                            modifier = Modifier.testTag("meal_channel_$index"),
                        )
                    }
                }
            }

            OutlinedTextField(
                value = priceText,
                onValueChange = {
                    priceText = it
                    priceError = null
                },
                label = { Text("参考实付价（元，可留空）") },
                singleLine = true,
                isError = priceError != null,
                supportingText = { priceError?.let { Text(it) } },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("meal_price_input"),
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                chips.forEachIndexed { index, name ->
                    AssistChip(
                        onClick = { draftText = chips.removeAt(index) },
                        label = { Text(name) },
                        trailingIcon = {
                            IconButton(
                                onClick = { chips.removeAt(index) },
                                modifier = Modifier.testTag("meal_item_chip_delete_$index"),
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "删除品名",
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        },
                        modifier = Modifier.testTag("meal_item_chip_$index"),
                    )
                }
            }

            OutlinedTextField(
                value = draftText,
                onValueChange = { newValue ->
                    if (newValue.any { it == ',' || it == '，' || it == '、' || it == '\n' }) {
                        MealItemChips.parseEntry(newValue).forEach { name ->
                            if (name !in chips) chips.add(name)
                        }
                        draftText = ""
                    } else {
                        draftText = newValue
                    }
                },
                label = { Text("品名（回车或逗号生成标签，可留空）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commitDraft() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("meal_items_input"),
            )

            val availableSuggestions = MealItemChips.suggestions(suggestions, chips)
            if (availableSuggestions.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    availableSuggestions.forEachIndexed { index, name ->
                        AssistChip(
                            onClick = { if (name !in chips) chips.add(name) },
                            label = { Text(name) },
                            modifier = Modifier.testTag("meal_item_suggestion_$index"),
                        )
                    }
                }
            }

            OutlinedTextField(
                value = couponText,
                onValueChange = { couponText = it },
                label = { Text("用券备注（如 神券¥5 / 满减¥3）") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("meal_coupon_input"),
            )

            Text("体感（可先留空，餐后补录）", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = sentiment == null,
                    onClick = { sentiment = null },
                    label = { Text("未评") },
                    modifier = Modifier.testTag("meal_sentiment_NONE"),
                )
                MealSentiment.entries.forEach { item ->
                    FilterChip(
                        selected = sentiment == item,
                        onClick = { sentiment = if (sentiment == item) null else item },
                        label = { Text(item.displayName) },
                        modifier = Modifier.testTag("meal_sentiment_${item.name}"),
                    )
                }
            }

            OutlinedTextField(
                value = reviewText,
                onValueChange = { reviewText = it },
                label = { Text("一句话短评（可留空）") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("meal_review_input"),
            )

            if (mealCaptureService != null) {
                val entryDisabled = visionDecision is VisionDecision.EntryDisabled
                OutlinedButton(
                    onClick = { capturePicker.launch("image/*") },
                    enabled = !entryDisabled,
                    modifier = Modifier.testTag("meal_capture_entry"),
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (entryDisabled) "识图暂不可用" else "选截屏 / 拍小票识别")
                }
                when (visionDecision) {
                    is VisionDecision.EntryDisabled -> {
                        Text(
                            text = visionDecision.reason.disabledMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = onOpenByokSettings,
                            modifier = Modifier.testTag("meal_capture_open_settings"),
                        ) { Text("去「AI 模型设置」配置") }
                    }
                    null, VisionDecision.OfflineOcr, is VisionDecision.DirectUpload -> Unit
                }
            }

            if (photoPort != null || photoPaths.isNotEmpty() || sourcePhotoUri != null || capturedSourceUri != null) {
                Text(
                    text = "回看图（${photoPaths.size}/${MealInsights.MAX_PHOTOS}，仅存本机）",
                    style = MaterialTheme.typography.labelMedium,
                )
                if (sourcePhotoUri != null || capturedSourceUri != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = keepSourcePhoto,
                            onCheckedChange = { keepSourcePhoto = it },
                            modifier = Modifier.testTag("meal_keep_source_photo"),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "把这张截图保留为回看图",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    photoPaths.forEachIndexed { index, path ->
                        Box {
                            MealPhotoThumbnail(
                                path = path,
                                index = index,
                                tagPrefix = "meal_photo",
                                onClick = { previewIndex = index },
                                delete = null,
                            )
                            IconButton(
                                onClick = { pendingDeleteIndex = index },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(20.dp)
                                    .testTag("meal_photo_delete_$index"),
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "移除第 ${index + 1} 张图",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                    if (photoPort != null && photoPaths.size < MealInsights.MAX_PHOTOS) {
                        OutlinedButton(
                            onClick = { pickImage.launch("image/*") },
                            modifier = Modifier.testTag("meal_add_photo_button"),
                        ) {
                            Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("添加")
                        }
                    }
                }
                photoHint?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }

            Spacer(Modifier.height(4.dp))

            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { moreExpanded = !moreExpanded }
                            .testTag("meal_more_options_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "更多选项",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (moreExpanded) {
                                Icons.Default.ExpandLess
                            } else {
                                Icons.Default.ExpandMore
                            },
                            contentDescription = if (moreExpanded) "收起更多选项" else "展开更多选项",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (moreExpanded) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "不计入饮食偏好",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    "勾选后这条记录不会用于提炼长期饮食偏好。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = excludeFromTasteProfile,
                                onCheckedChange = { excludeFromTasteProfile = it },
                                modifier = Modifier.testTag("meal_exclude_taste_switch"),
                            )
                        }
                    }
                }
            }

            Button(
                onClick = {
                    commitDraft()
                    val cents = if (priceText.isBlank()) null else Money.parseYuanToCents(priceText)
                    if (priceText.isNotBlank() && cents == null) {
                        priceError = "请填写数字金额，如 12.5"
                        return@Button
                    }
                    val basePhotos = photoPaths.toList()
                    val effectiveSource = capturedSourceUri ?: sourcePhotoUri
                    val pendingSource = if (keepSourcePhoto && effectiveSource != null) effectiveSource else null
                    fun submit(photos: List<String>) {
                        onSave(
                            MealRecordDraft(
                                id = existing?.id,
                                merchantId = boundMerchantId,
                                merchantNameSnapshot = snapshotText.trim().takeIf { it.isNotEmpty() },
                                channelEntryId = channelId,
                                eatenAtEpochMillis = eatenAt,
                                mealSlot = mealSlot,
                                itemNames = chips.toList(),
                                paidPriceCents = cents,
                                couponNote = couponText,
                                sentiment = sentiment,
                                reviewNote = reviewText,
                                photoPaths = photos,
                                excludeFromTasteProfile = excludeFromTasteProfile,
                            )
                        )
                    }
                    if (pendingSource != null && photoPort != null) {
                        scope.launch {
                            val saved = photoPort.importCompressed(pendingSource)
                            val finalPhotos = when {
                                saved == null -> basePhotos
                                basePhotos.size >= MealInsights.MAX_PHOTOS -> basePhotos
                                else -> listOf(saved) + basePhotos
                            }
                            submit(finalPhotos)
                        }
                    } else {
                        submit(basePhotos)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_meal_button"),
            ) {
                Text(if (existing == null) "保存用餐记录" else "保存修改")
            }

            if (existing != null && onDelete != null) {
                OutlinedButton(
                    onClick = { onDelete(existing.id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("delete_meal_button"),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("删除这条记录")
                }
            }

            Spacer(Modifier.height(48.dp))
        }
    }

    if (captureUri != null) {
        MealCaptureScreen(
            state = captureState,
            merchants = availableMerchants,
            l2State = mealL2State,
            onBack = { captureUri = null },
            onRetry = { captureRetryToken += 1 },
            onRequestL2 = {
                onRequestMealL2((captureState as? MealCaptureUiState.Ready)?.result?.rawText.orEmpty())
            },
            onApplyL2Draft = onApplyMealL2Draft,
            onOpenByokSettings = onOpenByokSettings,
            onDismissL2 = onDismissMealL2,
            onUseOrder = { order, merchantId, _ ->
                applyCapturedOrder(order, merchantId, sourcePhotoUri = captureUri)
                captureUri = null
            },
            onCreateMerchant = { order, name, _ ->
                scope.launch {
                    val newId = onCreateMealMerchant?.invoke(order, name) ?: return@launch
                    applyCapturedOrder(order, newId, sourcePhotoUri = captureUri)
                    captureUri = null
                }
            },
            onQuickCreateMerchant = onQuickCreateMealMerchant,
        )
    }

    if (showDateTimePicker) {
        val initial = eatenAt ?: nowEpochMillis
        val initialZoned = Instant.ofEpochMilli(initial).atZone(zoneId)
        val initialDateMillis = initialZoned.toLocalDate()
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val dateState = rememberDatePickerState(initialSelectedDateMillis = initialDateMillis)
        val timeState = rememberTimePickerState(
            initialHour = initialZoned.hour,
            initialMinute = initialZoned.minute,
            is24Hour = true,
        )
        var step by remember { mutableStateOf(MealPickerStep.DATE) }
        AlertDialog(
            onDismissRequest = { showDateTimePicker = false },
            title = {
                Text(if (step == MealPickerStep.DATE) "选择用餐日期" else "选择用餐时间")
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (step == MealPickerStep.DATE) {
                        DatePicker(
                            state = dateState,
                            modifier = Modifier.testTag("meal_date_picker"),
                        )
                    } else {
                        TimePicker(
                            state = timeState,
                            modifier = Modifier.testTag("meal_time_picker"),
                        )
                    }
                }
            },
            confirmButton = {
                when (step) {
                    MealPickerStep.DATE -> TextButton(
                        onClick = { step = MealPickerStep.TIME },
                        modifier = Modifier.testTag("meal_date_next"),
                    ) { Text("下一步") }
                    MealPickerStep.TIME -> TextButton(
                        onClick = {
                            val dateMillis = dateState.selectedDateMillis ?: initialDateMillis
                            val date = MealLocalDateTime.dateFromPicker(dateMillis)
                            applyTimed(
                                MealLocalDateTime.combine(date, timeState.hour, timeState.minute, zoneId),
                            )
                            showDateTimePicker = false
                        },
                        modifier = Modifier.testTag("meal_time_confirm"),
                    ) { Text("确定") }
                }
            },
            dismissButton = {
                when (step) {
                    MealPickerStep.DATE -> TextButton(onClick = { showDateTimePicker = false }) { Text("取消") }
                    MealPickerStep.TIME -> TextButton(
                        onClick = { step = MealPickerStep.DATE },
                        modifier = Modifier.testTag("meal_time_back"),
                    ) { Text("上一步") }
                }
            },
        )
    }

    previewIndex?.let { idx ->
        MealPhotoPreviewDialog(
            paths = photoPaths.toList(),
            initialIndex = idx,
            onDismiss = { previewIndex = null },
        )
    }
    }

    pendingDeleteIndex?.let { idx ->
        AlertDialog(
            onDismissRequest = { pendingDeleteIndex = null },
            title = { Text("删除这张回看图？") },
            text = { Text("删除后这张图不再随记录保留；其它记录引用的图片不会被移除。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        photoPaths.removeAt(idx)
                        pendingDeleteIndex = null
                    },
                    modifier = Modifier.testTag("meal_photo_delete_confirm"),
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteIndex = null },
                    modifier = Modifier.testTag("meal_photo_delete_cancel"),
                ) { Text("取消") }
            },
            modifier = Modifier.testTag("meal_photo_delete_dialog"),
        )
    }
}

private enum class MealPickerStep { DATE, TIME }

private fun Throwable.toCaptureUiState(): MealCaptureUiState = when (this) {
    is VisionEntryDisabledException -> MealCaptureUiState.Disabled(reason.disabledMessage)
    else -> MealCaptureUiState.Failed(message ?: "识别失败")
}

@Composable
internal fun SentimentPill(sentiment: MealSentiment?, modifier: Modifier = Modifier) {
    if (sentiment == null) {
        StatusPill(
            text = "未评",
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier,
        )
        return
    }
    val (bg, fg) = when (sentiment) {
        MealSentiment.GOOD -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        MealSentiment.NEUTRAL -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        MealSentiment.BAD -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
    StatusPill(text = sentiment.displayName, containerColor = bg, contentColor = fg, modifier = modifier)
}
