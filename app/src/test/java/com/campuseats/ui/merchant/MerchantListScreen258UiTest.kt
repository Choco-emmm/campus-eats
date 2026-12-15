package com.campuseats.ui.merchant

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.MerchantFilter
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.waitForTag
import com.campuseats.testutil.waitForText
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantListScreen258UiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun compactTopBar_foldsImportsAndGroupsIntoMoreMenu_whileEmptyStateKeepsDirectGuides() {
        var favoritesClicks = 0
        var groupListClicks = 0
        val sample = TestFixtures.merchantProfile(id = "m-1", name = "卷满满", stance = MerchantStance.TO_EXPLORE)

        composeRule.setThemedContent {
            MerchantListScreen(
                merchants = listOf(sample),
                groups = listOf(CustomGroup(id = "g-1", name = "甜品", sortOrder = 0, createdAtEpochMillis = 0L)),
                filter = MerchantFilter(),
                onFilterChange = {},
                onCreateMerchant = {},
                onOpenDetail = {},
                onLaunchPreferred = {},
                onEditMerchant = {},
                onCreateGroup = {},
                onDeleteGroup = {},
                onImportFavorites = { favoritesClicks++ },
                onImportGroupList = { groupListClicks++ },
                showTopBar = false,
            )
        }

        // 单行吸顶搜索栏可见，低频导入按钮不再常驻顶栏
        composeRule.onNodeWithTag("merchant_compact_top_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_search_input").assertIsDisplayed()
        composeRule.onAllNodesWithTag("merchant_import_favorites").assertCountEquals(0)
        composeRule.onAllNodesWithTag("merchant_import_group_list").assertCountEquals(0)

        // 从「更多」菜单触发收藏截图导入
        composeRule.onNodeWithTag("merchant_more_menu_button").performClick()
        composeRule.waitForTag("merchant_import_favorites").assertIsDisplayed().performClick()
        assertThat(favoritesClicks).isEqualTo(1)

        // 从「更多」菜单触发群列表导入
        composeRule.onNodeWithTag("merchant_more_menu_button").performClick()
        composeRule.waitForTag("merchant_import_group_list").assertIsDisplayed().performClick()
        assertThat(groupListClicks).isEqualTo(1)

        // 从「更多」菜单打开自定义分组管理弹窗
        composeRule.onNodeWithTag("merchant_more_menu_button").performClick()
        composeRule.waitForTag("merchant_manage_groups").assertIsDisplayed().performClick()
        composeRule.waitForText("管理自定义分组").assertIsDisplayed()
    }

    @Test
    fun emptyState_retainsImportEntryPoints() {
        var favoritesClicks = 0
        var groupListClicks = 0

        composeRule.setThemedContent {
            MerchantListScreen(
                merchants = emptyList(),
                groups = emptyList(),
                filter = MerchantFilter(),
                onFilterChange = {},
                onCreateMerchant = {},
                onOpenDetail = {},
                onLaunchPreferred = {},
                onEditMerchant = {},
                onCreateGroup = {},
                onDeleteGroup = {},
                onImportFavorites = { favoritesClicks++ },
                onImportGroupList = { groupListClicks++ },
                showTopBar = false,
            )
        }

        composeRule.onNodeWithTag("merchant_empty_state").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_empty_import_favorites").assertIsDisplayed().performClick()
        composeRule.waitForTag("merchant_empty_import_group_list").assertIsDisplayed().performClick()
        assertThat(favoritesClicks).isEqualTo(1)
        assertThat(groupListClicks).isEqualTo(1)
    }

    @Test
    fun filterChips_scrollInsideList_andBottomSheetUpdatesFilterAndBadge() {
        val merchants = (1..20).map { i ->
            TestFixtures.merchantProfile(id = "m-$i", name = "测试商家$i", stance = MerchantStance.TO_EXPLORE)
        }
        var latestFilter = MerchantFilter(query = "奶茶")

        composeRule.setThemedContent {
            var filter by remember { mutableStateOf(latestFilter) }
            MerchantListScreen(
                merchants = merchants,
                groups = listOf(CustomGroup(id = "g-1", name = "甜品", sortOrder = 0, createdAtEpochMillis = 0L)),
                filter = filter,
                onFilterChange = {
                    filter = it
                    latestFilter = it
                },
                onCreateMerchant = {},
                onOpenDetail = {},
                onLaunchPreferred = {},
                onEditMerchant = {},
                onCreateGroup = {},
                onDeleteGroup = {},
                showTopBar = false,
            )
        }

        // 初始无激活筛选，角标不显示，首部筛选区在列表内可见
        composeRule.onNodeWithTag("merchant_filter_header").assertIsDisplayed()
        composeRule.onAllNodesWithTag("merchant_filter_active_badge").assertCountEquals(0)

        // 向下滚动到底部商家卡片，首部筛选区移出视口，顶部搜索栏仍吸顶可见
        composeRule.onNodeWithTag("merchant_list").performScrollToKey("m-20")
        composeRule.onNodeWithTag("merchant_card_m-20").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_compact_top_bar").assertIsDisplayed()
        composeRule.onAllNodesWithTag("merchant_filter_header").assertCountEquals(0)

        // 打开底部筛选面板，勾选两项条件
        composeRule.onNodeWithTag("merchant_filter_sheet_button").performClick()
        composeRule.waitForTag("merchant_filter_bottom_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_sheet_supply_${SupplyMode.CAMPUS_GROUP_MEAL.code}").performClick()
        composeRule.onNodeWithTag("merchant_sheet_include_archived").performScrollTo().performClick()
        composeRule.onNodeWithTag("merchant_filter_sheet_done").performScrollTo().performClick()

        assertThat(latestFilter.supplyMode).isEqualTo(SupplyMode.CAMPUS_GROUP_MEAL)
        assertThat(latestFilter.includeArchived).isTrue()
        assertThat(latestFilter.query).isEqualTo("奶茶")
        composeRule.onNodeWithTag("merchant_filter_active_badge", useUnmergedTree = true)
            .assertIsDisplayed()
            .onChild()
            .assertTextEquals("2")

        // 重新打开筛选面板并点「重置」：清空筛选条件但保留搜索词
        composeRule.onNodeWithTag("merchant_filter_sheet_button").performClick()
        composeRule.onNodeWithTag("merchant_filter_sheet_reset").performScrollTo().performClick()
        composeRule.onNodeWithTag("merchant_filter_sheet_done").performScrollTo().performClick()

        assertThat(latestFilter).isEqualTo(MerchantFilter(query = "奶茶"))
        composeRule.onAllNodesWithTag("merchant_filter_active_badge").assertCountEquals(0)
    }
}
