package com.campuseats.groupbuy

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.testutil.FakeClock
import com.campuseats.reminder.CalendarEventSync
import com.campuseats.reminder.CalendarPort
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.CourierType
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.GroupBuyOrderRepository
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.db.CampusEatsDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyOrderFulfillmentServiceTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var orders: GroupBuyOrderRepository
    private lateinit var activities: GroupBuyRepository
    private lateinit var merchants: MerchantRepository
    private lateinit var service: GroupBuyOrderFulfillmentService
    private lateinit var calendar: FakeCalendarPort
    private lateinit var activityId: String
    private lateinit var onlineMerchantId: String
    private lateinit var campusMerchantId: String

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        activities = GroupBuyRepository(database, clock)
        orders = GroupBuyOrderRepository(database, clock)
        calendar = FakeCalendarPort()

        val online = merchants.createMerchant(
            MerchantDraft(
                name = "吐司店",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WEIDIAN,
                        label = "微店",
                        rawTarget = "campus-eats://shop/toast",
                    )
                ),
            )
        )
        onlineMerchantId = online.merchant.id
        val campus = merchants.createMerchant(
            MerchantDraft(
                name = "校园小馆",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WEIDIAN,
                        label = "微店",
                        rawTarget = "campus-eats://shop/campus",
                    )
                ),
            )
        )
        campusMerchantId = campus.merchant.id
        val activity = activities.upsert(
            GroupBuyActivityDraft(
                merchantId = onlineMerchantId,
                summary = "周五吐司团",
                disposition = GroupBuyDisposition.JOINED,
            )
        )
        activityId = activity.id
        service = GroupBuyOrderFulfillmentService(database, orders, activities, calendar, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun draft(calendarSyncEnabled: Boolean = true, activityId: String = this.activityId) =
        GroupBuyOrderDraft(
            activityId = activityId,
            items = listOf(GroupBuyOrderItem("生吐司", 2, 1800)),
            courier = CourierType.SF_EXPRESS_COLD,
            origin = "杭州",
            destinationProvince = "广东",
            shipDateEpochDay = 20_000L,
            calendarSyncEnabled = calendarSyncEnabled,
        )

    @Test
    fun saveWritesAllDayEventAndStoresItsId() = runTest {
        val saved = service.save(draft(), merchantName = "吐司店")

        val written = calendar.written.single()
        assertEquals("吐司店 预计收货", written.title)
        assertTrue(written.allDay)
        assertNotNull(saved.calendarEventId)
        assertEquals(20_002L, saved.etaStartEpochDay)
        assertEquals(20_003L, saved.etaEndEpochDay)

        val reloaded = orders.observeOrders().first().single()
        assertEquals(saved.calendarEventId, reloaded.calendarEventId)
    }

    @Test
    fun editingReplacesPreviousEventInsteadOfDuplicating() = runTest {
        val first = service.save(draft(), merchantName = "吐司店")
        val second = service.save(draft().copy(id = first.id), merchantName = "吐司店")

        assertEquals(listOf(first.calendarEventId), calendar.deleted)
        assertEquals(2, calendar.written.size)
        assertTrue(first.calendarEventId != second.calendarEventId)
        assertEquals(second.calendarEventId, orders.observeOrders().first().single().calendarEventId)
    }

    @Test
    fun disablingSyncRemovesEventAndClearsId() = runTest {
        val first = service.save(draft(), merchantName = "吐司店")
        val second = service.save(draft(calendarSyncEnabled = false).copy(id = first.id), merchantName = "吐司店")

        assertEquals(listOf(first.calendarEventId), calendar.deleted)
        assertNull(second.calendarEventId)
        assertNull(orders.observeOrders().first().single().calendarEventId)
    }

    @Test
    fun deleteRemovesEventThenRow() = runTest {
        val saved = service.save(draft(), merchantName = "吐司店")
        service.delete(saved)

        assertEquals(listOf(saved.calendarEventId), calendar.deleted)
        assertTrue(orders.observeOrders().first().isEmpty())
    }

    @Test
    fun manualEtaOverrideSurvivesRepositoryAndMatchesEventDay() = runTest {
        val saved = service.save(
            draft().copy(etaManuallyOverridden = true, etaStartEpochDay = 20_010L, etaEndEpochDay = 20_012L),
            merchantName = "吐司店",
        )

        assertEquals(20_010L, saved.etaStartEpochDay)
        assertTrue(saved.etaManuallyOverridden)
        assertEquals(java.time.LocalDate.ofEpochDay(20_010L), java.time.Instant.ofEpochMilli(calendar.written.single().startEpochMillis).atZone(java.time.ZoneId.of("Asia/Shanghai")).toLocalDate())
    }

    @Test
    fun savingOrderToPendingActivity_flipsItToJoined() = runTest {
        val pending = activities.upsert(
            GroupBuyActivityDraft(
                merchantId = campusMerchantId,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                summary = "本场改发快递",
            )
        )

        service.save(draft(activityId = pending.id), merchantName = "校园小馆")

        val reloaded = requireNotNull(activities.getActivity(pending.id))
        assertThat(reloaded.disposition).isEqualTo(GroupBuyDisposition.JOINED)
        assertThat(reloaded.isClosed).isFalse()
        val order = orders.observeOrders().first().single()
        assertThat(order.activityId).isEqualTo(pending.id)
    }

    @Test
    fun merchantOnlySave_autoCreatesJoinedActivityInheritingOnlineMode() = runTest {
        val saved = service.save(
            draft(activityId = "", calendarSyncEnabled = false),
            merchantName = "吐司店",
            merchantId = onlineMerchantId,
        )

        val activity = requireNotNull(activities.getActivity(saved.activityId))
        assertThat(activity.openAtEpochMillis).isEqualTo(clock.nowEpochMillis())
        assertThat(activity.isClosed).isFalse()
        assertThat(activity.merchantId).isEqualTo(onlineMerchantId)
        assertThat(activity.disposition).isEqualTo(GroupBuyDisposition.JOINED)
        assertThat(activity.activityMode).isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY)
        assertThat(saved.activityId).isEqualTo(activity.id)
        val order = orders.observeOrders().first().single()
        assertThat(order.activityId).isEqualTo(activity.id)
    }

    @Test
    fun merchantOnlySave_rejectsCampusWithoutPersistingAnOrderOrActivity() = runTest {
        val before = activities.getAllActivities().map { it.id }
        val result = runCatching {
            service.save(
                draft(activityId = "", calendarSyncEnabled = false),
                merchantName = "校园小馆",
                merchantId = campusMerchantId,
            )
        }
        assertThat(result.exceptionOrNull()).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(orders.getAllOrders()).isEmpty()
        assertThat(activities.getAllActivities().map { it.id }).containsExactlyElementsIn(before)
    }

    @Test
    fun merchantOnlySave_withoutMerchantId_failsWithoutPersistingOrder() = runTest {
        val activityCountBefore = activities.observeActivities().first().size
        val result = runCatching {
            service.save(draft(activityId = "", calendarSyncEnabled = false), merchantName = "商家")
        }

        assertThat(result.isFailure).isTrue()
        assertThat(orders.observeOrders().first()).isEmpty()
        assertThat(activities.observeActivities().first()).hasSize(activityCountBefore)
    }

}

private class FakeCalendarPort : CalendarPort {
    val written = mutableListOf<CalendarEventSync>()
    val deleted = mutableListOf<String>()
    private var nextId = 0

    override fun writeEvent(event: CalendarEventSync): String {
        written += event
        nextId++
        return "event-$nextId"
    }

    override fun deleteEvent(eventId: String) {
        deleted += eventId
    }
}

