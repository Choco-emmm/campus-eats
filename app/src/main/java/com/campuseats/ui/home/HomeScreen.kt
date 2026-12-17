package com.campuseats.ui.home

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.campuseats.storage.ActivityListSegment
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.PantryItem
import com.campuseats.storage.PendingPickupEntry
import com.campuseats.storage.displayTitle
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MealHomeSection
import com.campuseats.storage.MealPlanningPreferences
import com.campuseats.storage.MealPlanningScene
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.isEligibleForDailyPool
import com.campuseats.ui.components.AddChannelEntryButton
import com.campuseats.ui.components.StancePill
import com.campuseats.ui.components.SupplyModePill
import java.time.LocalDate
import java.time.ZoneId

/**
 * 四 Tab 信息架构（ADR-0017，替代 ADR-0008 五 Tab）：今日 = 紧迫度行动台；
 * 开团·囤货 = 开团活动与线索、囤货现货与历史批次；商家 = 商家库、分组与收藏截图导入；我的 = 设置与数据。
 * 用餐记录不再独占底部 Tab，收拢至今日顶栏图标与我的页「用餐复盘」卡片双入口。
 */
enum class HomeTab(val label: String, val subtitle: String) {
    TODAY("今日", "此刻能跟的团与今日待办"),
    GROUP_BUYS("开团·囤货", "开团活动与捕获线索 · 现货与历史批次"),
    MERCHANTS("商家", "商家库、分组与收藏截图导入"),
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
    val eatDecisionContent: (@Composable (List<MerchantProfile>, Long, MealSlot) -> Unit)? = null,
    val priceCheckSection: @Composable () -> Unit = {},
    val groupQuickCapture: @Composable () -> Unit = {},
    val groupActivityContent: (@Composable (List<MerchantProfile>, ActivityListSegment, GroupBuyActivityMode?) -> Unit)? = null,
    val pantryBody: @Composable (Modifier, PaddingValues) -> Unit = { _, _ -> },
    val pantryPurchaseEntry: @Composable () -> Unit = {},
    val groupPurchaseGuide: @Composable () -> Unit = {},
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
    onOpenScheduleReminder: () -> Unit = {},
    onOpenMealPlanningPreferences: () -> Unit = {},
    mealPlanningPreferences: MealPlanningPreferences = MealPlanningPreferences(),
    todayEpochDay: Int = 0,
    mealTargetEpochDay: Long = todayEpochDay.toLong(),
    mealTargetSlot: MealSlot = MealSlot.LUNCH,
    onMealTargetDateChange: (Long) -> Unit = {},
    onMealTargetSlotChange: (MealSlot) -> Unit = {},
    mealPlanningOnboardingPending: Boolean = false,
    onSkipMealPlanningOnboarding: () -> Unit = {},
    keepAlivePending: Boolean = false,
    defaultProvince: String? = null,
    copyGuideDirectJump: Boolean = false,
    onToggleCopyGuideDirectJump: (Boolean) -> Unit = {},
    onResetCopyGuideDirectJump: () -> Unit = {},
    onOpenProvince: () -> Unit = {},
    onOpenMealLedger: () -> Unit = {},
    onOpenSmartCapture: () -> Unit = {},
    onOpenPoolRules: () -> Unit = {},
    pantryUrgent: List<PantryItem> = emptyList(),
    pantryStock: List<PantryItem> = emptyList(),
    pantryMerchantNames: Map<String, String> = emptyMap(),
    zoneId: ZoneId = ZoneId.systemDefault(),
    bookableActivities: List<GroupBuyActivity> = emptyList(),
    pendingVerificationActivities: List<GroupBuyActivity> = emptyList(),
    pendingPickupEntries: List<PendingPickupEntry> = emptyList(),
    homeMerchantNames: Map<String, String> = emptyMap(),
    onOpenGroupActivity: (GroupBuyActivity) -> Unit = {},
    onCompleteCampusActivity: (String) -> Unit = {},
    pickupPointName: (String?) -> String? = { null },
) {
    var selectedTab by rememberSaveable { mutableStateOf(HomeTab.TODAY) }
    var groupSubtab by rememberSaveable { mutableStateOf(GroupSubtab.GROUP) }
    // 进入开团 Tab 时分段的预选值：首页兜底直达「待核实」时写入，普通「查看全部」回到可订中。
    var groupInitialMode by rememberSaveable { mutableStateOf<GroupBuyActivityMode?>(null) }
    var groupInitialSegment by rememberSaveable { mutableStateOf(ActivityListSegment.BOOKABLE) }

    val daily = MealPlanningScene.DELIVERY in mealPlanningPreferences.enabledScenes
    val groups = MealPlanningScene.GROUP_BUYS in mealPlanningPreferences.enabledScenes
    val pantry = MealPlanningScene.PANTRY in mealPlanningPreferences.enabledScenes
    val singleTab = when {
        groups && !pantry -> GroupSubtab.GROUP
        pantry && !groups -> GroupSubtab.PANTRY
        else -> null
    }
    val groupLabel = singleTab?.label ?: HomeTab.GROUP_BUYS.label
    val dailyMerchants = merchants.filter {
        it.merchant.supplyMode.feedsDailyRecommendation &&
            it.merchant.isEligibleForDailyPool(mealTargetEpochDay.toInt())
    }
    val groupBuyMerchants = merchants.filter { profile ->
        profile.merchant.supplyMode == SupplyMode.ONLINE_BAKERY ||
            profile.merchant.supplyMode == SupplyMode.CAMPUS_GROUP_MEAL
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
                            text = if (selectedTab == HomeTab.GROUP_BUYS && !(groups && pantry)) {
                                groupSubtab.label
                            } else selectedTab.label,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("home_top_bar_title"),
                        )
                        Text(
                            text = when {
                                selectedTab == HomeTab.TODAY && !groups -> "今日待办"
                                selectedTab != HomeTab.GROUP_BUYS || groups && pantry -> selectedTab.subtitle
                                groupSubtab == GroupSubtab.GROUP -> "开团活动与捕获线索"
                                else -> "现货与历史批次"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("home_top_bar_subtitle"),
                        )
                    }
                },
                actions = {
                    // 顶栏常驻全局「+」：选图 / 拍照 / 粘贴群文本，由智能捕获路由判别意图。
                    IconButton(
                        onClick = onOpenSmartCapture,
                        modifier = Modifier.testTag("topbar_smart_capture"),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "智能捕获")
                    }
                    // 双入口之一：今日页右上角直达用餐记录完整列表（另一入口在「我的」页复盘卡片）。
                    if (daily && selectedTab == HomeTab.TODAY) {
                        IconButton(
                            onClick = onOpenMealLedger,
                            modifier = Modifier.testTag("topbar_meal_ledger"),
                        ) {
                            Icon(Icons.Default.ReceiptLong, contentDescription = "用餐记录")
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = selectedTab == HomeTab.TODAY,
                    onClick = { selectedTab = HomeTab.TODAY },
                    icon = { Icon(Icons.Default.Restaurant, contentDescription = null) },
                    label = { Text(HomeTab.TODAY.label) },
                    modifier = Modifier.testTag("tab_TODAY"),
                )
                if (groups || pantry) NavigationBarItem(
                    selected = selectedTab == HomeTab.GROUP_BUYS,
                    onClick = {
                        if (selectedTab != HomeTab.GROUP_BUYS) {
                            groupInitialMode = null
                            groupInitialSegment = ActivityListSegment.BOOKABLE
                        }
                        singleTab?.let { groupSubtab = it }
                        selectedTab = HomeTab.GROUP_BUYS
                    },
                    icon = { Icon(Icons.AutoMirrored.Filled.EventNote, contentDescription = null) },
                    label = { Text(groupLabel) },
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
            HomeTab.TODAY -> TodayActionHomeBody(
                merchants = dailyMerchants,
                slots = if (groups) slots else slots.copy(keepAliveHint = null),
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
                showGroupOverview = MealHomeSection.GROUP_OVERVIEW in mealPlanningPreferences.homeSections &&
                    groups,
                showFlipCards = daily && MealHomeSection.FLIP_CARDS in mealPlanningPreferences.homeSections,
                mealPlanningOnboardingPending = mealPlanningOnboardingPending,
                onOpenMealPlanningPreferences = onOpenMealPlanningPreferences,
                onSkipMealPlanningOnboarding = onSkipMealPlanningOnboarding,
                mealTargetEpochDay = mealTargetEpochDay,
                mealTargetSlot = mealTargetSlot,
                todayEpochDayLong = todayEpochDay.toLong(),
                availableMealSlots = (mealPlanningPreferences.usualMealSlots + MealSlot.LATE_NIGHT)
                    .sortedBy { it.ordinal },
                onMealTargetDateChange = onMealTargetDateChange,
                onMealTargetSlotChange = onMealTargetSlotChange,
                pendingVerificationActivities = pendingVerificationActivities,
                pendingPickupEntries = pendingPickupEntries,
                homeMerchantNames = homeMerchantNames,
                onOpenGroupActivity = onOpenGroupActivity,
                onCompleteCampusActivity = onCompleteCampusActivity,
                pickupPointName = pickupPointName,
                onOpenPantry = {
                    selectedTab = HomeTab.GROUP_BUYS
                    groupSubtab = GroupSubtab.PANTRY
                },
                onOpenAllGroupBuys = {
                    groupInitialSegment = ActivityListSegment.BOOKABLE
                    groupInitialMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL
                    selectedTab = HomeTab.GROUP_BUYS
                    groupSubtab = GroupSubtab.GROUP
                },
                onOpenPendingVerification = {
                    groupInitialMode = null
                    groupInitialSegment = ActivityListSegment.PENDING_VERIFICATION
                    selectedTab = HomeTab.GROUP_BUYS
                    groupSubtab = GroupSubtab.GROUP
                },
            )
            HomeTab.GROUP_BUYS -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (groups && pantry) TabRow(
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
                        if (pantry) slots.groupPurchaseGuide()
                        GroupBuysAndLeadsTabBody(
                            merchants = groupBuyMerchants,
                            slots = slots,
                            contentPadding = PaddingValues(0.dp),
                            initialSegment = groupInitialSegment,
                            initialMode = groupInitialMode,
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
                        if (pantry) slots.pantryPurchaseEntry()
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
            HomeTab.PROFILE -> ProfileTabBody(
                dailyEnabled = daily,
                groupsEnabled = groups,
                pantryEnabled = pantry,
                contentPadding = innerPadding,
                keepAlivePending = keepAlivePending,
                defaultProvince = defaultProvince,
                onOpenProvince = onOpenProvince,
                onOpenBackup = onOpenBackup,
                onOpenNotifySettings = onOpenNotifySettings,
                onOpenByokSettings = onOpenByokSettings,
                onOpenPickupPoints = onOpenPickupPoints,
                onOpenScheduleReminder = onOpenScheduleReminder,
                onOpenMealPlanningPreferences = onOpenMealPlanningPreferences,
                onOpenMealLedger = onOpenMealLedger,
                onOpenPoolRules = onOpenPoolRules,
                updateEntry = slots.profileUpdateEntry,
                tasteProfileEntry = { slots.tasteProfileEntry() },
                copyGuideDirectJump = copyGuideDirectJump,
                onToggleCopyGuideDirectJump = onToggleCopyGuideDirectJump,
                onResetCopyGuideDirectJump = onResetCopyGuideDirectJump,
            )
        }
    }
}

/**
 * 今日行动台（ADR-0017）：按当下决策紧迫度自上而下排列——
 * ① 单行异常 / 紧急状态条（权限保活异常、极近截团，仅在出现时占位）；
 * ② 此刻能跟的团（可订中 + 临近截团置顶，无团时折叠为单行）；
 * ③ 今日待办（今日待取餐 + 临期囤货紧凑合区，无事项完全隐藏）；
 * ④ 下一顿吃什么（实时推荐区，宿主见 `ui/eat/WhatToEatSection`）。
 */
@Composable
private fun TodayActionHomeBody(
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
    showGroupOverview: Boolean,
    showFlipCards: Boolean,
    mealPlanningOnboardingPending: Boolean,
    onOpenMealPlanningPreferences: () -> Unit,
    onSkipMealPlanningOnboarding: () -> Unit,
    mealTargetEpochDay: Long,
    mealTargetSlot: MealSlot,
    todayEpochDayLong: Long,
    availableMealSlots: List<MealSlot>,
    onMealTargetDateChange: (Long) -> Unit,
    onMealTargetSlotChange: (MealSlot) -> Unit,
    pendingVerificationActivities: List<GroupBuyActivity>,
    pendingPickupEntries: List<PendingPickupEntry>,
    homeMerchantNames: Map<String, String>,
    onOpenGroupActivity: (GroupBuyActivity) -> Unit,
    onCompleteCampusActivity: (String) -> Unit = {},
    pickupPointName: (String?) -> String?,
    onOpenPantry: () -> Unit,
    onOpenAllGroupBuys: () -> Unit,
    onOpenPendingVerification: () -> Unit = {},
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .testTag("home_today_action_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (mealPlanningOnboardingPending) {
            item {
                MealPlanningOnboardingCard(
                    onOpenPreferences = onOpenMealPlanningPreferences,
                    onSkip = onSkipMealPlanningOnboarding,
                )
            }
        }
        if (showFlipCards || showGroupOverview) item {
            HomeMealTargetSelector(
                todayEpochDay = todayEpochDayLong,
                selectedEpochDay = mealTargetEpochDay,
                selectedSlot = mealTargetSlot,
                availableSlots = availableMealSlots,
                onSelectDate = onMealTargetDateChange,
                onSelectSlot = onMealTargetSlotChange,
            )
        }

        // ① 单行异常 / 紧急状态条
        slots.keepAliveHint?.let { hint -> item { hint() } }
        slots.updateBanner?.let { banner -> item { banner() } }
        slots.urgentBanner?.let { banner -> item { banner() } }

        // ② 此刻能跟的团：无团时折叠为单行，不占首屏空间。
        val targetCampusSlot = when (mealTargetSlot) {
            MealSlot.BREAKFAST -> com.campuseats.storage.CampusMealSlot.BREAKFAST
            MealSlot.LUNCH -> com.campuseats.storage.CampusMealSlot.LUNCH
            MealSlot.DINNER -> com.campuseats.storage.CampusMealSlot.DINNER
            else -> null
        }
        val activitiesForTarget = bookableActivities.filter { activity ->
            val day = com.campuseats.storage.HomeGroupSummary.displayMealDate(activity, zoneId)?.toEpochDay()
            (day == null || day == mealTargetEpochDay) &&
                (targetCampusSlot == null && activity.mealSlot == null ||
                    targetCampusSlot != null && (activity.mealSlot == null || activity.mealSlot == targetCampusSlot))
        }
        if (showGroupOverview) item {
            if (activitiesForTarget.isEmpty()) {
                HomeBookableMealsFoldedEmpty(targetLabel = "${LocalDate.ofEpochDay(mealTargetEpochDay).monthValue}月${LocalDate.ofEpochDay(mealTargetEpochDay).dayOfMonth}日 ${mealTargetSlot.displayName}")
            } else {
                HomeBookableMealsSection(
                    activities = activitiesForTarget,
                    merchantNames = homeMerchantNames,
                    todayEpochDay = todayEpochDay.toLong(),
                    targetLabel = "${LocalDate.ofEpochDay(mealTargetEpochDay).let { it.monthValue.toString() + "月" + it.dayOfMonth + "日" }} ${mealTargetSlot.displayName}",
                    zoneId = zoneId,
                    onOpenActivity = onOpenGroupActivity,
                    onOpenAll = onOpenAllGroupBuys,
                )
            }
        }

        // ②.5 待核实开团兜底：近 24 小时新落库、缺时间 / 低置信度、尚未归档的活动。
        item {
            HomePendingVerificationSection(
                activities = pendingVerificationActivities,
                onClick = onOpenPendingVerification,
            )
        }

        // ③ 今日待办：待取餐 + 临期囤货合区，两边都空时整区隐藏。
        item {
            HomeTodayTodosSection(
                pending = pendingPickupEntries,
                pantryUrgent = pantryUrgent,
                pantryStock = pantryStock,
                pantryMerchantNames = pantryMerchantNames,
                todayEpochDay = todayEpochDay.toLong(),
                zoneId = zoneId,
                pickupPointName = pickupPointName,
                onOpenPending = onOpenGroupActivity,
                onOpenPantry = onOpenPantry,
                onCompleteCampusActivity = onCompleteCampusActivity,
            )
        }

        // ④ 下一顿吃什么：实时推荐区。
        if (!showFlipCards) {
            // 用户隐藏了首页选餐区块，候选与记录保留，其他待办仍照常显示。
        } else if (slots.eatDecisionContent != null) {
            item { slots.eatDecisionContent.invoke(merchants, mealTargetEpochDay, mealTargetSlot) }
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
    }
}

@Composable
private fun MealPlanningOnboardingCard(
    onOpenPreferences: () -> Unit,
    onSkip: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag("meal_planning_onboarding"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("让首页更懂你", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                "常吃哪几顿会影响翻牌和帮我安排，之后可以在「我的」修改。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenPreferences, modifier = Modifier.testTag("meal_planning_onboarding_setup")) {
                    Text("设置习惯")
                }
                OutlinedButton(onClick = onSkip, modifier = Modifier.testTag("meal_planning_onboarding_skip")) {
                    Text("先逛逛")
                }
            }
        }
    }
}
/** 「此刻能跟的团」空态折叠单行：没有可订中 / 临近截团的团时占位一行，提示首屏位置。 */
@Composable
private fun HomeBookableMealsFoldedEmpty(targetLabel: String) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_bookable_meals_empty"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "$targetLabel 暂无可跟的团",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "对应日期和餐段的活动会显示在这里",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GroupBuysAndLeadsTabBody(
    merchants: List<MerchantProfile>,
    slots: HomeScreenSlots,
    contentPadding: PaddingValues,
    initialSegment: ActivityListSegment,
    initialMode: GroupBuyActivityMode?,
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
            item { slots.groupActivityContent.invoke(merchants, initialSegment, initialMode) }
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
