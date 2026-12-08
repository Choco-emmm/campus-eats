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
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.GroupBuyOrderRepository
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.db.CampusEatsDatabase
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
    private lateinit var service: GroupBuyOrderFulfillmentService
    private lateinit var calendar: FakeCalendarPort
    private lateinit var activityId: String

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        val merchants = MerchantRepository(database, clock)
        val activities = GroupBuyRepository(database, clock)
        orders = GroupBuyOrderRepository(database, clock)
        calendar = FakeCalendarPort()

        val merchant = merchants.createMerchant(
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
        val activity = activities.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "周五吐司团",
                disposition = GroupBuyDisposition.JOINED,
            )
        )
        activityId = activity.id
        service = GroupBuyOrderFulfillmentService(orders, calendar, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun draft(calendarSyncEnabled: Boolean = true) = GroupBuyOrderDraft(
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

