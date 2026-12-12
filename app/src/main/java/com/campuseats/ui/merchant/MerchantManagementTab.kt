package com.campuseats.ui.merchant

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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

    // 非搜索类筛选变化时整体重建列表组合，等价于「回到列表顶部」：LazyColumn 会以
    // 「当前首个可见项」为锚点保持滚动位置，否则刚被筛选进来的商家（例如「含已归档」
    // 带回的归档项，按 updatedAt 排在首位）会被插到视口上方，用户看到的是
    // 「点了 Chip 但列表没变」（#178）。搜索词变化不进 key，避免每敲一个字就重建、
    // 打断输入框焦点与输入法。
    key(filter.copy(query = "")) {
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
}
