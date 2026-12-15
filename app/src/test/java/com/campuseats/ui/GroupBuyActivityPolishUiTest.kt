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
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CourierType
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.TimeSource
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.waitForTag
import com.campuseats.testutil.waitForText
import com.campuseats.ui.groupbuy.GroupBuyActivityDetailScreen
import com.campuseats.ui.groupbuy.GroupBuyActivityEditorScreen
import com.campuseats.ui.groupbuy.GroupBuysAndLeadsSection
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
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

        composeRule.waitForText("线上团购·快递派送").performScrollTo().assertIsDisplayed()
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

        composeRule.waitForText("截单以群通知为准").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun editMerchantButton_opensMerchantDetail_notInlineForm() {
        val merchant = profile("m-a", "甜品商家A")
        val openedIds = mutableListOf<String>()

        composeRule.setContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchant),
                existing = null,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = {},
                onOpenMerchantDetail = { openedIds += it },
            )
        }

        composeRule.onNodeWithTag("activity_summary").performTextInput("留个活动草稿")
        composeRule.onNodeWithTag("activity_edit_merchant").performScrollTo().performClick()

        // 点击「编辑商家」直接回调跳转商家详情页，而不是打开内联编辑表单。
        assertThat(openedIds).containsExactly("m-a")
        composeRule.onNodeWithTag("merchant_editor_panel").assertDoesNotExist()

        // 活动草稿仍保留在本页。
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
        val merchant = profile("m-online", "线上甜品店", SupplyMode.ONLINE_BAKERY)
        val joined = GroupBuyActivity(
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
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
            Column(Modifier.height(320.dp)) {
                GroupBuyActivityDetailScreen(
                    activity = joined,
                    merchants = listOf(merchant),
                    merchantName = merchant.merchant.name,
                    channels = merchant.channels,
                    orders = listOf(order("o-1", joined.id, null)),
                    pickupPoints = emptyList(),
                    rememberedPickupPointId = null,
                    importedOrderIds = emptySet(),
                    zoneId = zone,
                    nowEpochMillis = now,
                    todayEpochDay = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay().toInt(),
                    onBack = {},
                    onEdit = {},
                    onSaveOrder = { savedDraft = it },
                )
            }
        }

        composeRule.onNodeWithTag("detail_add_order").performScrollTo().performClick()
        composeRule.waitForTag("order_save").assertIsDisplayed()
        assertThat(savedDraft).isNull()
    }

    private fun todayMillis(minuteOfDay: Int): Long =
        LocalDate.ofInstant(Instant.ofEpochMilli(now), zone)
            .atTime(minuteOfDay / 60, minuteOfDay % 60)
            .atZone(zone).toInstant().toEpochMilli()

    @Test
    fun editorLunchSlotDefaultsCutoffAndPickupToReasonableMorningValues() {
        val merchant = profile("m-a", "甜品商家A")
        composeRule.setContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchant),
                existing = null,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = {},
            )
        }

        composeRule.onNodeWithTag("activity_slot_LUNCH").performScrollTo().performClick()

        composeRule.waitForText("10:00").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("12:00").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun editorDinnerSlotDefaultsCutoffAndPickupToReasonableEveningValues() {
        val merchant = profile("m-a", "甜品商家A")
        composeRule.setContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchant),
                existing = null,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = {},
            )
        }

        composeRule.onNodeWithTag("activity_slot_DINNER").performScrollTo().performClick()

        composeRule.waitForText("16:00").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("17:30").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun editorDinnerMorningPickupWarnsOffersOneTapCorrection_andStillAllowsSave() {
        val merchant = profile("m-a", "甜品商家A")
        val existing = GroupBuyActivity(
            activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            id = "a-warn-dinner",
            merchantId = merchant.merchant.id,
            channelEntryId = null,
            openAtEpochMillis = todayMillis(9 * 60),
            cutoffAtEpochMillis = todayMillis(11 * 60),
            cutoffIsEstimated = false,
            pickupAtEpochMillis = todayMillis(10 * 60 + 30),
            summary = "倒挂团",
            isClosed = false,
            disposition = GroupBuyDisposition.PENDING,
            manuallyEdited = true,
            mealSlot = CampusMealSlot.DINNER,
            timeSource = TimeSource.MANUAL,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        var saved: GroupBuyActivityDraft? = null

        composeRule.setContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchant),
                existing = existing,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("activity_time_warning_pickup").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("activity_time_correct_pickup").assertIsDisplayed()
        composeRule.onNodeWithText("改为 22:30").assertIsDisplayed()

        // 一键顺延 12 小时：取餐 10:30 -> 22:30。
        composeRule.onNodeWithTag("activity_time_correct_pickup").performClick()
        composeRule.waitForText("22:30").performScrollTo().assertIsDisplayed()

        // 软纠偏不阻断保存；修正后的时刻随草稿回写。
        composeRule.onNodeWithTag("save_activity_button").performClick()
        val draft = requireNotNull(saved)
        assertThat(draft.pickupAtEpochMillis).isEqualTo(todayMillis(22 * 60 + 30))
    }

    @Test
    fun editorDawnPickupWarnsButKeepsOriginalTimeWhenSaved() {
        val merchant = profile("m-a", "甜品商家A")
        val existing = GroupBuyActivity(
            activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            id = "a-warn-dawn",
            merchantId = merchant.merchant.id,
            channelEntryId = null,
            openAtEpochMillis = todayMillis(3 * 60),
            cutoffAtEpochMillis = todayMillis(4 * 60),
            cutoffIsEstimated = false,
            pickupAtEpochMillis = todayMillis(4 * 60 + 30),
            summary = "凌晨加餐团",
            isClosed = false,
            disposition = GroupBuyDisposition.PENDING,
            manuallyEdited = true,
            mealSlot = CampusMealSlot.LUNCH,
            timeSource = TimeSource.MANUAL,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        var saved: GroupBuyActivityDraft? = null

        composeRule.setContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchant),
                existing = existing,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("activity_time_warning_pickup").performScrollTo().assertIsDisplayed()

        // 不点修正直接保存：特殊加餐场次保留原时刻，保存不被拦截。
        composeRule.onNodeWithTag("save_activity_button").performClick()
        val draft = requireNotNull(saved)
        assertThat(draft.pickupAtEpochMillis).isEqualTo(todayMillis(4 * 60 + 30))
    }

    @Test
    fun cutoffMatchingMerchantBookingWindow_doesNotShowDawnWarning() {
        val merchant = profile("m-dorayaki", "炫彩千层糕-铜锣烧").let { p ->
            p.copy(
                merchant = p.merchant.copy(
                    bookingWindowRules = listOf(
                        com.campuseats.storage.BookingWindowRule(
                            id = "rule-dinner",
                            slot = CampusMealSlot.DINNER,
                            openMinuteOfDay = 18 * 60 + 30,
                            cutoffMinuteOfDay = 3 * 60,
                            openDayOffset = 1,
                        ),
                    ),
                ),
            )
        }
        val existing = GroupBuyActivity(
            id = "act-dorayaki",
            merchantId = "m-dorayaki",
            activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            channelEntryId = null,
            openAtEpochMillis = todayMillis(18 * 60 + 30) - 24L * 60 * 60 * 1000,
            cutoffAtEpochMillis = todayMillis(3 * 60),
            cutoffIsEstimated = false,
            pickupAtEpochMillis = null,
            summary = "明天做铜锣烧",
            isClosed = false,
            disposition = GroupBuyDisposition.PENDING,
            manuallyEdited = true,
            mealSlot = CampusMealSlot.DINNER,
            timeSource = TimeSource.MANUAL,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )

        composeRule.setContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchant),
                existing = existing,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = {},
            )
        }

        composeRule.onNodeWithTag("activity_time_warning_cutoff").assertDoesNotExist()
    }
}
