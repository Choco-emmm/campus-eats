package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.AiModule
import com.campuseats.parser.TokenUsage
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AiTokenUsageRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var repository: AiTokenUsageRepository

    private val dayMillis = 24 * 60 * 60_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L) // 2025-10-09（上海时区）
        repository = AiTokenUsageRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun record_todayAggregatesPerModule() = runTest {
        repository.record(AiModule.DAILY_RECOMMENDATION, TokenUsage(10, 6, 16))
        repository.record(AiModule.DAILY_RECOMMENDATION, TokenUsage(4, 2, 6))
        repository.record(AiModule.PURCHASE_ADVICE, TokenUsage(20, 10, 30))

        val today = repository.observeTodayByModule().first()
        assertThat(today[AiModule.DAILY_RECOMMENDATION]).isEqualTo(TokenUsage(14, 8, 22))
        assertThat(today[AiModule.PURCHASE_ADVICE]).isEqualTo(TokenUsage(20, 10, 30))
        assertThat(today[AiModule.VISION]).isNull()
    }

    @Test
    fun record_yesterdayCountedInMonthButNotToday() = runTest {
        repository.record(AiModule.MANUAL_TEXT, TokenUsage(5, 3, 8))

        clock.advanceByMillis(2 * dayMillis)
        repository.record(AiModule.MANUAL_TEXT, TokenUsage(7, 4, 11))

        val today = repository.observeTodayByModule().first()
        assertThat(today[AiModule.MANUAL_TEXT]).isEqualTo(TokenUsage(7, 4, 11))

        val month = repository.observeMonthByModule().first()
        assertThat(month[AiModule.MANUAL_TEXT]).isEqualTo(TokenUsage(12, 7, 19))
    }

    @Test
    fun record_oldMonthRowIsNotCountedInTodayOrMonth() = runTest {
        repository.record(AiModule.NOTIFY_HOSTED, TokenUsage(9, 1, 10))

        clock.advanceByMillis(31 * dayMillis)
        repository.record(AiModule.NOTIFY_HOSTED, TokenUsage(3, 2, 5))

        val today = repository.observeTodayByModule().first()
        assertThat(today[AiModule.NOTIFY_HOSTED]).isEqualTo(TokenUsage(3, 2, 5))

        val month = repository.observeMonthByModule().first()
        assertThat(month[AiModule.NOTIFY_HOSTED]).isEqualTo(TokenUsage(3, 2, 5))
    }

    @Test
    fun record_zeroUsagePersistedAsZeroWithoutThrowing() = runTest {
        repository.record(AiModule.VISION, TokenUsage.ZERO)

        val today = repository.observeTodayByModule().first()
        assertThat(today[AiModule.VISION]).isEqualTo(TokenUsage.ZERO)
    }
}
