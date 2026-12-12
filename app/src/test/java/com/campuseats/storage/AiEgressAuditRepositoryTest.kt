package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.AiModule
import com.campuseats.parser.TokenUsage
import com.campuseats.storage.db.AiEgressOutcome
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
class AiEgressAuditRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var repository: AiEgressAuditRepository

    private val dayMillis = 24 * 60 * 60_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        repository = AiEgressAuditRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun record_persistsModuleSourceRedactedSummaryOutcomeAndUsage() = runTest {
        repository.record(
            module = AiModule.PURCHASE_ADVICE,
            sourceLabel = "采购建议手动触发",
            redacted = true,
            summary = "坚果铺｜每日坚果",
            outcome = AiEgressOutcome.SUCCESS,
            modelResult = "RECOMMEND",
            usage = TokenUsage(promptTokens = 12, completionTokens = 8, totalTokens = 20),
        )

        val logs = repository.observeLogs().first()
        assertThat(logs).hasSize(1)
        with(logs.first()) {
            assertThat(module).isEqualTo(AiModule.PURCHASE_ADVICE)
            assertThat(sourceLabel).isEqualTo("采购建议手动触发")
            assertThat(redacted).isTrue()
            assertThat(summary).isEqualTo("坚果铺｜每日坚果")
            assertThat(outcome).isEqualTo(AiEgressOutcome.SUCCESS)
            assertThat(modelResult).isEqualTo("RECOMMEND")
            assertThat(usage).isEqualTo(TokenUsage(12, 8, 20))
        }
    }

    @Test
    fun pruneExpired_keepsRecentAndDropsOlderThanSevenDays() = runTest {
        repository.record(
            module = AiModule.DAILY_RECOMMENDATION,
            sourceLabel = null,
            redacted = false,
            summary = "旧调用",
            outcome = AiEgressOutcome.FAILURE,
            modelResult = "网络不可用",
            usage = TokenUsage.ZERO,
        )

        clock.advanceByMillis(8 * dayMillis)
        repository.record(
            module = AiModule.VISION,
            sourceLabel = "订单截图",
            redacted = true,
            summary = "[图片：订单截图]",
            outcome = AiEgressOutcome.SUCCESS,
            modelResult = null,
            usage = TokenUsage(3, 5, 8),
        )

        repository.pruneExpired()
        val logs = repository.observeLogs().first()
        assertThat(logs).hasSize(1)
        assertThat(logs.first().module).isEqualTo(AiModule.VISION)
    }

    @Test
    fun recordsWithinSevenDaysAreKept() = runTest {
        repository.record(
            module = AiModule.MANUAL_TEXT,
            sourceLabel = null,
            redacted = true,
            summary = "一周内",
            outcome = AiEgressOutcome.SUCCESS,
            modelResult = null,
            usage = TokenUsage.ZERO,
        )

        clock.advanceByMillis(6 * dayMillis + 23 * 60 * 60_000L)
        repository.pruneExpired()

        assertThat(repository.observeLogs().first()).hasSize(1)
    }

    @Test
    fun record_triggersPruneOfOldRowsOnNewEgress() = runTest {
        repository.record(
            module = AiModule.NOTIFY_HOSTED,
            sourceLabel = "微信群A",
            redacted = true,
            summary = "旧托管调用",
            outcome = AiEgressOutcome.SUCCESS,
            modelResult = null,
            usage = TokenUsage.ZERO,
        )

        clock.advanceByMillis(8 * dayMillis)
        repository.record(
            module = AiModule.NOTIFY_HOSTED,
            sourceLabel = "微信群A",
            redacted = false,
            summary = "新托管调用",
            outcome = AiEgressOutcome.SUCCESS,
            modelResult = null,
            usage = TokenUsage.ZERO,
        )

        val logs = repository.observeLogs().first()
        assertThat(logs).hasSize(1)
        assertThat(logs.first().summary).isEqualTo("新托管调用")
    }

    @Test
    fun clearAll_removesEveryLog() = runTest {
        repeat(3) {
            repository.record(
                module = AiModule.MANUAL_TEXT,
                sourceLabel = null,
                redacted = true,
                summary = "调用 $it",
                outcome = AiEgressOutcome.SUCCESS,
                modelResult = null,
                usage = TokenUsage.ZERO,
            )
        }
        assertThat(repository.observeLogs().first()).hasSize(3)

        repository.clearAll()

        assertThat(repository.observeLogs().first()).isEmpty()
    }
}
