package com.campuseats.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Store
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.MealRecord
import com.campuseats.storage.PantryItem
import com.campuseats.storage.displayTitle
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.isEligibleForDailyPool
import com.campuseats.ui.components.AddChannelEntryButton
import com.campuseats.ui.components.StancePill
import com.campuseats.ui.components.SupplyModePill
import com.campuseats.ui.meal.MealLedgerSection
import com.campuseats.ui.pantry.PantryHomeCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 五 Tab 信息架构（ADR-0008）：首页 = 今天吃什么 + 当日校园团餐；开团·囤货 = 开团活动与线索、
 * 囤货现货与历史批次；商家 = 商家库、分组与收藏截图导入；用餐记录 = 全部吃过 / 下单记录；我的 = 设置与数据。
 */
enum class HomeTab(val label: String, val subtitle: String) {
    HOME("首页", "今天吃什么 · 当日校园团餐"),
    GROUP_BUYS("开团·囤货", "开团活动与捕获线索 · 现货与历史批次"),
    MERCHANTS("商家", "商家库、分组与收藏截图导入"),
    MEALS("用餐记录", "全部吃过与下单记录"),
    PROFILE("我的", "设置、备份与解析偏好"),
}

/** 第 2 个底部 Tab 内部的顶部双页签：开团 / 囤货（ADR-0008 五 Tab 上限内合页）。 */
private enum class GroupSubtab(val label: String) {
    GROUP("开团"),
    PANTRY("囤货"),
}

data class HomeScreenSlots(
    val keepAliveHint: (@Composable () -> Unit)? = null,
    val urgentBanner: (@Composable () -> Unit)? = null,
    val updateBanner: (@Composable () -> Unit)? = null,
    val profileUpdateEntry: (@Composable () -> Unit)? = null,
    val eatQuickCapture: @Composable () -> Unit = {},
    val eatDecisionContent: (@Composable (List<MerchantProfile>) -> Unit)? = null,
    val priceCheckSection: @Composable () -> Unit = {},
    val groupQuickCapture: @Composable () -> Unit = {},
    val groupActivityContent: (@Composable (List<MerchantProfile>) -> Unit)? = null,
    val pantryBody: @Composable (Modifier, PaddingValues) -> Unit = { _, _ -> },
    val pantryPurchaseEntry: @Composable () -> Unit = {},
    val groupPurchaseGuide: @Composable () -> Unit = {},
    val todayCampusMeals: @Composable () -> Unit = {},
    val merchantManagementBody: @Composable () -> Unit = {},
    val tasteProfileEntry: @Composable () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    merchants: List<MerchantProfile>,
    slots: HomeScreenSlots,
    onOpenMerchants: () -> Unit,
    onCreateMerchant: (SupplyMode) -> Unit,
    onOpenMerchantDetail: (String) -> Unit,
    onLaunchPreferred: (MerchantProfile) -> Unit,
    onEditMerchant: (String) -> Unit,
    onOpenBackup: () -> Unit,
    onOpenByokSettings: () -> Unit,
    onOpenNotifySettings: () -> Unit,
    onOpenPickupPoints: () -> Unit = {},
    onOpenPriceCheckPlans: () -> Unit = {},
    keepAlivePending: Boolean = false,
    defaultProvince: String? = null,
    copyGuideDirectJump: Boolean = false,
    onToggleCopyGuideDirectJump: (Boolean) -> Unit = {},
    onResetCopyGuideDirectJump: () -> Unit = {},
    onOpenProvince: () -> Unit = {},
    mealRecords: List<MealRecord> = emptyList(),
    onEditMealRecord: (MealRecord) -> Unit = {},
    onCreateMealRecord: () -> Unit = {},
    pantryUrgent: List<PantryItem> = emptyList(),
    pantryStock: List<PantryItem> = emptyList(),
    pantryMerchantNames: Map<String, String> = emptyMap(),
    todayEpochDay: Int = 0,
    zoneId: ZoneId = ZoneId.systemDefault(),
    bookableActivities: List<GroupBuyActivity> = emptyList(),
    pendingPickupEntries: List<PendingPickupEntry> = emptyList(),
    homeMerchantNames: Map<String, String> = emptyMap(),
    onOpenGroupActivity: (GroupBuyActivity) -> Unit = {},
    pickupPointName: (String?) -> String? = { null },
) {
    var selectedTab by rememberSaveable { mutableStateOf(HomeTab.HOME) }
    var groupSubtab by rememberSaveable { mutableStateOf(GroupSubtab.GROUP) }

    val dailyMerchants = merchants.filter {
        it.merchant.supplyMode.feedsDailyRecommendation &&
            it.merchant.isEligibleForDailyPool(todayEpochDay)
    }
    val groupBuyMerchants = merchants.filter {
        it.merchant.supplyMode == SupplyMode.ONLINE_BAKERY ||
            it.merchant.supplyMode == SupplyMode.CAMPUS_GROUP_MEAL
    }
    val merchantNames = remember(merchants) {
        merchants.associate { it.merchant.id to it.merchant.name }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Column {
                        Text(
                            text = selectedTab.label,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("home_top_bar_title"),
                        )
                        Text(
                            text = selectedTab.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("home_top_bar_subtitle"),
                        )
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = selectedTab == HomeTab.HOME,
                    onClick = { selectedTab = HomeTab.HOME },
                    icon = { Icon(Icons.Default.Restaurant, contentDescription = null) },
                    label = { Text(HomeTab.HOME.label) },
                    modifier = Modifier.testTag("tab_HOME"),
                )
                NavigationBarItem(
                    selected = selectedTab == HomeTab.GROUP_BUYS,
                    onClick = { selectedTab = HomeTab.GROUP_BUYS },
                    icon = { Icon(Icons.AutoMirrored.Filled.EventNote, contentDescription = null) },
                    label = { Text(HomeTab.GROUP_BUYS.label) },
                    modifier = Modifier.testTag("tab_GROUP_BUYS"),
                )
                NavigationBarItem(
                    selected = selectedTab == HomeTab.MERCHANTS,
                    onClick = { selectedTab = HomeTab.MERCHANTS },
                    icon = { Icon(Icons.Default.Store, contentDescription = null) },
                    label = { Text(HomeTab.MERCHANTS.label) },
                    modifier = Modifier.testTag("tab_MERCHANTS"),
                )
                NavigationBarItem(
                    selected = selectedTab == HomeTab.MEALS,
                    onClick = { selectedTab = HomeTab.MEALS },
                    icon = { Icon(Icons.Default.ReceiptLong, contentDescription = null) },
                    label = { Text(HomeTab.MEALS.label) },
                    modifier = Modifier.testTag("tab_MEALS"),
                )
                NavigationBarItem(
                    selected = selectedTab == HomeTab.PROFILE,
                    onClick = { selectedTab = HomeTab.PROFILE },
                    icon = { Icon(Icons.Default.Person, contentDescription = null) },
                    label = { Text(HomeTab.PROFILE.label) },
                    modifier = Modifier.testTag("tab_PROFILE"),
                )
            }
        },
    ) { innerPadding ->
        when (selectedTab) {
            HomeTab.HOME -> WhatToEatTabBody(
                merchants = dailyMerchants,
                slots = slots,
                contentPadding = innerPadding,
                onCreateMerchant = { onCreateMerchant(SupplyMode.DELIVERY) },
                onOpenMerchants = onOpenMerchants,
                onOpenMerchantDetail = onOpenMerchantDetail,
                onLaunchPreferred = onLaunchPreferred,
                onEditMerchant = onEditMerchant,
                pantryUrgent = pantryUrgent,
                pantryStock = pantryStock,
                pantryMerchantNames = pantryMerchantNames,
                todayEpochDay = todayEpochDay,
                zoneId = zoneId,
                bookableActivities = bookableActivities,
                pendingPickupEntries = pendingPickupEntries,
                homeMerchantNames = homeMerchantNames,
                onOpenGroupActivity = onOpenGroupActivity,
                pickupPointName = pickupPointName,
                onOpenPantry = {
                    selectedTab = HomeTab.GROUP_BUYS
                    groupSubtab = GroupSubtab.PANTRY
                },
                onOpenAllGroupBuys = {
                    selectedTab = HomeTab.GROUP_BUYS
                    groupSubtab = GroupSubtab.GROUP
                },
            )
            HomeTab.GROUP_BUYS -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                TabRow(
                    selectedTabIndex = if (groupSubtab == GroupSubtab.GROUP) 0 else 1,
                    containerColor = MaterialTheme.colorScheme.background,
                ) {
                    GroupSubtab.entries.forEachIndexed { index, subtab ->
                        Tab(
                            selected = groupSubtab == subtab,
                            onClick = { groupSubtab = subtab },
                            text = { Text(subtab.label) },
                            modifier = Modifier.testTag("group_subtab_${subtab.name}"),
                        )
                    }
                }
                when (groupSubtab) {
                    GroupSubtab.GROUP -> Column(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        slots.groupPurchaseGuide()
                        GroupBuysAndLeadsTabBody(
                            merchants = groupBuyMerchants,
                            slots = slots,
                            contentPadding = PaddingValues(0.dp),
                            onCreateMerchant = { onCreateMerchant(SupplyMode.ONLINE_BAKERY) },
                            onOpenMerchants = onOpenMerchants,
                            onOpenMerchantDetail = onOpenMerchantDetail,
                            onLaunchPreferred = onLaunchPreferred,
                            onEditMerchant = onEditMerchant,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                    GroupSubtab.PANTRY -> Column(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        slots.pantryPurchaseEntry()
                        slots.pantryBody(
                            Modifier.weight(1f).fillMaxWidth(),
                            PaddingValues(0.dp),
                        )
                    }
                }
            }
            HomeTab.MERCHANTS -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                slots.merchantManagementBody()
            }
            HomeTab.MEALS -> MealRecordsTabBody(
                records = mealRecords,
                merchantNames = merchantNames,
                zoneId = zoneId,
                contentPadding = innerPadding,
                onEditMealRecord = onEditMealRecord,
                onCreateMealRecord = onCreateMealRecord,
            )
            HomeTab.PROFILE -> ProfileTabBody(
                contentPadding = innerPadding,
                keepAlivePending = keepAlivePending,
                defaultProvince = defaultProvince,
                onOpenProvince = onOpenProvince,
                onOpenBackup = onOpenBackup,
                onOpenNotifySettings = onOpenNotifySettings,
                onOpenByokSettings = onOpenByokSettings,
                onOpenPickupPoints = onOpenPickupPoints,
                onOpenPriceCheckPlans = onOpenPriceCheckPlans,
                updateEntry = slots.profileUpdateEntry,
                tasteProfileEntry = { slots.tasteProfileEntry() },
                copyGuideDirectJump = copyGuideDirectJump,
                onToggleCopyGuideDirectJump = onToggleCopyGuideDirectJump,
                onResetCopyGuideDirectJump = onResetCopyGuideDirectJump,
            )
        }
    }
}

@Composable
private fun MealRecordsTabBody(
    records: List<MealRecord>,
    merchantNames: Map<String, String>,
    zoneId: ZoneId,
    contentPadding: PaddingValues,
    onEditMealRecord: (MealRecord) -> Unit,
    onCreateMealRecord: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "共 ${records.size} 餐",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("meal_tab_summary"),
                )
                Text(
                    text = "按日分段，点任意一餐可补录价格与体感",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(
                onClick = onCreateMealRecord,
                modifier = Modifier.testTag("meal_tab_add"),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("记一餐")
            }
        }
        MealLedgerSection(
            records = records,
            merchantNames = merchantNames,
            zoneId = zoneId,
            onEditRecord = onEditMealRecord,
            contentPadding = PaddingValues(16.dp),
        )
    }
}

@Composable
private fun WhatToEatTabBody(
    merchants: List<MerchantProfile>,
    slots: HomeScreenSlots,
    contentPadding: PaddingValues,
    onCreateMerchant: () -> Unit,
    onOpenMerchants: () -> Unit,
    onOpenMerchantDetail: (String) -> Unit,
    onLaunchPreferred: (MerchantProfile) -> Unit,
    onEditMerchant: (String) -> Unit,
    pantryUrgent: List<PantryItem>,
    pantryStock: List<PantryItem>,
    pantryMerchantNames: Map<String, String>,
    todayEpochDay: Int,
    zoneId: ZoneId,
    bookableActivities: List<GroupBuyActivity>,
    pendingPickupEntries: List<PendingPickupEntry>,
    homeMerchantNames: Map<String, String>,
    onOpenGroupActivity: (GroupBuyActivity) -> Unit,
    pickupPointName: (String?) -> String?,
    onOpenPantry: () -> Unit,
    onOpenAllGroupBuys: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        slots.keepAliveHint?.let { hint -> item { hint() } }
        slots.updateBanner?.let { banner -> item { banner() } }
        slots.urgentBanner?.let { banner -> item { banner() } }
        item {
            PantryHomeCard(
                urgent = pantryUrgent,
                stock = pantryStock,
                merchantNames = pantryMerchantNames,
                todayEpochDay = todayEpochDay,
                onClick = onOpenPantry,
            )
        }
        item {
            HomePendingPickupSection(
                entries = pendingPickupEntries,
                todayEpochDay = todayEpochDay.toLong(),
                zoneId = zoneId,
                pickupPointName = pickupPointName,
                onOpenActivity = onOpenGroupActivity,
            )
        }
        item {
            HomeBookableMealsSection(
                activities = bookableActivities,
                merchantNames = homeMerchantNames,
                todayEpochDay = todayEpochDay.toLong(),
                zoneId = zoneId,
                onOpenActivity = onOpenGroupActivity,
                onOpenAll = onOpenAllGroupBuys,
            )
        }
        item { slots.todayCampusMeals() }

        if (slots.eatDecisionContent != null) {
            item { slots.eatDecisionContent.invoke(merchants) }
        } else if (merchants.isEmpty()) {
            item {
                HomeEmptyGuideCard(
                    title = "还没有常吃或团餐商家",
                    description = "先把常点的美团 / 淘宝闪购外卖店或校园团餐团长录入商家库，配置首选渠道入口后即可一键直达点单。",
                    actionText = "添加第一家商家",
                    onAction = onCreateMerchant,
                    tag = "eat_empty_guide",
                )
            }
        } else {
            item {
                val eligibleCount = merchants.count { it.merchant.stance != MerchantStance.AVOID }
                HomeOverviewBanner(
                    title = "今日可选商家池",
                    subtitle = "共 ${merchants.size} 家（推荐候选 $eligibleCount 家，已自动避开「避雷」商家）",
                    onManageClick = onOpenMerchants,
                )
            }
            items(merchants.take(6), key = { it.merchant.id }) { profile ->
                HomeQuickMerchantCard(
                    profile = profile,
                    onClick = { onOpenMerchantDetail(profile.merchant.id) },
                    onLaunchPreferred = { onLaunchPreferred(profile) },
                    onEdit = { onEditMerchant(profile.merchant.id) },
                )
            }
        }

        item { slots.eatQuickCapture() }
        item { slots.priceCheckSection() }
    }
}

@Composable
private fun GroupBuysAndLeadsTabBody(
    merchants: List<MerchantProfile>,
    slots: HomeScreenSlots,
    contentPadding: PaddingValues,
    onCreateMerchant: () -> Unit,
    onOpenMerchants: () -> Unit,
    onOpenMerchantDetail: (String) -> Unit,
    onLaunchPreferred: (MerchantProfile) -> Unit,
    onEditMerchant: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(contentPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        slots.keepAliveHint?.let { hint -> item { hint() } }
        item { slots.groupQuickCapture() }

        if (slots.groupActivityContent != null) {
            item { slots.groupActivityContent.invoke(merchants) }
        } else if (merchants.isEmpty()) {
            item {
                HomeEmptyGuideCard(
                    title = "还没有开团追踪商家",
                    description = "添加关注的线上团购店（微店 / 快团团 / 群接龙）或校园团餐群，后续可统一汇总开团活动与捕获线索。",
                    actionText = "添加开团商家",
                    onAction = onCreateMerchant,
                    tag = "group_empty_guide",
                )
            }
        } else {
            item {
                HomeOverviewBanner(
                    title = "已追踪开团商家",
                    subtitle = "共 ${merchants.size} 家（涵盖校园团餐与线上团购）",
                    onManageClick = onOpenMerchants,
                )
            }
            items(merchants.take(6), key = { it.merchant.id }) { profile ->
                HomeQuickMerchantCard(
                    profile = profile,
                    onClick = { onOpenMerchantDetail(profile.merchant.id) },
                    onLaunchPreferred = { onLaunchPreferred(profile) },
                    onEdit = { onEditMerchant(profile.merchant.id) },
                )
            }
        }
    }
}

@Composable
private fun HomeEmptyGuideCard(
    title: String,
    description: String,
    actionText: String,
    onAction: () -> Unit,
    tag: String,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Button(onClick = onAction) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(actionText)
            }
        }
    }
}

@Composable
private fun HomeOverviewBanner(
    title: String,
    subtitle: String,
    onManageClick: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = onManageClick,
                modifier = Modifier.testTag("home_manage_merchants"),
            ) {
                Text("全部")
            }
        }
    }
}

@Composable
private fun HomeQuickMerchantCard(
    profile: MerchantProfile,
    onClick: () -> Unit,
    onLaunchPreferred: () -> Unit,
    onEdit: () -> Unit,
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = profile.merchant.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SupplyModePill(profile.merchant.supplyMode)
                    StancePill(profile.merchant.stance)
                }
                profile.preferredChannel?.let { preferred ->
                    Text(
                        text = "首选入口：${preferred.displayTitle()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (profile.channels.isEmpty()) {
                AddChannelEntryButton(onEdit = onEdit)
            } else {
                FilledTonalButton(
                    onClick = onLaunchPreferred,
                    modifier = Modifier.testTag("launch_preferred_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("直达")
                }
            }
        }
    }
}


/**
 * 首页「今日校园团餐」联动卡：只列今天有开团 / 截单 / 取餐时刻的校园团餐活动，
 * 点击直达活动详情，避免用户再从「开团」Tab 里翻找。
 */
@Composable
fun TodayCampusMealsSection(
    activities: List<GroupBuyActivity>,
    merchantNames: Map<String, String>,
    zoneId: ZoneId,
    onOpenActivity: (GroupBuyActivity) -> Unit,
) {
    val timeFormat = remember { DateTimeFormatter.ofPattern("HH:mm") }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("today_campus_meals"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "今日校园团餐",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (activities.isEmpty()) "今天暂无" else "${activities.size} 场",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (activities.isEmpty()) {
                Text(
                    text = "群消息或截屏捕获到校园团餐后，会自动汇总到这里。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                activities.take(3).forEach { activity ->
                    val times = buildList {
                        activity.openAtEpochMillis?.let { add("开团 " + Instant.ofEpochMilli(it).atZone(zoneId).format(timeFormat)) }
                        activity.cutoffAtEpochMillis?.let { add("截单 " + Instant.ofEpochMilli(it).atZone(zoneId).format(timeFormat)) }
                        activity.pickupAtEpochMillis?.let { add("取餐 " + Instant.ofEpochMilli(it).atZone(zoneId).format(timeFormat)) }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenActivity(activity) }
                            .padding(vertical = 6.dp)
                            .testTag("today_meal_${activity.id}"),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = times.joinToString(" · ").ifEmpty { "今日" },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = merchantNames[activity.merchantId] ?: "商家已删除",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (activity.summary.isNotBlank()) {
                                Text(
                                    text = activity.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Text(
                            text = activity.disposition.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
