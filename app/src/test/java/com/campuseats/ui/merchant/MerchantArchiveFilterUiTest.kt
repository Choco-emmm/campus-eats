package com.campuseats.ui.merchant

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.storage.MerchantFilter
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setThemedContent
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 商家列表的默认筛选隐藏已归档商家；「含已归档」可见并可当场恢复。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1900dp")
class MerchantArchiveFilterUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val active = TestFixtures.merchantProfile(id = "m-active", name = "在营面馆", stance = MerchantStance.FAVORITE)
    private val archived = TestFixtures.merchantProfile(
        id = "m-archived",
        name = "误建小馆",
        stance = MerchantStance.TO_EXPLORE,
        isArchived = true,
    )

    @Test
    fun defaultFilterHidesArchived_andIncludeArchivedChipRevealsItForRestore() {
        val filterState = mutableStateOf(MerchantFilter())
        val restored = mutableListOf<String>()

        composeRule.setThemedContent {
            val filter = filterState.value
            val visible: List<MerchantProfile> = listOf(archived, active).filter {
                filter.includeArchived || !it.merchant.isArchived
            }
            MerchantListScreen(
                merchants = visible,
                groups = emptyList(),
                filter = filter,
                onFilterChange = { filterState.value = it },
                onCreateMerchant = {},
                onOpenDetail = {},
                onLaunchPreferred = {},
                onEditMerchant = {},
                onCreateGroup = {},
                onDeleteGroup = {},
                onRestoreMerchant = { restored += it },
            )
        }

        // 默认列表里看不到已归档商家，也看不到恢复入口。
        assertThat(
            composeRule.onAllNodesWithTag("merchant_card_m-archived").fetchSemanticsNodes()
        ).isEmpty()
        assertThat(
            composeRule.onAllNodesWithTag("merchant_restore_m-archived").fetchSemanticsNodes()
        ).isEmpty()

        composeRule.onNodeWithTag("merchant_filter_include_archived").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertThat(filterState.value.includeArchived).isTrue()
        composeRule.onNodeWithTag("merchant_card_m-archived").assertIsDisplayed()
        composeRule.onAllNodesWithText("已归档").onFirst().assertExists()

        composeRule.onNodeWithTag("merchant_restore_m-archived").performClick()

        assertThat(restored).containsExactly("m-archived")
    }
}
