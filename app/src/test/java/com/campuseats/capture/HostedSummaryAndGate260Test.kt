package com.campuseats.capture

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.notify.HostedBatchMessage
import com.campuseats.notify.HostedBatchRequest
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.ParseInput
import com.campuseats.parser.ParseMode
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.ActivityListSegment
import com.campuseats.storage.ActivityStage
import com.campuseats.storage.ActivityStageRules
import com.campuseats.storage.BookingState
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TimeSource
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeOcrEngine
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setThemedContent
import com.campuseats.ui.groupbuy.GroupBuysAndLeadsSection
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HostedSummaryAndGate260Test {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private lateinit var db: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository

    private fun epochMillis(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(epochMillis(LocalDate.of(2026, 12, 13), 19, 13), zone)
        merchants = MerchantRepository(db, clock)
        groupBuys = GroupBuyRepository(db, clock)
        leads = CaptureLeadRepository(db, clock, groupBuys)
        watchSources = WatchSourceRepository(db, clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun hostedCreate_withOpenAndCutoffButMissingPickup_landsBookable_andSanitizesSummaryAndPrompt() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "幸福小院",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        watchSources.save(
            merchantId = merchant.merchant.id,
            sourceName = "幸福小院2群",
            sourceType = WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.AI_HOSTED,
        )
        val capturedPrompts = mutableListOf<String>()
        val fakeL2 = object : L2ParserClient {
            override suspend fun parse(input: ParseInput): Result<String> {
                capturedPrompts.add(input.systemPrompt.orEmpty())
                return Result.success(
                    """
                    {"actions":[{
                      "action":"CREATE",
                      "confidence":"LOW",
                      "supplyMode":"CAMPUS_GROUP_MEAL",
                      "openAt":"2026-12-13 19:00",
                      "cutoffAt":"2026-12-14 08:00",
                      "summary":"AI 推测·待核实：周一午餐接龙"
                    }]}
                    """.trimIndent(),
                )
            }
        }
        val service = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
            l2Client = fakeL2,
        )

        val outcome = service.ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "幸福小院2群",
                history = emptyList(),
                current = listOf(HostedBatchMessage("m1", "王大: @所有人", clock.nowEpochMillis(), null, false)),
            ),
        )
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)

        val activity = groupBuys.observeActivities().first().single()
        assertThat(ActivityStageRules.derive(activity, clock.nowEpochMillis(), zone))
            .isEqualTo(ActivityStage.BOOKABLE)
        assertThat(activity.summary).isEqualTo("周一午餐接龙")
        assertThat(activity.summary).doesNotContain("AI 推测·待核实")
        assertThat(capturedPrompts.single()).contains("严禁写入推理过程")
        assertThat(capturedPrompts.single()).contains("即使消息未写取餐点或取餐时间，confidence 仍标 HIGH")
    }

    @Test
    fun activityCard_displaysAiAndPendingBadgesSeparatelyFromCleanSummary() {
        val now = clock.nowEpochMillis()
        val merchant = TestFixtures.merchantProfile(id = "m-1", name = "幸福小院")
        val pendingActivity = GroupBuyActivity(
            id = "act-pending",
            merchantId = "m-1",
            activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            channelEntryId = null,
            openAtEpochMillis = null,
            cutoffAtEpochMillis = null,
            cutoffIsEstimated = false,
            pickupAtEpochMillis = null,
            summary = "周一午餐接龙",
            isClosed = false,
            disposition = GroupBuyDisposition.PENDING,
            manuallyEdited = false,
            bookingState = BookingState.UNKNOWN,
            timeSource = TimeSource.AI,
            mealDateEpochDay = LocalDate.of(2026, 12, 14).toEpochDay(),
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )

        composeRule.setThemedContent {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(pendingActivity),
                    leads = emptyList(),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    initialSegment = ActivityListSegment.PENDING_VERIFICATION,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                )
            }
        }

        composeRule.onNodeWithTag("activity_time_source_act-pending", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextEquals("AI 识别")
        composeRule.onNodeWithTag("activity_pending_badge_act-pending", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextEquals("待核实")
        composeRule.onNodeWithText("周一午餐接龙").performScrollTo().assertIsDisplayed()
    }
}
