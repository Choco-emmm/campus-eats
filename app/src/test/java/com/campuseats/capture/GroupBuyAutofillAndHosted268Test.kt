package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.notify.HostedBatchMessage
import com.campuseats.notify.HostedBatchRequest
import com.campuseats.parser.AiModule
import com.campuseats.parser.AuditedL2Transport
import com.campuseats.parser.ByokConfig
import com.campuseats.parser.OpenAiCompatibleL2Client
import com.campuseats.parser.ParseMode
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.AiEgressAuditRepository
import com.campuseats.storage.AiTokenUsageRepository
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingState
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.PickupPointDraft
import com.campuseats.storage.PickupPointRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TimeSource
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.FakeL2Transport
import com.campuseats.testutil.FakeOcrEngine
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyAutofillAndHosted268Test {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val dec14 = LocalDate.of(2026, 12, 14)
    private lateinit var db: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var pickupPoints: PickupPointRepository
    private lateinit var aiAudit: AiEgressAuditRepository
    private lateinit var usageRepo: AiTokenUsageRepository

    private fun epochMillis(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(epochMillis(dec14, 9, 0), zone)
        merchants = MerchantRepository(db, clock)
        groupBuys = GroupBuyRepository(db, clock)
        leads = CaptureLeadRepository(db, clock, groupBuys)
        watchSources = WatchSourceRepository(db, clock)
        pickupPoints = PickupPointRepository(db, clock)
        aiAudit = AiEgressAuditRepository(db, clock)
        usageRepo = AiTokenUsageRepository(db, clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun sampleActivity(
        id: String,
        pickupAt: Long?,
        pointIds: List<String> = emptyList(),
        openAt: Long? = null,
        cutoffAt: Long? = null,
    ) = GroupBuyActivity(
        id = id,
        merchantId = "m-1",
        activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        channelEntryId = null,
        openAtEpochMillis = openAt,
        cutoffAtEpochMillis = cutoffAt,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = pickupAt,
        summary = "历史活动",
        isClosed = true,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = false,
        providedPickupPointIds = pointIds,
        mealDateEpochDay = dec14.minusDays(1).toEpochDay(),
        mealSlot = CampusMealSlot.LUNCH,
        bookingState = BookingState.ACCEPTING,
        createdAtEpochMillis = epochMillis(dec14.minusDays(1), 9, 0),
        updatedAtEpochMillis = epochMillis(dec14.minusDays(1), 9, 0),
    )

    @Test
    fun pureResolver_pickupPriority_explicitOverRuleOverHistory_andDiscardsInverted() {
        val cutoff = epochMillis(dec14, 11, 30)
        val explicitPickup = epochMillis(dec14, 12, 15)
        val rule = BookingWindowRule(
            id = "r-lunch",
            slot = CampusMealSlot.LUNCH,
            openMinuteOfDay = 9 * 60,
            cutoffMinuteOfDay = 11 * 60 + 30,
            pickupMinuteOfDay = 12 * 60,
        )
        val history = listOf(
            sampleActivity(
                id = "h-1",
                pickupAt = epochMillis(dec14.minusDays(1), 12, 30),
                pointIds = listOf("p-hist"),
            ),
        )

        val fromExplicit = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = explicitPickup,
            explicitPointIds = listOf("p-msg"),
            cutoffAtEpochMillis = cutoff,
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = rule,
            effectiveDefaultPointIds = listOf("p-default"),
            recentConfirmedSameSlot = history,
            zoneId = zone,
        )
        assertThat(fromExplicit.pickupAtEpochMillis).isEqualTo(explicitPickup)
        assertThat(fromExplicit.providedPickupPointIds).containsExactly("p-msg")

        val fromRuleAndDefault = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = null,
            explicitPointIds = emptyList(),
            cutoffAtEpochMillis = cutoff,
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = rule,
            effectiveDefaultPointIds = listOf("p-default-1", "p-default-2"),
            recentConfirmedSameSlot = history,
            zoneId = zone,
        )
        assertThat(fromRuleAndDefault.pickupAtEpochMillis).isEqualTo(epochMillis(dec14, 12, 0))
        assertThat(fromRuleAndDefault.providedPickupPointIds)
            .containsExactly("p-default-1", "p-default-2").inOrder()

        val fromHistory = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = null,
            explicitPointIds = emptyList(),
            cutoffAtEpochMillis = cutoff,
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = null,
            effectiveDefaultPointIds = emptyList(),
            recentConfirmedSameSlot = history,
            zoneId = zone,
        )
        assertThat(fromHistory.pickupAtEpochMillis).isEqualTo(epochMillis(dec14, 12, 30))
        assertThat(fromHistory.providedPickupPointIds).containsExactly("p-hist")

        // Anti-inversion guard: fallback candidate < cutoffAt is discarded.
        val lateCutoff = epochMillis(dec14, 12, 45)
        val discarded = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = null,
            explicitPointIds = emptyList(),
            cutoffAtEpochMillis = lateCutoff,
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = rule,
            effectiveDefaultPointIds = emptyList(),
            recentConfirmedSameSlot = history,
            zoneId = zone,
        )
        assertThat(discarded.pickupAtEpochMillis).isNull()
    }
}
