package com.campuseats.purchase

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeAdviceAlarmPort
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AdviceReminderSchedulerTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var alarmPort: FakeAdviceAlarmPort
    private lateinit var scheduler: AdviceReminderScheduler

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var dataStoreScope: TestScope

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(
            LocalDate.of(2025, 10, 9).atTime(9, 0).atZone(zone).toInstant().toEpochMilli(),
            zone,
        )
        dataStoreScope = TestScope(UnconfinedTestDispatcher())
        val dataStore = TestFixtures.newTestDataStore(tempFolder.newFolder("prefs"), dataStoreScope)
        preferences = UserPreferencesRepository(dataStore)
        alarmPort = FakeAdviceAlarmPort()
        scheduler = AdviceReminderScheduler(preferences, alarmPort, clock)
    }

    @After
    fun tearDown() {
        database.close()
        dataStoreScope.cancel()
    }

    @Test
    fun rescheduleAll_disabled_cancelsAlarmAndSchedulesNothing() = runTest {
        scheduler.rescheduleAll()

        assertThat(alarmPort.cancelAllCount).isEqualTo(1)
        assertThat(alarmPort.scheduled).isEmpty()
    }

    @Test
    fun rescheduleAll_enabled_schedulesNextDailyTriggerAtConfiguredTime() = runTest {
        preferences.setAdviceAutoGenerateEnabled(true)

        scheduler.rescheduleAll()

        assertThat(alarmPort.scheduled).hasSize(1)
        val expected = LocalDate.of(2025, 10, 9).atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        assertThat(alarmPort.scheduled.single().triggerAtEpochMillis).isEqualTo(expected)
    }

    @Test
    fun rescheduleAll_pastTimeRollsOverToTomorrow() = runTest {
        preferences.setAdviceAutoGenerateEnabled(true)
        clock.setMillis(
            LocalDate.of(2025, 10, 9).atTime(21, 30).atZone(zone).toInstant().toEpochMilli(),
        )

        scheduler.rescheduleAll()

        assertThat(alarmPort.scheduled).hasSize(1)
        val expected = LocalDate.of(2025, 10, 10).atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        assertThat(alarmPort.scheduled.single().triggerAtEpochMillis).isEqualTo(expected)
    }

    @Test
    fun onEnabledToggled_off_cancelsExistingAlarm() = runTest {
        preferences.setAdviceAutoGenerateEnabled(true)
        scheduler.rescheduleAll()

        scheduler.onEnabledToggled(false)

        assertThat(alarmPort.cancelAllCount).isEqualTo(2)
        assertThat(alarmPort.scheduled).isEmpty()
    }

    @Test
    fun onTimeChanged_reschedulesNextTrigger() = runTest {
        preferences.setAdviceAutoGenerateEnabled(true)
        scheduler.rescheduleAll()
        preferences.setAdviceDailyTime(18, 30)

        scheduler.onTimeChanged()

        assertThat(alarmPort.scheduled).hasSize(1)
        val expected = LocalDate.of(2025, 10, 9).atTime(18, 30).atZone(zone).toInstant().toEpochMilli()
        assertThat(alarmPort.scheduled.last().triggerAtEpochMillis).isEqualTo(expected)
    }

    @Test
    fun scheduleNextAfterAlarm_disabled_schedulesNothing() = runTest {
        scheduler.scheduleNextAfterAlarm()

        assertThat(alarmPort.scheduled).isEmpty()
    }
}
