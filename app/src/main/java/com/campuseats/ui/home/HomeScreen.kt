package com.campuseats.ui.home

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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Storefront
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.components.StancePill
import com.campuseats.ui.components.SupplyModePill

enum class HomeTab(val label: String) {
    WHAT_TO_EAT("今天吃什么"),
    GROUP_BUYS_AND_LEADS("开团与线索"),
}

/**
 * Clean extension slots for the Dual-Tab Home Shell so Tickets #12–#16 can plug in
 * recommendation cards, urgent banners, quick capture bars, check-in, price-check plans,
 * and group-buy/leads sections with minimal merge conflicts.
 */
data class HomeScreenSlots(
    val urgentBanner: @Composable () -> Unit = {},
    val eatQuickCapture: @Composable () -> Unit = {},
    val eatDecisionContent: (@Composable (List<MerchantProfile>) -> Unit)? = null,
    val priceCheckSection: @Composable () -> Unit = {},
    val groupQuickCapture: @Composable () -> Unit = {},
    val groupActivityContent: (@Composable (List<MerchantProfile>) -> Unit)? = null,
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
    onOpenBackup: () -> Unit,
    onOpenByokSettings: () -> Unit,
    onOpenNotifySettings: () -> Unit,
) {
    var selectedTab by rememberSaveable { mutableStateOf(HomeTab.WHAT_TO_EAT) }

    val dailyMerchants = merchants.filter {
        it.merchant.supplyMode == SupplyMode.DELIVERY ||
            it.merchant.supplyMode == SupplyMode.CAMPUS_GROUP_MEAL
    }
    val groupBuyMerchants = merchants.filter {
        it.merchant.supplyMode == SupplyMode.ONLINE_BAKERY ||
            it.merchant.supplyMode == SupplyMode.CAMPUS_GROUP_MEAL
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
                        )
                        Text(
                            text = "本地优先 · 已收录 ${merchants.size} 家商家",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = onOpenNotifySettings,
                        modifier = Modifier.testTag("open_notify_settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Notifications,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("监听")
                    }
                    TextButton(
                        onClick = onOpenByokSettings,
                        modifier = Modifier.testTag("open_byok_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("L2 解析")
                    }
                    TextButton(
                        onClick = onOpenBackup,
                        modifier = Modifier.testTag("open_backup_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Backup,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("备份")
                    }
                    TextButton(
                        onClick = onOpenMerchants,
                        modifier = Modifier.testTag("open_merchants_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Storefront,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("商家管理")
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = selectedTab == HomeTab.WHAT_TO_EAT,
                    onClick = { selectedTab = HomeTab.WHAT_TO_EAT },
                    icon = { Icon(Icons.Default.Restaurant, contentDescription = null) },
                    label = { Text(HomeTab.WHAT_TO_EAT.label) },
                    modifier = Modifier.testTag("tab_WHAT_TO_EAT"),
                )
                NavigationBarItem(
                    selected = selectedTab == HomeTab.GROUP_BUYS_AND_LEADS,
                    onClick = { selectedTab = HomeTab.GROUP_BUYS_AND_LEADS },
                    icon = { Icon(Icons.AutoMirrored.Filled.EventNote, contentDescription = null) },
                    label = { Text(HomeTab.GROUP_BUYS_AND_LEADS.label) },
                    modifier = Modifier.testTag("tab_GROUP_BUYS_AND_LEADS"),
                )
            }
        },
    ) { innerPadding ->
        when (selectedTab) {
            HomeTab.WHAT_TO_EAT -> WhatToEatTabBody(
                merchants = dailyMerchants,
                slots = slots,
                contentPadding = innerPadding,
                onCreateMerchant = { onCreateMerchant(SupplyMode.DELIVERY) },
                onOpenMerchants = onOpenMerchants,
                onOpenMerchantDetail = onOpenMerchantDetail,
                onLaunchPreferred = onLaunchPreferred,
            )
            HomeTab.GROUP_BUYS_AND_LEADS -> GroupBuysAndLeadsTabBody(
                merchants = groupBuyMerchants,
                slots = slots,
                contentPadding = innerPadding,
                onCreateMerchant = { onCreateMerchant(SupplyMode.ONLINE_BAKERY) },
                onOpenMerchants = onOpenMerchants,
                onOpenMerchantDetail = onOpenMerchantDetail,
                onLaunchPreferred = onLaunchPreferred,
            )
        }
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
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { slots.urgentBanner() }
        item { slots.eatQuickCapture() }

        if (slots.eatDecisionContent != null) {
            item { slots.eatDecisionContent.invoke(merchants) }
        } else if (merchants.isEmpty()) {
            item {
                HomeEmptyGuideCard(
                    title = "还没有常吃或团餐商家",
                    description = "先把常点的美团 / 淘宝闪购外卖店或校园团餐团长录入商家库，配置首选渠道入口后即可一键直达点单。",
                    actionText = "添加第一家商家",
                    onAction = onCreateMerchant,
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
                )
            }
        }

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
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { slots.groupQuickCapture() }

        if (slots.groupActivityContent != null) {
            item { slots.groupActivityContent.invoke(merchants) }
        } else if (merchants.isEmpty()) {
            item {
                HomeEmptyGuideCard(
                    title = "还没有开团追踪商家",
                    description = "添加关注的线上面包店（微店 / 快团团 / 群接龙）或校园团餐群，后续可统一汇总开团活动与捕获线索。",
                    actionText = "添加开团商家",
                    onAction = onCreateMerchant,
                )
            }
        } else {
            item {
                HomeOverviewBanner(
                    title = "已追踪开团商家",
                    subtitle = "共 ${merchants.size} 家（涵盖校园团餐与线上面包）",
                    onManageClick = onOpenMerchants,
                )
            }
            items(merchants.take(6), key = { it.merchant.id }) { profile ->
                HomeQuickMerchantCard(
                    profile = profile,
                    onClick = { onOpenMerchantDetail(profile.merchant.id) },
                    onLaunchPreferred = { onLaunchPreferred(profile) },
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
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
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
            OutlinedButton(onClick = onManageClick) {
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
                        text = "首选入口：${preferred.platform.displayName} · ${preferred.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            FilledTonalButton(onClick = onLaunchPreferred) {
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
