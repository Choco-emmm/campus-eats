package com.campuseats.ui.groupbuy

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.scrollAndClickTag
import com.campuseats.testutil.setThemedContent
import com.google.common.truth.Truth.assertThat
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 活动编辑页取餐点候选随归属商家联动：换商家后候选集合同步替换，未配置商家给出配置引导。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ActivityPickupPointCandidateLinkageUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val merchantOne = TestFixtures.merchantProfile(
        id = "m-1",
        name = "一号团",
        supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
    )
    private val merchantTwo = TestFixtures.merchantProfile(
        id = "m-2",
        name = "二号团",
        supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
    )
    private val merchantThree = TestFixtures.merchantProfile(
        id = "m-3",
        name = "三号团",
        supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
    )

    private val pointOne = PickupPoint("pp-1", "三饭", emptyList(), 0, 1, 1)
    private val pointTwo = PickupPoint("pp-2", "南门", emptyList(), 0, 1, 1)

    @Test
    fun switchingOwningMerchant_swapsPickupCandidates() {
        mount()

        // 默认归属第一家：候选来自 m-1 的支持点。
        composeRule.onNodeWithTag("activity_pickup_point_chip_pp-1").assertExists()

        composeRule.scrollAndClickTag("activity_merchant_picker_chip_m-2")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("activity_pickup_point_chip_pp-2").assertExists()
        assertThat(
            composeRule.onAllNodesWithTag("activity_pickup_point_chip_pp-1").fetchSemanticsNodes(),
        ).isEmpty()
    }

    @Test
    fun switchingToUnconfiguredMerchant_showsConfigurationGuide() {
        var configuredFor: String? = null
        mount(onConfigure = { configuredFor = it })

        composeRule.scrollAndClickTag("activity_merchant_picker_chip_m-3")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("activity_pickup_point_configure_guide").assertExists()
        composeRule.scrollAndClickTag("activity_pickup_point_configure_action")
        composeRule.waitForIdle()
        assertThat(configuredFor).isEqualTo("m-3")
    }

    private fun mount(onConfigure: (String?) -> Unit = {}) {
        composeRule.setThemedContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchantOne, merchantTwo, merchantThree),
                existing = null,
                zoneId = ZoneId.of("Asia/Shanghai"),
                nowEpochMillis = 1_760_000_000_000L,
                onBack = {},
                onSave = {},
                pickupPointsForMerchant = { merchantId ->
                    when (merchantId) {
                        "m-1" -> listOf(pointOne)
                        "m-2" -> listOf(pointTwo)
                        else -> emptyList()
                    }
                },
                onConfigurePickupPoints = onConfigure,
            )
        }
    }
}
