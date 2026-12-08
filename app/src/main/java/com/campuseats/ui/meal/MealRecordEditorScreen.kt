package com.campuseats.ui.meal

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.capture.MealPhotoPort
import com.campuseats.core.Money
import com.campuseats.storage.MealInsights
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantProfile
import com.campuseats.ui.components.StatusPill
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val MEAL_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MealRecordEditorScreen(
    merchant: MerchantProfile,
    existing: MealRecord?,
    nowEpochMillis: Long,
    zoneId: ZoneId,
    onBack: () -> Unit,
    onSave: (MealRecordDraft) -> Unit,
    onDelete: ((String) -> Unit)? = null,
    photoPort: MealPhotoPort? = null,
    prefill: MealRecordDraft? = null,
) {
    val baseKey = existing?.id ?: prefill?.id ?: "new"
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

    val prefillHour = Instant.ofEpochMilli(baseEatenAt ?: nowEpochMillis).atZone(zoneId).hour
    var eatenAt: Long? by remember(baseKey) { mutableStateOf(baseEatenAt ?: nowEpochMillis) }
    var mealSlot by remember(baseKey) {
        mutableStateOf(baseSlot ?: MealSlot.slotForHour(prefillHour))
    }
    // 餐段一旦手动选择就不再随时间自动覆盖；已有记录自带餐段时视为已手动选定。
    var slotManual by remember(baseKey) { mutableStateOf(baseSlot != null) }
    var showDateTimePicker by remember { mutableStateOf(false) }
    var priceText by remember(baseKey) { mutableStateOf(basePrice?.let { Money.formatYuanPlain(it) } ?: "") }
    var itemsText by remember(baseKey) { mutableStateOf(baseItems?.joinToString("、").orEmpty()) }
    var couponText by remember(baseKey) { mutableStateOf(baseCoupon.orEmpty()) }
    var reviewText by remember(baseKey) { mutableStateOf(baseReview.orEmpty()) }
    var sentiment by remember(baseKey) { mutableStateOf(baseSentiment) }
    var channelId by remember(baseKey) { mutableStateOf(baseChannelId) }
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
                        text = if (existing == null) "记一餐 · ${merchant.merchant.name}" else "编辑用餐记录",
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

            if (merchant.channels.isNotEmpty()) {
                Text("渠道入口（可选）", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = channelId == null,
                        onClick = { channelId = null },
                        label = { Text("不指定") },
                    )
                    merchant.channels.forEachIndexed { index, entry ->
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

            OutlinedTextField(
                value = itemsText,
                onValueChange = { itemsText = it },
                label = { Text("品名（用「、」或逗号分隔，可留空）") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("meal_items_input"),
            )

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

            if (photoPort != null) {
                Text(
                    text = "回看图（${photoPaths.size}/${MealInsights.MAX_PHOTOS}，仅存本机）",
                    style = MaterialTheme.typography.labelMedium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    photoPaths.forEachIndexed { index, path ->
                        AssistChip(
                            onClick = { photoPaths.removeAt(index) },
                            label = { Text("图 ${index + 1}") },
                            trailingIcon = {
                                Icon(Icons.Default.Close, contentDescription = "移除第 ${index + 1} 张图", modifier = Modifier.size(14.dp))
                            },
                        )
                    }
                    if (photoPaths.size < MealInsights.MAX_PHOTOS) {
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
                                    "不计入口味画像",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    "勾选后这条记录不会用于提炼长期口味偏好。",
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
                    val cents = if (priceText.isBlank()) null else Money.parseYuanToCents(priceText)
                    if (priceText.isNotBlank() && cents == null) {
                        priceError = "请填写数字金额，如 12.5"
                        return@Button
                    }
                    onSave(
                        MealRecordDraft(
                            id = existing?.id,
                            merchantId = merchant.merchant.id,
                            channelEntryId = channelId,
                            eatenAtEpochMillis = eatenAt,
                            mealSlot = mealSlot,
                            itemNames = splitItems(itemsText),
                            paidPriceCents = cents,
                            couponNote = couponText,
                            sentiment = sentiment,
                            reviewNote = reviewText,
                            photoPaths = photoPaths.toList(),
                            excludeFromTasteProfile = excludeFromTasteProfile,
                        )
                    )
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

    if (showDateTimePicker) {
        val initial = eatenAt ?: nowEpochMillis
        val initialZoned = Instant.ofEpochMilli(initial).atZone(zoneId)
        val dateState = rememberDatePickerState(initialSelectedDateMillis = initial)
        val timeState = rememberTimePickerState(
            initialHour = initialZoned.hour,
            initialMinute = initialZoned.minute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showDateTimePicker = false },
            title = { Text("选择用餐时间") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DatePicker(state = dateState)
                    TimePicker(state = timeState)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val dateMillis = dateState.selectedDateMillis ?: initial
                        val zoned = Instant.ofEpochMilli(dateMillis).atZone(zoneId).toLocalDate()
                            .atTime(timeState.hour, timeState.minute)
                            .atZone(zoneId)
                        applyTimed(zoned.toInstant().toEpochMilli())
                        showDateTimePicker = false
                    },
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDateTimePicker = false }) { Text("取消") }
            },
        )
    }
}

internal fun splitItems(raw: String): List<String> {
    return raw.split('、', ',', '，', '/', '\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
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
