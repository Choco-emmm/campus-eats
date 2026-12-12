package com.campuseats.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.campuseats.storage.BookingState
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.CourierType
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.groupbuy.GroupBuyActivityEditorScreen
import com.campuseats.ui.groupbuy.GroupBuysAndLeadsSection
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyActivityPolishUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L

    private fun profile(
        id: String,
        name: String,
        supplyMode: SupplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
    ): MerchantProfile =
        MerchantProfile(
            merchant = Merchant(
                id = id,
                name = name,
                aliases = emptyList(),
                supplyMode = supplyMode,
                stance = MerchantStance.TO_EXPLORE,
                noteUrl = null,
                isArchived = false,
                deletedAtEpochMillis = null,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
            ),
            channels = listOf(
                ChannelEntry(
                    id = "c-$id",
                    merchantId = id,
                    platform = ChannelPlatform.WECHAT_GROUP,
                    label = "群接龙",
                    rawTarget = "campus-eats://group/$id",
                    isPreferred = true,
                    createdAtEpochMillis = now,
                ),
            ),
            groups = emptyList(),
        )

    private fun onlineActivity(
        id: String,
        merchantId: String,
        cutoffAt: Long? = null,
        pickupAt: Long? = null,
    ) = GroupBuyActivity(
        activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
        id = id,
        merchantId = merchantId,
        channelEntryId = null,
        openAtEpochMillis = cutoffAt?.minus(3_600_000L),
        cutoffAtEpochMillis = cutoffAt,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = pickupAt,
        summary = "",
        isClosed = false,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = true,
        bookingState = BookingState.ACCEPTING,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun order(id: String, activityId: String, courier: CourierType?): GroupBuyOrder =
        GroupBuyOrder(
            id = id,
            activityId = activityId,
            items = listOf(GroupBuyOrderItem("生吐司", 1, 1800)),
            totalPaidCents = null,
            totalManuallyOverridden = false,
            shipDateEpochDay = null,
            courier = courier,
            origin = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )

    @Test
    fun onlineFulfillmentLabel_dependsOnCourierAndPickupEvidence() {
        val merchant = profile("m-online", "线上吐司", SupplyMode.ONLINE_BAKERY)
        val delivery = onlineActivity("a-delivery", merchant.merchant.id, cutoffAt = now + 3_600_000L)
        val pickup = onlineActivity("a-pickup", merchant.merchant.id, cutoffAt = now + 3_600_000L, pickupAt = now + 7_200_000L)
        val other = onlineActivity("a-other", merchant.merchant.id)

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(delivery, pickup, other),
                    leads = emptyList(),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                    ordersByActivity = mapOf(
                        delivery.id to listOf(order("o-d", delivery.id, CourierType.SF_STANDARD_JD)),
                        pickup.id to listOf(order("o-p", pickup.id, null)),
                    ),
                )
            }
        }

        // 无时刻的线上团购归待核实，落在「全部」分区；切过去再核对履约文案。
        composeRule.onNodeWithTag("segment_ALL").performScrollTo().performClick()

        composeRule.onNodeWithText("线上团购·快递派送").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("线上团购·自提").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("线上团购·其他").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun missingCutoffShowsGroupNoticeCopyWithoutFabricatedTime() {
        val merchant = profile("m-online", "线上吐司", SupplyMode.ONLINE_BAKERY)
        val online = onlineActivity("a-no-cutoff", merchant.merchant.id)

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(online),
                    leads = emptyList(),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                )
            }
        }

        // 无时刻活动归待核实，落在「全部」分区；切过去再核对缺截单的兜底文案。
        composeRule.onNodeWithTag("segment_ALL").performScrollTo().performClick()

        composeRule.onNodeWithText("截单以群通知为准").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun editMerchantOverlay_keepsActivityDraftOnReturn() {
        val merchant = profile("m-a", "甜品商家A")
        var returned = false

        composeRule.setContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchant),
                existing = null,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = {},
                merchantEditorSlot = { _, onBack ->
                    Column(Modifier.fillMaxSize()) {
                        androidx.compose.material3.Text(
                            "商家编辑面板",
                            modifier = Modifier.testTag("merchant_editor_panel"),
                        )
                        androidx.compose.material3.TextButton(
                            onClick = {
                                returned = true
                                onBack()
                            },
                            modifier = Modifier.testTag("merchant_editor_back"),
                        ) { androidx.compose.material3.Text("返回") }
                    }
                },
            )
        }

        composeRule.onNodeWithTag("activity_summary").performTextInput("留个活动草稿")
        composeRule.onNodeWithTag("activity_edit_merchant").performScrollTo().performClick()
        composeRule.onNodeWithTag("merchant_editor_panel").assertIsDisplayed()

        composeRule.onNodeWithTag("merchant_editor_back").performClick()
        assertThat(returned).isTrue()

        composeRule.onNodeWithTag("activity_summary").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("留个活动草稿").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun sectionHeaderKeepsSingleRecordActionAndNoDuplicateCreateButton() {
        val merchant = profile("m-a", "甜品商家A")
        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = emptyList(),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                )
            }
        }

        composeRule.onNodeWithTag("quick_record_order").assertIsDisplayed()
        composeRule.onNodeWithTag("create_group_activity_button").assertIsNotDisplayed()
    }

    @Test
    fun smallScreenOrderDialog_scrollReachesSaveButton() {
        val merchant = profile("m-a", "甜品商家A")
        val joined = GroupBuyActivity(
            activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            id = "a-1",
            merchantId = merchant.merchant.id,
            channelEntryId = null,
            openAtEpochMillis = now - 3_600_000L,
            cutoffAtEpochMillis = now + 3_600_000L,
            cutoffIsEstimated = false,
            pickupAtEpochMillis = now + 7_200_000L,
            summary = "双拼 13.8 元",
            isClosed = false,
            disposition = GroupBuyDisposition.JOINED,
            manuallyEdited = true,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        var savedDraft: GroupBuyOrderDraft? = null

        composeRule.setContent {
            Column(Modifier.height(320.dp).verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(joined),
                    leads = emptyList(),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                    ordersByActivity = mapOf(
                        joined.id to listOf(order("o-1", joined.id, null)),
                    ),
                    onSaveOrder = { savedDraft = it },
                )
            }
        }

        composeRule.onNodeWithTag("add_order_${joined.id}").performScrollTo().performClick()
        composeRule.onNodeWithTag("order_save").assertIsDisplayed()
        assertThat(savedDraft).isNull()
    }
}
