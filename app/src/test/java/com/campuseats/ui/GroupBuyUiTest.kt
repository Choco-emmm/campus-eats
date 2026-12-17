package com.campuseats.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.CaptureLeadStatus
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.CourierType
import com.campuseats.storage.BookingState
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.LeadSlot
import com.campuseats.storage.LeadSlotSelection
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TimeSource
import com.campuseats.testutil.waitForTag
import com.campuseats.testutil.waitForText
import com.campuseats.ui.groupbuy.GroupBuyActivityDetailScreen
import com.campuseats.ui.groupbuy.GroupBuyActivityEditorScreen
import com.campuseats.ui.groupbuy.GroupBuysAndLeadsSection
import com.campuseats.ui.groupbuy.UrgentGroupMealBanner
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
class GroupBuyUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L
    private val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

    private fun profile(
        id: String,
        name: String,
        supplyMode: SupplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
        aliases: List<String> = emptyList(),
    ): MerchantProfile = MerchantProfile(
        merchant = Merchant(
            id = id,
            name = name,
            aliases = aliases,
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
            )
        ),
        groups = emptyList(),
    )

    private fun activity(
        id: String,
        merchantId: String,
        cutoffAt: Long?,
        summary: String = "双拼 13.8 元",
        disposition: GroupBuyDisposition = GroupBuyDisposition.PENDING,
        isClosed: Boolean = false,
        activityMode: GroupBuyActivityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        tags: List<String> = emptyList(),
        bookingState: BookingState = BookingState.UNKNOWN,
    ) = GroupBuyActivity(
        activityMode = activityMode,
        id = id,
        merchantId = merchantId,
        channelEntryId = null,
        openAtEpochMillis = cutoffAt?.minus(3_600_000L),
        cutoffAtEpochMillis = cutoffAt,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = cutoffAt?.plus(1_800_000L),
        summary = summary,
        isClosed = isClosed,
        disposition = disposition,
        manuallyEdited = true,
        tags = tags,
        bookingState = bookingState,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun lead(
        id: String,
        merchantId: String?,
        candidateName: String?,
        slots: List<LeadSlot>,
        rawText: String = "双拼 13.8 元 群里接龙",
    ) = CaptureLead(
        id = id,
        source = CaptureLeadSource.SHARE_TEXT,
        rawText = rawText,
        imageUri = null,
        merchantId = merchantId,
        candidateMerchantName = candidateName,
        status = CaptureLeadStatus.PENDING,
        slots = slots,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun campusMealChipsDistinguishSameShopAndHideForOnline() {
        val campus = profile("campus", "小饭堂")
        val online = profile("online", "面包", SupplyMode.ONLINE_BAKERY)
        val meals = (CampusMealSlot.entries + null).map { slot ->
            activity(slot?.name ?: "UNSPECIFIED", "campus", now + 3_600_000L).copy(
                mealSlot = slot, mealDateEpochDay = today.plusDays(1).toEpochDay(),
                pickupAtEpochMillis = today.plusDays(1).atTime(8, 0).atZone(zone).toInstant().toEpochMilli(),
            )
        }
        val other = activity("other", "online", now + 3_600_000L, "线上面包", activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY)
        composeRule.setContent {
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, 1.6f),
            ) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    GroupBuysAndLeadsSection(
                        activities = meals + other, leads = emptyList(), merchants = listOf(campus, online),
                        zoneId = zone, nowEpochMillis = now, onConvertLead = { _, _, _, _, _, _ -> },
                        onDiscardLead = {}, onOpenActivity = {}, onCreateActivity = {},
                        onSetDisposition = { _, _ -> }, onDeleteActivity = {},
                    )
                }
            }
        }
        fun tap(tag: String) = composeRule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().performClick()
        tap("filter_mode_CAMPUS_GROUP_MEAL")
        for (meal in meals) {
            tap("filter_meal_${meal.id}")
            composeRule.onNodeWithTag("activity_meal_${meal.id}", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
            meals.filterNot { it.id == meal.id }.forEach { composeRule.onNodeWithTag("activity_meal_${it.id}", useUnmergedTree = true).assertDoesNotExist() }
        }
        tap("filter_mode_ONLINE_GROUP_BUY")
        composeRule.onNodeWithTag("filter_meal_ALL").assertDoesNotExist()
        composeRule.onNodeWithTag("activity_meal_other", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("线上面包").performScrollTo().assertIsDisplayed()
        tap("filter_mode_CAMPUS_GROUP_MEAL")
        tap("filter_meal_ALL")
        meals.forEach { composeRule.onNodeWithTag("activity_meal_${it.id}", useUnmergedTree = true).performScrollTo().assertIsDisplayed() }
    }

    @Test
    fun section_showsEmptyStatesAndSingleRecordAction() {
        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = emptyList(),
                    merchants = emptyList(),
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

        composeRule.onNodeWithText("捕获线索收件箱").assertIsDisplayed()
        composeRule.onNodeWithText("待核实 0 条").assertIsDisplayed()
        composeRule.onAllNodesWithText("还没有开团活动。可以从上面的捕获线索 1 键转化，或手动新建一场校园团餐 / 线上团购开团。")
            .onFirst()
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithTag("quick_record_order").assertIsDisplayed()
        composeRule.onAllNodesWithTag("create_group_activity_button").assertCountEquals(0)
    }

    @Test
    fun leadWithoutMerchantBindsPickedMerchantBeforeConverting() {
        val merchant = profile("m-a", "甜品商家A")
        val target = lead("l-1", merchantId = null, candidateName = null, slots = listOf(LeadSlot(today.toEpochDay(), pickupMinuteOfDay = 18 * 60)))
        var converted: Pair<String?, List<LeadSlotSelection>>? = null

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = listOf(target),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, merchantId, selections, _, _, _ -> converted = merchantId to selections },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                )
            }
        }

        composeRule.onNodeWithText("未匹配到商家").assertIsDisplayed()
        composeRule.onNodeWithTag("lead_convert_0").performScrollTo().performClick()
        composeRule.waitForText("绑定到哪个商家？").assertIsDisplayed()
        composeRule.onNodeWithTag("lead_merchant_picker_row_m-a").performClick()

        assertThat(converted?.first).isEqualTo("m-a")
        assertThat(converted?.second).hasSize(1)
        assertThat(converted?.second?.first()?.slot?.pickupMinuteOfDay).isEqualTo(18 * 60)
    }

    @Test
    fun batchDialogAliasCheckboxDefaultsOffAndReportsFalse() {
        val merchant = profile("m-a", "甜品商家A")
        var capturedAlias: Boolean? = null

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = listOf(
                        lead(
                            id = "l-alias-off",
                            merchantId = merchant.merchant.id,
                            candidateName = "甜品商家A",
                            slots = listOf(
                                LeadSlot(today.toEpochDay(), pickupMinuteOfDay = 12 * 60),
                                LeadSlot(today.plusDays(1).toEpochDay(), pickupMinuteOfDay = 12 * 60),
                            ),
                        ),
                    ),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, rememberAlias -> capturedAlias = rememberAlias },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                )
            }
        }

        // 默认不勾别名：确认后回调 rememberAlias = false
        composeRule.onNodeWithTag("lead_batch_0").performScrollTo().performClick()
        composeRule.waitForTag("lead_alias_checkbox").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("lead_batch_confirm").performClick()
        assertThat(capturedAlias).isFalse()
    }

    @Test
    fun batchDialogAliasCheckboxCheckedReportsTrue() {
        val merchant = profile("m-a", "甜品商家A")
        var capturedAlias: Boolean? = null

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = listOf(
                        lead(
                            id = "l-alias-on",
                            merchantId = merchant.merchant.id,
                            candidateName = "甜品商家A",
                            slots = listOf(
                                LeadSlot(today.toEpochDay(), pickupMinuteOfDay = 12 * 60),
                                LeadSlot(today.plusDays(1).toEpochDay(), pickupMinuteOfDay = 12 * 60),
                            ),
                        ),
                    ),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, rememberAlias -> capturedAlias = rememberAlias },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                )
            }
        }

        // 显式勾选后确认：回调 rememberAlias = true
        composeRule.onNodeWithTag("lead_batch_0").performScrollTo().performClick()
        composeRule.onNodeWithTag("lead_alias_checkbox").performScrollTo().performClick()
        composeRule.onNodeWithTag("lead_batch_confirm").performClick()
        assertThat(capturedAlias).isTrue()
    }

    @Test
    fun batchDialogUnchecksSlotsAndSendsTweakedOpenTime() {
        val merchant = profile("m-a", "甜品商家A")
        val target = lead(
            id = "l-multi",
            merchantId = merchant.merchant.id,
            candidateName = "甜品商家A",
            slots = listOf(
                LeadSlot(today.toEpochDay(), pickupMinuteOfDay = 12 * 60),
                LeadSlot(today.toEpochDay().plus(1), pickupMinuteOfDay = 12 * 60),
            ),
        )
        var captured: Pair<String?, List<LeadSlotSelection>>? = null

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = listOf(target),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, merchantId, selections, _, _, _ -> captured = merchantId to selections },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                )
            }
        }

        composeRule.onNodeWithText("2 个候选场次").assertIsDisplayed()
        composeRule.onNodeWithTag("lead_batch_0").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.waitForText("批量转为开团活动").assertExists()
        // 默认只勾第一场，避免一次误触把整周的场次都建出来
        composeRule.onNodeWithText("生成 1 场").assertExists()

        composeRule.onNodeWithTag("lead_slot_checkbox_1").performScrollTo().performClick()
        composeRule.waitForText("生成 2 场").assertExists()
        composeRule.onNodeWithTag("lead_slot_checkbox_1").performScrollTo().performClick()
        composeRule.waitForText("生成 1 场").assertExists()
        composeRule.onNodeWithTag("lead_slot_open_0").performTextInput("08:30")
        composeRule.onNodeWithTag("lead_batch_confirm").performClick()

        val selections = captured?.second.orEmpty()
        assertThat(selections.count { it.createActivity }).isEqualTo(1)
        assertThat(selections.first { it.createActivity }.slot.openMinuteOfDay).isEqualTo(8 * 60 + 30)
        assertThat(captured?.first).isEqualTo("m-a")
    }

    @Test
    fun batchDialogCarriesPickedMealDateAndSlotIntoConversion() {
        val merchant = profile("m-a", "甜品商家A")
        val target = lead(
            id = "l-date",
            merchantId = merchant.merchant.id,
            candidateName = "甜品商家A",
            slots = listOf(
                LeadSlot(today.toEpochDay(), pickupMinuteOfDay = 12 * 60),
                LeadSlot(today.plusDays(1).toEpochDay(), pickupMinuteOfDay = 12 * 60),
            ),
        )
        var captured: List<LeadSlotSelection>? = null

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = listOf(target),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, selections, _, _, _ -> captured = selections },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                )
            }
        }

        composeRule.onNodeWithTag("lead_batch_0").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("lead_slot_date_0_1").performScrollTo().performClick()
        composeRule.onNodeWithTag("lead_slot_meal_0_LUNCH").performScrollTo().performClick()
        composeRule.onNodeWithTag("lead_batch_confirm").performClick()

        val selection = captured?.first { it.createActivity }
        assertThat(selection?.mealDateEpochDay).isEqualTo(today.plusDays(1).toEpochDay())
        assertThat(selection?.slot?.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
    }

    @Test
    fun batchDialogLeavesMealDateNullWhenUnclear() {
        val merchant = profile("m-a", "甜品商家A")
        val target = lead(
            id = "l-unclear",
            merchantId = merchant.merchant.id,
            candidateName = "甜品商家A",
            slots = listOf(
                LeadSlot(today.toEpochDay(), pickupMinuteOfDay = 12 * 60),
                LeadSlot(today.plusDays(1).toEpochDay(), pickupMinuteOfDay = 12 * 60),
            ),
        )
        var captured: List<LeadSlotSelection>? = null

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = listOf(target),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, selections, _, _, _ -> captured = selections },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                )
            }
        }

        composeRule.onNodeWithTag("lead_batch_0").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("lead_slot_date_0_unknown").performScrollTo().performClick()
        composeRule.onNodeWithTag("lead_batch_confirm").performClick()

        val selection = captured?.first { it.createActivity }
        assertThat(selection?.mealDateEpochDay).isNull()
        assertThat(selection?.slot?.mealSlot).isNull()
    }

    @Test
    fun activityCardShowsCountdownAndReportsDispositionAndDelete() {
        val merchant = profile("m-a", "甜品商家A")
        val urgent = activity("a-1", merchant.merchant.id, cutoffAt = now + 12 * 60_000L)
        var pickedDisposition: Pair<GroupBuyActivity, GroupBuyDisposition>? = null
        var deleted: GroupBuyActivity? = null

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(urgent),
                    leads = emptyList(),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { a, d -> pickedDisposition = a to d },
                    onDeleteActivity = { deleted = it },
                )
            }
        }

        composeRule.onNodeWithTag("activity_card_0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("甜品商家A").assertIsDisplayed()
        composeRule.onNodeWithText("校园团餐·到点自提").assertIsDisplayed()
        composeRule.onNodeWithText("12 分钟后截单").assertIsDisplayed()
        composeRule.onNodeWithText("双拼 13.8 元").assertIsDisplayed()
        // 待开团预告：主操作为「关注」，跳过为次要操作，删除收进「更多」菜单。
        composeRule.onNodeWithTag("card_main_preview_follow_a-1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("skip_activity_a-1").performScrollTo().performClick()
        assertThat(pickedDisposition?.first?.id).isEqualTo("a-1")
        assertThat(pickedDisposition?.second).isEqualTo(GroupBuyDisposition.SKIPPED)

        composeRule.onNodeWithTag("activity_overflow_a-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("delete_activity_a-1").performClick()
        assertThat(deleted?.id).isEqualTo("a-1")
    }

    @Test
    fun urgentBannerStaysHiddenWhenIdleAndTapsThroughWhenClosing() {
        var tapped: GroupBuyActivity? = null
        var activities by mutableStateOf(emptyList<GroupBuyActivity>())

        composeRule.setContent {
            Column(Modifier.fillMaxSize()) {
                UrgentGroupMealBanner(
                    activities = activities,
                    merchantNames = mapOf("m-a" to "甜品商家A", "m-b" to "甜品商家B"),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onClick = { tapped = it },
                )
            }
        }
        composeRule.onAllNodesWithText("「甜品商家A」12 分钟后截单").assertCountEquals(0)

        composeRule.runOnIdle {
            activities = listOf(
                activity("a-1", "m-a", cutoffAt = now + 12 * 60_000L),
                activity("a-2", "m-b", cutoffAt = now + 25 * 60_000L),
            )
        }

        composeRule.onNodeWithTag("urgent_banner").assertIsDisplayed()
        composeRule.onNodeWithText("「甜品商家A」12 分钟后截单").assertIsDisplayed()
        composeRule.onNodeWithText("还有 1 场校园团餐即将截单 · 点击直达").assertIsDisplayed()
        composeRule.onNodeWithTag("urgent_banner").performClick()
        assertThat(tapped?.id).isEqualTo("a-1")
    }

    @Test
    fun editorSavesTimesAndEstimatesCutoffFromPickup() {
        val merchant = profile("m-a", "甜品商家A")
        var saved: GroupBuyActivityDraft? = null

        composeRule.setContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchant),
                existing = null,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = { saved = it },
            )
        }

        // 提醒与更多设置默认折叠，展开后才出现提醒选项
        composeRule.onNodeWithTag("activity_advanced_toggle_card").performScrollTo().performClick()
        composeRule.waitForTag("activity_open_lead_default").assertExists()

        composeRule.onNodeWithTag("activity_pickup_time").performScrollTo().performClick()
        composeRule.onNodeWithTag("activity_time_quick_1800").performClick()
        composeRule.onNodeWithTag("activity_summary").performTextInput("双拼 13.8 元")
        composeRule.onNodeWithTag("save_activity_button").performClick()

        val draft = requireNotNull(saved)
        assertThat(draft.merchantId).isEqualTo(merchant.merchant.id)
        assertThat(draft.summary).isEqualTo("双拼 13.8 元")
        assertThat(draft.cutoffIsEstimated).isTrue()
        val expectedPickup = today.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        assertThat(draft.pickupAtEpochMillis).isEqualTo(expectedPickup)
        assertThat(draft.cutoffAtEpochMillis).isEqualTo(expectedPickup - 30 * 60_000L)
    }

    @Test
    fun activityCardShowsTimeSourceBadgeAndUnmatchedPickupRaw() {
        val merchant = profile("m-a", "甜品商家A")
        val target = GroupBuyActivity(
            activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            id = "a-raw",
            merchantId = merchant.merchant.id,
            channelEntryId = null,
            openAtEpochMillis = now - 3_600_000L,
            cutoffAtEpochMillis = now + 3_600_000L,
            cutoffIsEstimated = false,
            pickupAtEpochMillis = now + 5_400_000L,
            summary = "双拼 13.8 元",
            isClosed = false,
            disposition = GroupBuyDisposition.PENDING,
            manuallyEdited = false,
            pickupPointId = null,
            pickupPointRaw = "七饭天台",
            timeSource = TimeSource.AI,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(target),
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

        composeRule.onNodeWithText("AI 识别").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("未匹配：七饭天台").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun editorManualTimeEditLocksSourceToManual() {
        val merchant = profile("m-a", "甜品商家A")
        val existing = GroupBuyActivity(
            activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            id = "a-manual",
            merchantId = merchant.merchant.id,
            channelEntryId = null,
            openAtEpochMillis = now - 3_600_000L,
            cutoffAtEpochMillis = now + 3_600_000L,
            cutoffIsEstimated = false,
            pickupAtEpochMillis = now + 5_400_000L,
            summary = "AI 预填团",
            isClosed = false,
            disposition = GroupBuyDisposition.PENDING,
            manuallyEdited = false,
            pickupPointId = null,
            pickupPointRaw = "三饭",
            timeSource = TimeSource.AI,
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

        composeRule.onNodeWithTag("activity_pickup_time").performScrollTo().performClick()
        composeRule.onNodeWithTag("activity_time_quick_1800").performClick()
        composeRule.onNodeWithTag("save_activity_button").performClick()

        val draft = requireNotNull(saved)
        // 人工点选时刻后，来源记为人工锁定；识别原文保留。
        assertThat(draft.timeSource).isEqualTo(TimeSource.MANUAL)
        assertThat(draft.pickupPointRaw).isEqualTo("三饭")
    }

    @Test
    fun onlineCardShowsShippingBranchAndNoCampusCountdown() {
        val merchant = profile("m-online", "线上吐司", SupplyMode.ONLINE_BAKERY)
        val online = activity(
            id = "a-online",
            merchantId = merchant.merchant.id,
            cutoffAt = now + 5 * 60_000L,
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
        )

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

        composeRule.onNodeWithText("线上团购·自提").performScrollTo().assertIsDisplayed()
        assertThat(
            composeRule.onAllNodesWithText("分钟后截单", substring = true).fetchSemanticsNodes()
        ).isEmpty()
    }

    @Test
    fun editorSwitchingToOnlineModeHidesPickupAndSavesExplicitMode() {
        val merchant = profile("m-a", "甜品商家A")
        val original = activity("a-1", "m-a", now + 3_600_000L).copy(
            providedPickupPointIds = listOf("point"),
            actualPickupPointId = "point",
            pickupNote = "9号",
        )
        var saved: GroupBuyActivityDraft? = null

        composeRule.setContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchant),
                existing = original,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("activity_pickup_time").assertExists()
        composeRule.onNodeWithTag("activity_mode_ONLINE_GROUP_BUY").performScrollTo().performClick()
        composeRule.onAllNodesWithTag("activity_pickup_time").assertCountEquals(0)

        composeRule.onNodeWithTag("save_activity_button").performClick()
        val draft = requireNotNull(saved)
        assertThat(draft.activityMode).isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY)
        assertThat(draft.pickupAtEpochMillis).isEqualTo(original.pickupAtEpochMillis)
        assertThat(draft.actualPickupPointId).isEqualTo("point")
        assertThat(draft.pickupNote).isEqualTo("9号")
        composeRule.onNodeWithTag("activity_pickup_point_section").assertDoesNotExist()
    }

    @Test
    fun editorKeepsExistingModeWhenMerchantChanges() {
        val campus = profile("m-a", "甜品商家A")
        val online = profile("m-online", "线上吐司", SupplyMode.ONLINE_BAKERY)
        val existing = activity("a-1", campus.merchant.id, cutoffAt = now + 3_600_000L)
        var saved: GroupBuyActivityDraft? = null

        composeRule.setContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(campus, online),
                existing = existing,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("activity_merchant_picker_chip_m-online").performScrollTo().performClick()
        composeRule.onNodeWithTag("save_activity_button").performClick()

        val draft = requireNotNull(saved)
        assertThat(draft.merchantId).isEqualTo("m-online")
        assertThat(draft.activityMode).isEqualTo(GroupBuyActivityMode.CAMPUS_GROUP_MEAL)
    }

    @Test
    fun editorHidesPickupForOnlineGroupBuyAndKeepsEstimateAfterManualCutoff() {
        val online = profile("m-online", "线上团购店", SupplyMode.ONLINE_BAKERY)
        var saved: GroupBuyActivityDraft? = null

        composeRule.setContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(online),
                existing = null,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = { saved = it },
            )
        }

        composeRule.onAllNodesWithTag("activity_pickup_time").assertCountEquals(0)
        composeRule.onNodeWithText("线上团购不设取餐时刻，也不会进入首页校园团餐临期提醒。")
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithTag("activity_cutoff_time").performScrollTo().performClick()
        composeRule.onNodeWithTag("activity_time_quick_1200").performClick()
        composeRule.onNodeWithTag("save_activity_button").performClick()

        val draft = requireNotNull(saved)
        assertThat(draft.pickupAtEpochMillis).isNull()
        assertThat(draft.cutoffIsEstimated).isFalse()
        assertThat(draft.cutoffAtEpochMillis)
            .isEqualTo(today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli())
    }

    @Test
    fun editorAsksForConfirmationBeforeDeleting() {
        val merchant = profile("m-a", "甜品商家A")
        val existing = activity("a-1", merchant.merchant.id, cutoffAt = now + 3_600_000L)
        var deletedId: String? = null

        composeRule.setContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchant),
                existing = existing,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = {},
                onDelete = { deletedId = it },
            )
        }

        composeRule.onNodeWithTag("delete_group_activity_button").performClick()
        composeRule.waitForText("删除这场活动？").assertIsDisplayed()
        composeRule.onNodeWithTag("delete_activity_confirm").performClick()

        assertThat(deletedId).isEqualTo("a-1")
    }

    @Test
    fun joinedActivityShowsCompactCardAndSavesNewOrderInDetail() {
        val merchant = profile("m-a", "甜品商家A")
        val joined = activity(
            "a-1",
            merchant.merchant.id,
            cutoffAt = now + 3_600_000L,
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            disposition = GroupBuyDisposition.JOINED,
        )
        val existingOrder = GroupBuyOrder(
            id = "o-1",
            activityId = joined.id,
            items = listOf(GroupBuyOrderItem("生吐司", 2, 1800)),
            totalPaidCents = null,
            totalManuallyOverridden = false,
            shipDateEpochDay = null,
            courier = null,
            origin = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        var openedId: String? = null

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(joined),
                    leads = emptyList(),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = { openedId = it.id },
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                    ordersByActivity = mapOf(joined.id to listOf(existingOrder)),
                )
            }
        }

        composeRule.onNodeWithTag("joined_compact_summary_${joined.id}", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("已跟团 · 1 笔 ¥36.00").assertIsDisplayed()
        composeRule.onNodeWithText("跟团订单（1）").assertDoesNotExist()
        composeRule.onNodeWithTag("add_order_${joined.id}").assertDoesNotExist()
        composeRule.onNodeWithTag("card_main_joined_${joined.id}").performScrollTo().performClick()
        assertThat(openedId).isEqualTo(joined.id)
    }

    @Test
    fun detailSavesNewOrderForOnlineActivity() {
        val merchant = profile("m-a", "甜品商家A", SupplyMode.ONLINE_BAKERY)
        val joined = activity(
            "a-1",
            merchant.merchant.id,
            cutoffAt = now + 3_600_000L,
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            disposition = GroupBuyDisposition.JOINED,
        )
        val existingOrder = GroupBuyOrder(
            id = "o-1",
            activityId = joined.id,
            items = listOf(GroupBuyOrderItem("生吐司", 2, 1800)),
            totalPaidCents = null,
            totalManuallyOverridden = false,
            shipDateEpochDay = null,
            courier = null,
            origin = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        var savedDraft: GroupBuyOrderDraft? = null

        composeRule.setContent {
            GroupBuyActivityDetailScreen(
                activity = joined,
                merchants = listOf(merchant),
                merchantName = merchant.merchant.name,
                channels = merchant.channels,
                orders = listOf(existingOrder),
                pickupPoints = emptyList(),
                rememberedPickupPointId = null,
                importedOrderIds = emptySet(),
                zoneId = zone,
                nowEpochMillis = now,
                todayEpochDay = today.toEpochDay().toInt(),
                onBack = {},
                onEdit = {},
                onSaveOrder = { savedDraft = it },
            )
        }

        composeRule.onNodeWithText("跟团订单（1）").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("生吐司 ×2").assertIsDisplayed()

        composeRule.onNodeWithTag("detail_add_order").performScrollTo().performClick()
        composeRule.onNodeWithTag("order_item_name_0").performTextInput("贝果")
        composeRule.onNodeWithTag("order_item_price_0").performTextInput("9")
        composeRule.onNodeWithTag("order_courier_SF_EXPRESS_COLD").performScrollTo().performClick()
        composeRule.onNodeWithTag("order_save").performClick()

        val draft = requireNotNull(savedDraft)
        assertThat(draft.activityId).isEqualTo(joined.id)
        assertThat(draft.items.single().name).isEqualTo("贝果")
        assertThat(draft.items.single().unitPriceCents).isEqualTo(900)
        assertThat(draft.courier).isEqualTo(CourierType.SF_EXPRESS_COLD)
    }

    @Test
    fun orderImportDialog_prefillsItemsAndConfirmsDraftsWithSourceOrderId() {
        val merchant = profile("m-a", "甜品商家A", SupplyMode.ONLINE_BAKERY)
        val joined = activity(
            "a-1",
            merchant.merchant.id,
            cutoffAt = now + 3_600_000L,
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            disposition = GroupBuyDisposition.JOINED,
        )
        val order = GroupBuyOrder(
            id = "o-1",
            activityId = joined.id,
            items = listOf(
                GroupBuyOrderItem("原味贝果", 2, 900),
                GroupBuyOrderItem("碱水面包", 1, 1200),
            ),
            totalPaidCents = null,
            totalManuallyOverridden = false,
            shipDateEpochDay = null,
            courier = null,
            origin = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        var confirmed: Pair<GroupBuyOrder, List<PantryItemDraft>>? = null

        composeRule.setContent {
            GroupBuyActivityDetailScreen(
                activity = joined,
                merchants = listOf(merchant),
                merchantName = merchant.merchant.name,
                channels = merchant.channels,
                orders = listOf(order),
                pickupPoints = emptyList(),
                rememberedPickupPointId = null,
                importedOrderIds = emptySet(),
                zoneId = zone,
                nowEpochMillis = now,
                todayEpochDay = today.toEpochDay().toInt(),
                onBack = {},
                onEdit = {},
                onImportOrder = { targetOrder, drafts -> confirmed = targetOrder to drafts },
            )
        }

        composeRule.onNodeWithTag("detail_import_order_0").performScrollTo().performClick()

        composeRule.waitForTag("import_item_name_0").assert(hasText("原味贝果"))
        composeRule.onNodeWithTag("import_item_qty_0").assert(hasText("2"))
        composeRule.onNodeWithTag("import_item_price_0").assert(hasText("9.00"))
        composeRule.onNodeWithTag("import_item_name_1").assert(hasText("碱水面包"))
        composeRule.onNodeWithTag("import_item_price_1").assert(hasText("12.00"))

        composeRule.onNodeWithTag("import_order_confirm").performClick()

        val drafts = requireNotNull(confirmed).second
        assertThat(drafts).hasSize(2)
        drafts.forEach { draft ->
            assertThat(draft.sourceOrderId).isEqualTo("o-1")
            assertThat(draft.merchantId).isEqualTo(merchant.merchant.id)
        }
        val bagel = drafts.first { it.itemName == "原味贝果" }
        assertThat(bagel.quantity).isEqualTo(2)
        assertThat(bagel.referencePriceCents).isEqualTo(900)
        val pretzel = drafts.first { it.itemName == "碱水面包" }
        assertThat(pretzel.quantity).isEqualTo(1)
        assertThat(pretzel.referencePriceCents).isEqualTo(1200)
    }

    @Test
    fun importedOrderShowsBadgeAndBackfillEntryLabel() {
        val merchant = profile("m-a", "甜品商家A", SupplyMode.ONLINE_BAKERY)
        val joined = activity(
            "a-1",
            merchant.merchant.id,
            cutoffAt = now + 3_600_000L,
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            disposition = GroupBuyDisposition.JOINED,
        )
        val order = GroupBuyOrder(
            id = "o-1",
            activityId = joined.id,
            items = listOf(GroupBuyOrderItem("贝果", 1, 900)),
            totalPaidCents = null,
            totalManuallyOverridden = false,
            shipDateEpochDay = null,
            courier = null,
            origin = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )

        composeRule.setContent {
            GroupBuyActivityDetailScreen(
                activity = joined,
                merchants = listOf(merchant),
                merchantName = merchant.merchant.name,
                channels = merchant.channels,
                orders = listOf(order),
                pickupPoints = emptyList(),
                rememberedPickupPointId = null,
                importedOrderIds = setOf("o-1"),
                zoneId = zone,
                nowEpochMillis = now,
                todayEpochDay = today.toEpochDay().toInt(),
                onBack = {},
                onEdit = {},
            )
        }

        composeRule.onNodeWithText("已入库").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_import_order_0").assert(hasText("补录入库"))
    }

    @Test
    fun editedOrderCanBeDeletedFromDialog() {
        val merchant = profile("m-a", "甜品商家A", SupplyMode.ONLINE_BAKERY)
        val joined = activity(
            "a-1",
            merchant.merchant.id,
            cutoffAt = now + 3_600_000L,
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            disposition = GroupBuyDisposition.JOINED,
        )
        val order = GroupBuyOrder(
            id = "o-1",
            activityId = joined.id,
            items = listOf(GroupBuyOrderItem("贝果", 1, 900)),
            totalPaidCents = null,
            totalManuallyOverridden = false,
            shipDateEpochDay = null,
            courier = null,
            origin = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        var deleted: GroupBuyOrder? = null

        composeRule.setContent {
            GroupBuyActivityDetailScreen(
                activity = joined,
                merchants = listOf(merchant),
                merchantName = merchant.merchant.name,
                channels = merchant.channels,
                orders = listOf(order),
                pickupPoints = emptyList(),
                rememberedPickupPointId = null,
                importedOrderIds = emptySet(),
                zoneId = zone,
                nowEpochMillis = now,
                todayEpochDay = today.toEpochDay().toInt(),
                onBack = {},
                onEdit = {},
                onDeleteOrder = { deleted = it },
            )
        }

        composeRule.onNodeWithTag("detail_edit_order_0").performScrollTo().performClick()
        composeRule.onNodeWithTag("order_delete").performClick()

        assertThat(deleted?.id).isEqualTo("o-1")
    }

    @Test
    fun checkInSplitsSingleItemPriceByPortion() {
        val merchant = profile("m-a", "甜品商家A", SupplyMode.ONLINE_BAKERY)
        val joined = activity(
            "a-1",
            merchant.merchant.id,
            cutoffAt = now + 3_600_000L,
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            disposition = GroupBuyDisposition.JOINED,
        )
        val order = GroupBuyOrder(
            id = "o-2",
            activityId = joined.id,
            items = listOf(GroupBuyOrderItem("生吐司", 2, 1800), GroupBuyOrderItem("贝果", 1, 900)),
            totalPaidCents = null,
            totalManuallyOverridden = false,
            shipDateEpochDay = null,
            courier = null,
            origin = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        var checkedInDraft: MealRecordDraft? = null

        composeRule.setContent {
            GroupBuyActivityDetailScreen(
                activity = joined,
                merchants = listOf(merchant),
                merchantName = merchant.merchant.name,
                channels = merchant.channels,
                orders = listOf(order),
                pickupPoints = emptyList(),
                rememberedPickupPointId = null,
                importedOrderIds = emptySet(),
                zoneId = zone,
                nowEpochMillis = now,
                todayEpochDay = today.toEpochDay().toInt(),
                onBack = {},
                onEdit = {},
                onLogMeal = { checkedInDraft = it },
            )
        }

        composeRule.onNodeWithTag("detail_checkin_order_0").performScrollTo().performClick()
        composeRule.onNodeWithTag("checkin_item_0").performClick()
        composeRule.onNodeWithTag("checkin_portion_2").performClick()
        composeRule.onNodeWithTag("checkin_price").performScrollTo()
        composeRule.onNodeWithText("单次参考价：¥9.00", substring = true).assertExists()
        composeRule.onNodeWithTag("checkin_confirm").performClick()

        assertThat(checkedInDraft?.itemNames).containsExactly("生吐司")
        assertThat(checkedInDraft?.paidPriceCents).isEqualTo(900L)
    }

    @Test
    fun checkInManualNameCoversOrdersWithoutItems() {
        val merchant = profile("m-a", "甜品商家A", SupplyMode.ONLINE_BAKERY)
        val joined = activity(
            "a-1",
            merchant.merchant.id,
            cutoffAt = now + 3_600_000L,
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            disposition = GroupBuyDisposition.JOINED,
        )
        val order = GroupBuyOrder(
            id = "o-3",
            activityId = joined.id,
            items = emptyList(),
            totalPaidCents = 2000,
            totalManuallyOverridden = true,
            shipDateEpochDay = null,
            courier = null,
            origin = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        var checkedInDraft: MealRecordDraft? = null

        composeRule.setContent {
            GroupBuyActivityDetailScreen(
                activity = joined,
                merchants = listOf(merchant),
                merchantName = merchant.merchant.name,
                channels = merchant.channels,
                orders = listOf(order),
                pickupPoints = emptyList(),
                rememberedPickupPointId = null,
                importedOrderIds = emptySet(),
                zoneId = zone,
                nowEpochMillis = now,
                todayEpochDay = today.toEpochDay().toInt(),
                onBack = {},
                onEdit = {},
                onLogMeal = { checkedInDraft = it },
            )
        }

        composeRule.onNodeWithTag("detail_checkin_order_0").performScrollTo().performClick()
        composeRule.onNodeWithTag("checkin_manual_name").performTextInput("半份提拉米苏")
        composeRule.onNodeWithTag("checkin_confirm").performClick()

        assertThat(checkedInDraft?.itemNames).containsExactly("半份提拉米苏")
    }

    @Test
    fun quickRecordEntry_picksExistingActivity_opensEditorBoundToActivity() {
        val merchant = profile("m-a", "甜品商家A")
        val pending = activity("a-1", merchant.merchant.id, cutoffAt = now + 3_600_000L,
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY)
        var savedDraft: GroupBuyOrderDraft? = null

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(pending),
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
                    onSaveOrder = { savedDraft = it },
                )
            }
        }

        composeRule.onNodeWithTag("quick_record_order").performScrollTo().performClick()
        composeRule.onNodeWithTag("quick_order_pick_activity").performClick()
        composeRule.waitForTag("quick_activity_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_activity_row_a-1").performClick()

        composeRule.onNodeWithTag("order_item_name_0").performTextInput("贝果")
        composeRule.onNodeWithTag("order_item_price_0").performTextInput("9")
        composeRule.onNodeWithTag("order_save").performClick()

        val draft = requireNotNull(savedDraft)
        assertThat(draft.activityId).isEqualTo("a-1")
        assertThat(draft.items.single().name).isEqualTo("贝果")
    }

    @Test
    fun quickRecordEntry_picksMerchantWithoutActivity_savesWithMerchantId() {
        val merchant = profile("m-a", "甜品商家A", SupplyMode.ONLINE_BAKERY)
        var savedQuick: Pair<GroupBuyOrderDraft, String>? = null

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
                    onSaveQuickOrder = { draft, merchantId -> savedQuick = draft to merchantId },
                )
            }
        }

        composeRule.onNodeWithTag("quick_record_order").performScrollTo().performClick()
        composeRule.onNodeWithTag("quick_order_pick_merchant").performClick()
        composeRule.onNodeWithTag("quick_order_merchant_row_m-a").performClick()

        composeRule.onNodeWithTag("order_item_name_0").performTextInput("生吐司")
        composeRule.onNodeWithTag("order_item_price_0").performTextInput("18")
        composeRule.onNodeWithTag("order_save").performClick()

        val (draft, merchantId) = requireNotNull(savedQuick)
        assertThat(merchantId).isEqualTo("m-a")
        assertThat(draft.activityId).isEmpty()
        assertThat(draft.items.single().name).isEqualTo("生吐司")
    }

    @Test
    fun nonJoinedActivityCards_showRecordOrderButtonForEveryDisposition() {
        val merchant = profile("m-a", "甜品商家A")
        val pending = activity(
            "a-1",
            merchant.merchant.id,
            cutoffAt = now + 3_600_000L,
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            disposition = GroupBuyDisposition.PENDING,
            bookingState = BookingState.ACCEPTING,
        )
        val skipped = activity(
            "a-2",
            merchant.merchant.id,
            cutoffAt = now + 3_600_000L,
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            disposition = GroupBuyDisposition.SKIPPED,
            bookingState = BookingState.ACCEPTING,
        )
        var savedDraft: GroupBuyOrderDraft? = null

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(pending, skipped),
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
                    onSaveOrder = { savedDraft = it },
                )
            }
        }

        composeRule.onNodeWithTag("record_order_a-1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("record_order_a-2").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("record_order_a-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("order_item_name_0").performTextInput("贝果")
        composeRule.onNodeWithTag("order_item_price_0").performTextInput("9")
        composeRule.onNodeWithTag("order_save").performClick()

        val draft = requireNotNull(savedDraft)
        assertThat(draft.activityId).isEqualTo("a-1")
    }

    @Test
    fun activityPicker_omitsSkippedAndClosedActivities() {
        val merchant = profile("m-a", "甜品商家A")
        val pending = activity("a-1", merchant.merchant.id, cutoffAt = now + 3_600_000L)
        val joined = activity(
            "a-2",
            merchant.merchant.id,
            cutoffAt = now + 3_600_000L,
            disposition = GroupBuyDisposition.JOINED,
        )
        val skipped = activity(
            "a-3",
            merchant.merchant.id,
            cutoffAt = now + 3_600_000L,
            disposition = GroupBuyDisposition.SKIPPED,
        )
        val closed = activity(
            "a-4",
            merchant.merchant.id,
            cutoffAt = now + 3_600_000L,
            disposition = GroupBuyDisposition.JOINED,
            isClosed = true,
        )

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(pending, joined, skipped, closed),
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

        composeRule.onNodeWithTag("quick_record_order").performScrollTo().performClick()
        composeRule.onNodeWithTag("quick_order_pick_activity").performClick()
        composeRule.waitForTag("quick_activity_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_activity_row_a-1").assertExists()
        composeRule.onNodeWithTag("quick_activity_row_a-2").assertExists()
        composeRule.onNodeWithTag("quick_activity_row_a-3").assertDoesNotExist()
        composeRule.onNodeWithTag("quick_activity_row_a-4").assertDoesNotExist()
    }

    @Test
    fun checkInActivityWithEmptySummary_stillOpensCheckInEntry() {
        val merchant = profile("m-a", "甜品商家A")
        val joined = activity(
            "a-1",
            merchant.merchant.id,
            cutoffAt = now + 3_600_000L,
            summary = "",
            disposition = GroupBuyDisposition.JOINED,
        )
        val order = GroupBuyOrder(
            id = "o-empty-summary",
            activityId = joined.id,
            items = listOf(GroupBuyOrderItem("生吐司", 2, 1800), GroupBuyOrderItem("贝果", 1, 900)),
            totalPaidCents = null,
            totalManuallyOverridden = false,
            shipDateEpochDay = null,
            courier = null,
            origin = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        var checkedInDraft: MealRecordDraft? = null

        composeRule.setContent {
            GroupBuyActivityDetailScreen(
                activity = joined,
                merchants = listOf(merchant),
                merchantName = merchant.merchant.name,
                channels = merchant.channels,
                orders = listOf(order),
                pickupPoints = emptyList(),
                rememberedPickupPointId = null,
                importedOrderIds = emptySet(),
                zoneId = zone,
                nowEpochMillis = now,
                todayEpochDay = today.toEpochDay().toInt(),
                onBack = {},
                onEdit = {},
                onLogMeal = { checkedInDraft = it },
            )
        }

        composeRule.onNodeWithTag("detail_add_order").assertDoesNotExist()
        composeRule.onNodeWithTag("detail_edit_order_0").assertDoesNotExist()
        composeRule.onNodeWithText("未填发货日期").assertDoesNotExist()
        // 校园团餐历史订单保留「去打卡」兼容入口；确认后把品名与参考价带入用餐记录。
        composeRule.onNodeWithTag("detail_checkin_order_0").performScrollTo().performClick()
        composeRule.onNodeWithTag("checkin_item_0").performClick()
        composeRule.onNodeWithTag("checkin_portion_2").performClick()
        composeRule.onNodeWithTag("checkin_confirm").performClick()

        assertThat(checkedInDraft?.itemNames).containsExactly("生吐司")
        assertThat(checkedInDraft?.paidPriceCents).isEqualTo(900L)
    }

    @Test
    fun editorOpensDateDialogForDatesBeyondThreeDays() {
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

        composeRule.onNodeWithTag("activity_date_other").performScrollTo().performClick()
        composeRule.waitForTag("activity_date_picker_confirm").assertExists()
        composeRule.onNodeWithText("取消").performClick()
        composeRule.onNodeWithTag("activity_date_picker_confirm").assertDoesNotExist()
    }

    @Test
    fun sectionFiltersByModeAndTagCombinedIncludingUntaggedLegacy() {
        val campus = profile("m-a", "校园馆")
        val online = profile("m-b", "线上店", SupplyMode.ONLINE_BAKERY)
        val campusBread = activity(
            "a-1",
            campus.merchant.id,
            cutoffAt = now + 3_600_000L,
            summary = "面包团",
            tags = listOf("面包"),
        )
        val campusUntagged = activity(
            "a-2",
            campus.merchant.id,
            cutoffAt = now + 3_600_000L,
            summary = "无标签团",
        )
        val onlineRice = activity(
            "a-3",
            online.merchant.id,
            cutoffAt = now + 3_600_000L,
            summary = "饭团团",
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            tags = listOf("饭团"),
        )

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(campusBread, campusUntagged, onlineRice),
                    leads = emptyList(),
                    merchants = listOf(campus, online),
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

        // 默认「全部」：带标签、无标签旧活动都可见。
        composeRule.onNodeWithText("面包团").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("无标签团").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("饭团团").performScrollTo().assertIsDisplayed()

        // 按形态筛选：线上团购不出现，校园团餐两张都在。
        composeRule.onNodeWithTag("filter_mode_CAMPUS_GROUP_MEAL").performScrollTo().performClick()
        composeRule.waitForText("面包团").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("无标签团").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("饭团团").assertDoesNotExist()

        // 叠加标签筛选：无标签旧活动被滤掉，只剩面包团。
        composeRule.onNodeWithTag("filter_tag_0").performScrollTo().performClick()
        composeRule.waitForText("面包团").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("无标签团").assertDoesNotExist()

        // 形态切到线上团购且标签仍是面包：组合条件下无匹配。
        composeRule.onNodeWithTag("filter_mode_ONLINE_GROUP_BUY").performScrollTo().performClick()
        composeRule.waitForText("当前筛选条件下没有开团活动。").performScrollTo().assertIsDisplayed()

        // 取消标签、保留线上团购：饭团团回到列表。
        composeRule.onNodeWithTag("filter_tag_0").performScrollTo().performClick()
        composeRule.waitForText("饭团团").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("面包团").assertDoesNotExist()
    }

    @Test
    fun defaultSegmentHidesCutoffAndHistory_segmentsSwitchThem() {
        val merchant = profile("m-a", "甜品商家A")
        val bookable = activity("a-book", merchant.merchant.id, cutoffAt = now + 3_600_000L, summary = "可订团")
        val cutoff = GroupBuyActivity(
            activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            id = "a-cut",
            merchantId = merchant.merchant.id,
            channelEntryId = null,
            openAtEpochMillis = now - 4 * 3_600_000L,
            cutoffAtEpochMillis = now - 3_600_000L,
            cutoffIsEstimated = false,
            pickupAtEpochMillis = now + 3_600_000L,
            summary = "截单团",
            isClosed = false,
            disposition = GroupBuyDisposition.JOINED,
            manuallyEdited = true,
            tags = emptyList(),
            bookingState = BookingState.UNKNOWN,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        val ended = activity(
            "a-end",
            merchant.merchant.id,
            cutoffAt = now - 24 * 3_600_000L,
            summary = "结束团",
            isClosed = true,
        )

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(bookable, cutoff, ended),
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

        // 默认可订中：只看到可订团，截单与历史都不出现。
        composeRule.onNodeWithText("可订团").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("截单团").assertDoesNotExist()
        composeRule.onNodeWithText("结束团").assertDoesNotExist()

        // 切全部：已截单折叠为分区头，展开后才看到截单团。
        composeRule.onNodeWithTag("segment_ALL").performScrollTo().performClick()
        composeRule.waitForText("已截单（1）").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("截单团").assertDoesNotExist()
        composeRule.onNodeWithTag("cutoff_section").performScrollTo().performClick()
        composeRule.waitForText("截单团").performScrollTo().assertIsDisplayed()

        // 切历史：看到已结束的场。
        composeRule.onNodeWithTag("segment_HISTORY").performScrollTo().performClick()
        composeRule.waitForText("结束团").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun editorReusesExistingTagsAndAddsNewTagIntoDraft() {
        val merchant = profile("m-a", "甜品商家A")
        var saved: GroupBuyActivityDraft? = null

        composeRule.setContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchant),
                existing = null,
                zoneId = zone,
                nowEpochMillis = now,
                existingTags = listOf("面包", "饭团"),
                onBack = {},
                onSave = { saved = it },
            )
        }

        // 复用已有标签：点建议 chips 加入已选集合。
        composeRule.onNodeWithTag("activity_tag_suggestion_0").performScrollTo().performClick()
        // 新增标签：输入后添加。
        composeRule.onNodeWithTag("activity_tag_input").performScrollTo().performTextInput(" 甜品 ")
        composeRule.onNodeWithTag("activity_tag_add").performClick()

        composeRule.onNodeWithTag("save_activity_button").performClick()

        val draft = requireNotNull(saved)
        assertThat(draft.tags).containsExactly("面包", "甜品")
    }

    @Test
    fun searchHitsMerchantNameAliasSourceGroupAndSummary_keywordTrimsAndIgnoresCase() {
        val sweet = profile("m-a", "岭南甜品屋", aliases = listOf("阿甜"))
        val online = profile("m-b", "线上店", SupplyMode.ONLINE_BAKERY)
        val sushi = profile("m-c", "寿司屋")
        val sweetBread = activity("a-1", sweet.merchant.id, cutoffAt = now + 3_600_000L, summary = "贝果 9.9 元", tags = listOf("面包"))
        val onlineBread = activity(
            "a-2",
            online.merchant.id,
            cutoffAt = now + 3_600_000L,
            summary = "海盐面包",
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            tags = listOf("面包"),
        )
        val sushiMeal = activity("a-3", sushi.merchant.id, cutoffAt = now + 3_600_000L, summary = "寿司便当")

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(sweetBread, onlineBread, sushiMeal),
                    leads = emptyList(),
                    merchants = listOf(sweet, online, sushi),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                    sourceNamesByMerchant = mapOf(sweet.merchant.id to listOf("二饭面包接龙群")),
                )
            }
        }

        val search = composeRule.onNodeWithTag("activity_search")

        // 商家名命中（首尾空白归一）：只留甜品屋那条。
        search.performTextInput(" 岭南甜品屋 ")
        composeRule.onNodeWithText("贝果 9.9 元").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("海盐面包").assertDoesNotExist()
        composeRule.onNodeWithText("寿司便当").assertDoesNotExist()

        // 别名命中。
        search.performTextClearance()
        search.performTextInput("阿甜")
        composeRule.onNodeWithText("贝果 9.9 元").performScrollTo().assertIsDisplayed()

        // 来源群名命中。
        search.performTextClearance()
        search.performTextInput("二饭面包接龙群")
        composeRule.onNodeWithText("贝果 9.9 元").performScrollTo().assertIsDisplayed()

        // 活动摘要命中：锚定商家名，避免搜索框文本与摘要互相匹配。
        search.performTextClearance()
        search.performTextInput("贝果")
        composeRule.onNodeWithText("岭南甜品屋").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("寿司便当").assertDoesNotExist()

        // 关键词切到别家：前一条被滤掉，输入内容保留在搜索框。
        search.performTextClearance()
        search.performTextInput("寿司")
        composeRule.onNodeWithText("寿司便当").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("贝果 9.9 元").assertDoesNotExist()
        search.assert(hasText("寿司"))
    }

    @Test
    fun searchStacksWithModeAndTag_keywordSurvivesFilterChange() {
        val campus = profile("m-a", "校园馆")
        val online = profile("m-b", "线上店", SupplyMode.ONLINE_BAKERY)
        val campusBread = activity(
            "a-1",
            campus.merchant.id,
            cutoffAt = now + 3_600_000L,
            summary = "海盐面包",
            tags = listOf("面包"),
        )
        val campusRice = activity(
            "a-2",
            campus.merchant.id,
            cutoffAt = now + 3_600_000L,
            summary = "饭团双拼",
            tags = listOf("饭团"),
        )
        val onlineBread = activity(
            "a-3",
            online.merchant.id,
            cutoffAt = now + 3_600_000L,
            summary = "全麦面包",
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            tags = listOf("面包"),
        )

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(campusBread, campusRice, onlineBread),
                    leads = emptyList(),
                    merchants = listOf(campus, online),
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

        composeRule.onNodeWithTag("activity_search").performTextInput("面包")

        // 叠加形态筛选：关键词不被清空，校园团餐里只剩面包那条。
        composeRule.onNodeWithTag("filter_mode_CAMPUS_GROUP_MEAL").performScrollTo().performClick()
        composeRule.waitForText("海盐面包").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("饭团双拼").assertDoesNotExist()

        // 叠加标签筛选：形态与标签同时命中，仍只剩面包那条。
        composeRule.onNodeWithTag("filter_tag_0").performScrollTo().performClick()
        composeRule.waitForText("海盐面包").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("饭团双拼").assertDoesNotExist()

        // 形态切到线上团购：关键词与标签仍生效，线上面包回到列表。
        composeRule.onNodeWithTag("filter_mode_ONLINE_GROUP_BUY").performScrollTo().performClick()
        composeRule.waitForText("全麦面包").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("海盐面包").assertDoesNotExist()
    }

    @Test
    fun emptyState_showsNoDataGuideWhenActivitiesEmpty() {
        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = emptyList(),
                    merchants = emptyList(),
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
        composeRule.onNodeWithText("还没有开团活动。可以从上面的捕获线索 1 键转化，或手动新建一场校园团餐 / 线上团购开团。")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun emptyState_showsFilteredOutMessageWhenFiltersMatchNothing() {
        val campus = profile("m-a", "校园馆")
        val campusBread = activity(
            "a-1",
            campus.merchant.id,
            cutoffAt = now + 3_600_000L,
            summary = "海盐面包",
            tags = listOf("面包"),
        )

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(campusBread),
                    leads = emptyList(),
                    merchants = listOf(campus),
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
        composeRule.onNodeWithTag("activity_search").performTextInput("寿司")
        composeRule.onNodeWithText("当前筛选条件下没有开团活动。").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("海盐面包").assertDoesNotExist()
    }
}
