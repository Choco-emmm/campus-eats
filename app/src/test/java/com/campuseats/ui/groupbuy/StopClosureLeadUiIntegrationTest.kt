package com.campuseats.ui.groupbuy

import android.content.Context
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.BookingState
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.CaptureLeadStatus
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.LeadSlot
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.setScrollableThemedContent
import com.campuseats.testutil.waitForTag
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * 停接线索核实到活动状态与线索关闭的端到端契约（ticket 176）：
 * - 待确认线索展示停接触发依据与候选场次；
 * - 确认归属后只关闭所选场次，其余场次与独立接龙保持原值；
 * - 未确认前活动状态不被改写；
 * - 确认后线索离开收件箱。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StopClosureLeadUiIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L // 2025-10-09 14:13 CST

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var activities: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository

    private lateinit var merchant: MerchantProfile

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(now)
        merchants = MerchantRepository(database, clock)
        activities = GroupBuyRepository(database, clock)
        leads = CaptureLeadRepository(database, clock, activities)
        runBlocking {
            merchant = merchants.createMerchant(
                MerchantDraft(
                    name = "波波团餐",
                    supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                    stance = MerchantStance.TO_EXPLORE,
                    channels = listOf(
                        ChannelEntryDraft(
                            platform = ChannelPlatform.WECHAT_GROUP,
                            label = "群接龙",
                            rawTarget = "campus-eats://group/波波团餐",
                            isPreferred = true,
                        )
                    ),
                )
            )
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun millis(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun seedActivity(
        date: LocalDate,
        slot: CampusMealSlot,
        openAt: Long?,
        cutoffAt: Long?,
        pickupAt: Long?,
        summary: String,
    ): GroupBuyActivity = runBlocking {
        activities.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = openAt,
                cutoffAtEpochMillis = cutoffAt,
                pickupAtEpochMillis = pickupAt,
                summary = summary,
                mealDateEpochDay = date.toEpochDay(),
                mealSlot = slot,
            )
        )!!
    }

    private fun mount(
        lead: CaptureLead,
        allActivities: List<GroupBuyActivity>,
        onConfirmStopClosure: (CaptureLead, GroupBuyActivity) -> Unit,
    ) {
        composeRule.setScrollableThemedContent {
            GroupBuysAndLeadsSection(
                activities = allActivities,
                leads = listOf(lead),
                merchants = listOf(merchant),
                zoneId = zone,
                nowEpochMillis = clock.nowEpochMillis(),
                onConvertLead = { _, _, _, _, _, _ -> },
                onConfirmStopClosure = onConfirmStopClosure,
                onDiscardLead = {},
                onOpenActivity = {},
                onCreateActivity = {},
                onSetDisposition = { _, _ -> },
                onDeleteActivity = { _ -> },
            )
        }
    }

    @Test
    fun stopClosureLead_confirmsOnlySelectedActivity_otherRemainsOpen() = runBlocking {
        val today = clock.today()
        val lunch = seedActivity(
            today, CampusMealSlot.LUNCH,
            millis(today, 11, 0), millis(today, 11, 40), millis(today, 12, 10), "10.09 午餐",
        )
        val dinner = seedActivity(
            today, CampusMealSlot.DINNER,
            millis(today, 17, 30), millis(today, 19, 0), null, "10.09 晚餐",
        )
        val lead = leads.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "波波团餐：现在停接",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today.toEpochDay(), mealSlot = null)),
        )
        mount(lead, activities.observeActivities().first()) { target, activity ->
            runBlocking { leads.confirmStopClosure(target.id, activity.id) }
        }

        // AC1：线索卡片展示停接触发依据、待确认原因与候选场次列表。
        composeRule.onNodeWithTag("lead_stop_basis_0").assertIsDisplayed()
        composeRule.onNodeWithTag("lead_stop_basis_0").assert(hasText("停接词「停接」", substring = true))
        composeRule.onNodeWithTag("lead_stop_reason_0").assertIsDisplayed()
        composeRule.onNodeWithTag("lead_stop_reason_0").assert(hasText("只有用餐日", substring = true))
        composeRule.onNodeWithText("2 场候选活动").assertIsDisplayed()

        // AC3：未确认前活动状态保持原值。
        val lunchBefore = activities.getActivity(lunch.id)!!
        val dinnerBefore = activities.getActivity(dinner.id)!!
        assertThat(lunchBefore.isClosed).isFalse()
        assertThat(dinnerBefore.isClosed).isFalse()

        // AC2：确认归属后只关闭所选午餐场次，晚餐保持可订。
        composeRule.onNodeWithTag("lead_stop_confirm_0").performScrollTo().performClick()
        composeRule.waitForTag("quick_activity_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_activity_row_${lunch.id}").performClick()

        val closedLunch = activities.getActivity(lunch.id)!!
        val keptDinner = activities.getActivity(dinner.id)!!
        assertThat(closedLunch.isClosed).isTrue()
        assertThat(closedLunch.bookingState).isEqualTo(BookingState.CLOSED)
        assertThat(keptDinner.isClosed).isFalse()
        assertThat(keptDinner.bookingState).isEqualTo(dinnerBefore.bookingState)

        // AC4：线索确认后关闭，离开收件箱。
        assertThat(leads.getLead(lead.id)?.status).isEqualTo(CaptureLeadStatus.CONVERTED)
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    @Test
    fun stopClosureLead_unboundMerchant_showsSourceNotBoundHint() = runBlocking {
        val lead = leads.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "栗子泥面包团：现在停接",
            merchantId = null,
            candidateMerchantName = "栗子泥面包团",
            slots = emptyList(),
        )
        mount(lead, emptyList()) { _, _ -> }

        composeRule.onNodeWithTag("lead_stop_reason_0")
            .assert(hasText("未绑定到已收录商家", substring = true))
        composeRule.onNodeWithText("0 场候选活动").assertIsDisplayed()
        composeRule.onNodeWithTag("lead_stop_confirm_0")
            .assert(hasText("绑定商家后确认停接", substring = true))
        composeRule.waitForIdle()
    }

    @Test
    fun stopClosureLead_beforeConfirmation_activitiesKeepOriginalState() = runBlocking {
        val today = clock.today()
        val lunch = seedActivity(
            today, CampusMealSlot.LUNCH,
            millis(today, 11, 0), millis(today, 11, 40), millis(today, 12, 10), "10.09 午餐",
        )
        val dinner = seedActivity(
            today, CampusMealSlot.DINNER,
            millis(today, 17, 30), millis(today, 19, 0), null, "10.09 晚餐",
        )
        val lead = leads.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "波波团餐：现在停接",
            merchantId = merchant.merchant.id,
            slots = emptyList(),
        )
        val before = activities.observeActivities().first().associateBy { it.id }
        mount(lead, before.values.toList()) { _, _ -> }
        composeRule.waitForIdle()

        val after = activities.observeActivities().first().associateBy { it.id }
        before.forEach { (id, original) ->
            val reloaded = after[id]!!
            assertThat(reloaded.isClosed).isEqualTo(original.isClosed)
            assertThat(reloaded.bookingState).isEqualTo(original.bookingState)
        }
        assertThat(leads.getLead(lead.id)?.status).isEqualTo(CaptureLeadStatus.PENDING)
    }
}
