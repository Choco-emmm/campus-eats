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
    onImportGroupList: () -> Unit = {},
    onBack: (() -> Unit)? = null,
) {
    // 筛选状态是这个 Tab 的唯一真相来源：Chip 的选中态与列表内容都从同一份 filter 派生。
    // 列表不再靠「换 Flow 实例」驱动，而是在同一帧内由 allMerchants + filter 同步推导，
    // 避免 Chip 已变、列表仍停在上一次筛选结果的时序差（#165 / #178）。
    var filter by remember { mutableStateOf(MerchantFilter()) }
    val allMerchants by remember {
        container.merchantRepository.observeAllMerchants()
    }.collectAsState(initial = emptyList())
    val filteredMerchants = remember(allMerchants, filter) {
        container.merchantRepository.filterMerchants(allMerchants, filter)
    }

    // 非搜索类筛选变化时由 MerchantListScreen 内部通过 LazyListState 回到顶部，
    // 避免整棵子树重建把底部筛选面板（BottomSheet）中途关闭（同时保留 #178 回到顶部语义）。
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
        onImportGroupList = onImportGroupList,
        onBack = onBack,
        showTopBar = onBack != null,
    )
}
