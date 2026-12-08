package com.campuseats.ui.groupbuy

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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.theme.tabularNumerals
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 手动新建 / 编辑开团活动：开团时刻、截单时刻（可推算）、取餐时刻、
 * 活动摘要、停接标记与开团处置。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GroupBuyActivityEditorScreen(
    merchants: List<MerchantProfile>,
    existing: GroupBuyActivity?,
    zoneId: ZoneId,
    nowEpochMillis: Long,
    defaultLeadMinutes: Int = 10,
    onBack: () -> Unit,
    onSave: (GroupBuyActivityDraft) -> Unit,
    onDelete: ((String) -> Unit)? = null,
) {
    val today = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId).toLocalDate()

    var merchantId by remember(existing?.id) {
        mutableStateOf(existing?.merchantId ?: merchants.firstOrNull()?.merchant?.id)
    }
    var dayOffset by remember(existing?.id) {
        mutableStateOf(
            existing?.openAtEpochMillis?.let {
                java.time.temporal.ChronoUnit.DAYS.between(today, Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate()).toInt()
            }?.coerceIn(0, 6) ?: 0
        )
    }
    var openText by remember(existing?.id) { mutableStateOf(minuteToText(existing?.openAtEpochMillis, zoneId)) }
    var cutoffText by remember(existing?.id) { mutableStateOf(minuteToText(existing?.cutoffAtEpochMillis, zoneId)) }
    var pickupText by remember(existing?.id) { mutableStateOf(minuteToText(existing?.pickupAtEpochMillis, zoneId)) }
    var summary by remember(existing?.id) { mutableStateOf(existing?.summary.orEmpty()) }
    var closed by remember(existing?.id) { mutableStateOf(existing?.isClosed ?: false) }
    var disposition by remember(existing?.id) {
        mutableStateOf(existing?.disposition ?: GroupBuyDisposition.PENDING)
    }
    var openOverride by remember(existing?.id) {
        mutableStateOf(existing?.openLeadMinutesOverride)
    }
    var cutoffOverride by remember(existing?.id) {
        mutableStateOf(existing?.cutoffLeadMinutesOverride)
    }

    val suggestedMode = existing?.let { activity ->
        merchants.firstOrNull { it.merchant.id == activity.merchantId }?.merchant?.supplyMode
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
                        text = if (existing == null) "新建开团活动" else "编辑开团活动",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                },
            )
        },
    ) { innerPadding ->
        if (merchants.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("还没有可归属的商家", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "开团活动必须归属到一个商家，请先在商家管理里录入校园团餐或线上面包商家。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("归属商家", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                merchants
                    .filter {
                        suggestedMode == null ||
                            it.merchant.supplyMode == suggestedMode ||
                            it.merchant.supplyMode != SupplyMode.DELIVERY
                    }
                    .forEach { profile ->
                        FilterChip(
                            selected = merchantId == profile.merchant.id,
                            onClick = { merchantId = profile.merchant.id },
                            label = { Text(profile.merchant.name) },
                            modifier = Modifier.testTag("activity_merchant_${profile.merchant.id}"),
                        )
                    }
            }

            Text("日期", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 1, 2).forEach { offset ->
                    val date = today.plusDays(offset.toLong())
                    FilterChip(
                        selected = dayOffset == offset,
                        onClick = { dayOffset = offset },
                        label = { Text("${date.format(DateTimeFormatter.ofPattern("M/d"))}${if (offset == 0) " 今天" else ""}") },
                        modifier = Modifier.testTag("activity_date_$offset"),
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TimeField(
                    label = "开团时刻",
                    value = openText,
                    onValueChange = { openText = it },
                    tag = "activity_open_time",
                    modifier = Modifier.weight(1f),
                )
                TimeField(
                    label = "截单时刻",
                    value = cutoffText,
                    onValueChange = { cutoffText = it },
                    tag = "activity_cutoff_time",
                    modifier = Modifier.weight(1f),
                )
                TimeField(
                    label = "取餐时刻",
                    value = pickupText,
                    onValueChange = { pickupText = it },
                    tag = "activity_pickup_time",
                    modifier = Modifier.weight(1f),
                )
            }

            Text(
                text = "只填取餐时刻时，截单时刻会按提前 30 分钟推算（标记为「推算截单」）。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            LeadMinutesSelector(
                label = "开团前提醒",
                selected = openOverride,
                defaultMinutes = defaultLeadMinutes,
                tagPrefix = "activity_open_lead",
                onChange = { openOverride = it },
            )
            LeadMinutesSelector(
                label = "截单前提醒",
                selected = cutoffOverride,
                defaultMinutes = defaultLeadMinutes,
                tagPrefix = "activity_cutoff_lead",
                onChange = { cutoffOverride = it },
            )

            OutlinedTextField(
                value = summary,
                onValueChange = { summary = it },
                label = { Text("活动摘要（如 双拼 13.8 元 / 周二下午团）") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("activity_summary"),
            )

            Text("开团处置", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GroupBuyDisposition.entries.forEach { item ->
                    FilterChip(
                        selected = disposition == item,
                        onClick = { disposition = item },
                        label = { Text(item.displayName) },
                        modifier = Modifier.testTag("activity_disposition_${item.name}"),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("已停接 / 截单", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "商家已停止接龙时打开，后续不再提醒",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = closed,
                    onCheckedChange = { closed = it },
                    modifier = Modifier.testTag("activity_closed_switch"),
                )
            }

            Button(
                onClick = {
                    val date = today.plusDays(dayOffset.toLong())
                    val openAt = openText.toMinuteOfDay()?.let { date.atTime(LocalTime.of(it / 60, it % 60)) }
                    val cutoffRaw = cutoffText.toMinuteOfDay()?.let { date.atTime(LocalTime.of(it / 60, it % 60)) }
                    val pickup = pickupText.toMinuteOfDay()?.let { date.atTime(LocalTime.of(it / 60, it % 60)) }
                    val cutoff = cutoffRaw ?: pickup?.minusMinutes(30)
                    onSave(
                        GroupBuyActivityDraft(
                            id = existing?.id,
                            merchantId = merchantId.orEmpty(),
                            channelEntryId = existing?.channelEntryId,
                            openAtEpochMillis = openAt?.atZone(zoneId)?.toInstant()?.toEpochMilli(),
                            cutoffAtEpochMillis = cutoff?.atZone(zoneId)?.toInstant()?.toEpochMilli(),
                            cutoffIsEstimated = cutoffRaw == null && cutoff != null,
                            pickupAtEpochMillis = pickup?.atZone(zoneId)?.toInstant()?.toEpochMilli(),
                            summary = summary,
                            isClosed = closed,
                            disposition = disposition,
                            openLeadMinutesOverride = openOverride,
                            cutoffLeadMinutesOverride = cutoffOverride,
                        )
                    )
                },
                enabled = merchantId != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_activity_button"),
            ) {
                Text(if (existing == null) "保存开团活动" else "保存修改")
            }

            if (existing != null && onDelete != null) {
                OutlinedButton(
                    onClick = { onDelete(existing.id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("delete_group_activity_button"),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("删除这场活动")
                }
            }

            Spacer(Modifier.height(48.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LeadMinutesSelector(
    label: String,
    selected: Int?,
    defaultMinutes: Int,
    tagPrefix: String,
    onChange: (Int?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = selected == null,
                onClick = { onChange(null) },
                label = { Text("默认 ${defaultMinutes} 分") },
                modifier = Modifier.testTag("${tagPrefix}_default"),
            )
            com.campuseats.reminder.GroupBuyReminderPlanner.PRESET_LEAD_MINUTES.forEach { preset ->
                FilterChip(
                    selected = selected == preset,
                    onClick = { onChange(preset) },
                    label = { Text("${preset} 分") },
                    modifier = Modifier.testTag("${tagPrefix}_$preset"),
                )
            }
        }
        var customText by remember(selected) {
            mutableStateOf(selected?.takeIf { it !in com.campuseats.reminder.GroupBuyReminderPlanner.PRESET_LEAD_MINUTES }?.toString().orEmpty())
        }
        OutlinedTextField(
            value = customText,
            onValueChange = { raw ->
                customText = raw
                val minutes = raw.trim().toIntOrNull()
                onChange(if (minutes != null && minutes in 0..120) minutes else null)
            },
            label = { Text("自定义分钟数（可选）", style = MaterialTheme.typography.labelSmall) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("${tagPrefix}_custom"),
        )
    }
}

@Composable
private fun TimeField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        placeholder = { Text("HH:mm") },
        singleLine = true,
        modifier = modifier.testTag(tag),
    )
}

private fun minuteToText(epochMillis: Long?, zoneId: ZoneId): String {
    if (epochMillis == null) return ""
    val time = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
    return "%02d:%02d".format(time.hour, time.minute)
}

private fun String.toMinuteOfDay(): Int? {
    val cleaned = trim().replace('：', ':')
    if (cleaned.isEmpty()) return null
    val parts = cleaned.split(':')
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}

/**
 * 「开团与线索」顶置场景化快捷入库条。
 */
@Composable
fun GroupQuickCaptureBar(
    onCreateActivity: () -> Unit,
    leadCount: Int,
    onPickScreenshot: () -> Unit = {},
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("group_quick_capture"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "快捷入库",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (leadCount > 0) "$leadCount 条线索待核实" else "手动新建一场开团活动",
                    style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = onPickScreenshot,
                modifier = Modifier.testTag("group_capture_pick"),
            ) {
                Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("截屏识别")
            }
            OutlinedButton(onClick = onCreateActivity) {
                Text("新建活动")
            }
        }
    }
}
