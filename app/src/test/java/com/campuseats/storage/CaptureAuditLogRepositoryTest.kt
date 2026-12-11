package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
class CaptureAuditLogRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var repository: CaptureAuditLogRepository

    private val dayMillis = 24 * 60 * 60_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        repository = CaptureAuditLogRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun recordsAreLinkedWithSourceOutcomeAndCleanedFlag() = runTest {
        repository.record(
            sourceName = "WECHAT_GROUP",
            channelId = "message_channel_1751631527047",
            title = "甜品团",
            bodyPreview = "明天开团",
            outcome = "LeadCreated",
            cleaned = false,
            leadId = "lead-1",
        )

        val logs = repository.observeLogs().first()
        assertThat(logs).hasSize(1)
        with(logs.first()) {
            assertThat(sourceName).isEqualTo("WECHAT_GROUP")
            assertThat(channelId).isEqualTo("message_channel_1751631527047")
            assertThat(title).isEqualTo("甜品团")
            assertThat(outcome).isEqualTo("LeadCreated")
            assertThat(cleaned).isFalse()
            assertThat(leadId).isEqualTo("lead-1")
        }
    }

    @Test
    fun record_persistsHitKeywordAndOrigin() = runTest {
        repository.record(
            sourceName = "WECHAT_GROUP",
            channelId = null,
            title = "甜品团",
            bodyPreview = "参团接龙",
            outcome = "LeadCreated",
            cleaned = false,
            hitKeyword = "接龙",
            hitOrigin = "GLOBAL",
        )

        val logs = repository.observeLogs().first()
        assertThat(logs).hasSize(1)
        with(logs.first()) {
            assertThat(hitKeyword).isEqualTo("接龙")
            assertThat(hitOrigin).isEqualTo("GLOBAL")
        }
    }

    @Test
    fun prunesRecordsOlderThanSevenDays_keepsRecent() = runTest {
        repository.record("WECHAT_GROUP", null, "旧群", "旧消息", "Ignored", cleaned = false)

        clock.advanceByMillis(8 * dayMillis)
        repository.record("WEIDIAN", null, "新商家", "新消息", "LeadCreated", cleaned = false)

        repository.pruneExpired()
        val logs = repository.observeLogs().first()
        assertThat(logs).hasSize(1)
        assertThat(logs.first().title).isEqualTo("新商家")
    }

    @Test
    fun recordsWithinSevenDaysAreKept() = runTest {
        repository.record("WECHAT_GROUP", null, "一周内", "消息", "Ignored", cleaned = false)

        clock.advanceByMillis(6 * dayMillis + 23 * 60 * 60_000L)
        repository.pruneExpired()

        assertThat(repository.observeLogs().first()).hasSize(1)
    }

    @Test
    fun clearAll_removesEveryLog() = runTest {
        repeat(3) {
            repository.record("WECHAT_GROUP", null, "群$it", "消息", "Ignored", cleaned = false)
        }
        assertThat(repository.observeLogs().first()).hasSize(3)

        repository.clearAll()

        assertThat(repository.observeLogs().first()).isEmpty()
    }

    @Test
    fun legacyRejectedRows_areNotSurfacedAndCanBePurged() = runTest {
        repository.record(
            sourceName = "WECHAT_GROUP",
            channelId = "message_channel_1",
            title = "旧群",
            bodyPreview = "私聊正文",
            outcome = "Rejected",
            cleaned = false,
            rejectReason = "NOT_WHITELISTED",
        )
        repository.record("WECHAT_GROUP", null, "甜品团", "明天开团", "LeadCreated", cleaned = false)

        val logs = repository.observeLogs().first()

        assertThat(logs).hasSize(1)
        assertThat(logs.first().outcome).isEqualTo("LeadCreated")

        repository.purgeLegacyRejections()

        assertThat(database.captureAuditLogDao().getAll().map { it.outcome })
            .containsExactly("LeadCreated")
    }
}
