package com.campuseats.ui.merchant

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.campuseats.core.AppContainer
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.MerchantFilter
import com.campuseats.storage.MerchantProfile

/**
 * 「商家」一级 Tab：商家库搜索、筛选、分组、收藏截图批量导入与新建商家。
 * 筛选状态留在商家 feature 包内，不回流到根部壳层。
 */
@Composable
fun MerchantManagementTab(
    container: AppContainer,
    groups: List<CustomGroup>,
    onOpenDetail: (String) -> Unit,
    onLaunchPreferred: (MerchantProfile) -> Unit,
    onEditMerchant: (String) -> Unit,
    onCreateMerchant: () -> Unit,
    onCreateGroup: (String) -> Unit,
    onDeleteGroup: (String) -> Unit,
    onRestoreMerchant: (String) -> Unit = {},
    onImportFavorites: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    var filter by remember { mutableStateOf(MerchantFilter()) }
    val filteredMerchants by remember(filter) {
        container.merchantRepository.observeMerchants(filter)
    }.collectAsState(initial = emptyList())

    MerchantListScreen(
        merchants = filteredMerchants,
        groups = groups,
        filter = filter,
        onFilterChange = { filter = it },
        onCreateMerchant = onCreateMerchant,
        onOpenDetail = onOpenDetail,
        onLaunchPreferred = onLaunchPreferred,
        onEditMerchant = onEditMerchant,
        onCreateGroup = onCreateGroup,
        onDeleteGroup = onDeleteGroup,
        onRestoreMerchant = onRestoreMerchant,
        onImportFavorites = onImportFavorites,
        onBack = onBack,
        showTopBar = onBack != null,
    )
}
