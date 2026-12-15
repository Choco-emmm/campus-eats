package com.campuseats.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantFilter
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.waitForTag
import com.campuseats.ui.merchant.MerchantEditorScreen
import com.campuseats.ui.merchant.MerchantListScreen
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantRetailBrandUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun editor_canCreateRetailBrandWithOfflineMarketChannel() {
        var saved: MerchantDraft? = null

        composeRule.setThemedContent {
            MerchantEditorScreen(
                existingProfile = null,
                initialSupplyMode = SupplyMode.DELIVERY,
                groups = emptyList(),
                onBack = {},
                onCreateGroupInline = { _, _ -> },
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("merchant_name_input").performTextInput("农心")
        composeRule.onNodeWithTag("supply_mode_RETAIL_BRAND").performScrollTo().performClick()

        // 新渠道预设在编辑器平台芯片行中可见。
        composeRule.waitForTag("channel_0_platform_TAOBAO_TMALL").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("channel_0_platform_JD").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("channel_0_platform_PDD").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("channel_0_platform_OFFLINE_MARKET").performScrollTo().performClick()
        composeRule.onNodeWithTag("channel_0_target_input").performScrollTo().performTextInput("学校南门商超")

        composeRule.onNodeWithTag("save_merchant_button").performClick()

        assertThat(saved?.supplyMode).isEqualTo(SupplyMode.RETAIL_BRAND)
        assertThat(saved?.channels).hasSize(1)
        assertThat(saved?.channels?.first()?.platform).isEqualTo(ChannelPlatform.OFFLINE_MARKET)
        assertThat(saved?.channels?.first()?.rawTarget).isEqualTo("学校南门商超")
    }

    @Test
    fun listFilter_chipsRetailBrandAndKeepsOnlyMatchingCards() {
        val retail = TestFixtures.merchantProfile(
            id = "retail-1",
            name = "农心",
            supplyMode = SupplyMode.RETAIL_BRAND,
            stance = MerchantStance.FAVORITE,
        )
        val delivery = TestFixtures.merchantProfile(
            id = "delivery-1",
            name = "黄焖鸡米饭",
            supplyMode = SupplyMode.DELIVERY,
        )
        val all = listOf(retail, delivery)
        val filterState = mutableStateOf(MerchantFilter())

        composeRule.setThemedContent {
            val filter = filterState.value
            val visible: List<MerchantProfile> = all.filter {
                filter.supplyMode == null || it.merchant.supplyMode == filter.supplyMode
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
            )
        }

        composeRule.onNodeWithTag("merchant_card_retail-1").assertExists()

        composeRule.onAllNodesWithText("零售品牌").onFirst().performClick()

        assertThat(filterState.value.supplyMode).isEqualTo(SupplyMode.RETAIL_BRAND)
        composeRule.onNodeWithTag("merchant_card_retail-1").assertExists()
        assertThat(
            composeRule.onAllNodesWithTag("merchant_card_delivery-1").fetchSemanticsNodes()
        ).isEmpty()
    }
}
