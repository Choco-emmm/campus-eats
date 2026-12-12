package com.campuseats.core

import com.campuseats.parser.TokenUsage
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class UsageThresholdReminderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val clock = FakeClock(1_760_000_000_000L) // 2025-10-09（上海时区）

    private fun build(): Pair<UsageThresholdReminder, CoroutineScope> {
        val scope = TestScope(UnconfinedTestDispatcher())
        val dataStore = TestFixtures.newTestDataStore(
            directory = tempFolder.newFolder("usage_threshold_prefs"),
            scope = scope,
        )
        val repository = UserPreferencesRepository(dataStore, clock)
        return UsageThresholdReminder(repository, clock) to scope
    }

    private val pricing = UsagePricing("2", "8")
    private val heavyUsage = TokenUsage(1_000_000, 500_000, 1_500_000) // 约 6.00 元

    @Test
    fun evaluate_overThreshold_firstTimeReminds_thenSuppressedForSameThresholdAndPeriod() = runTest {
        val (reminder, scope) = build()
        val threshold = UsageThresholdConfig(UsageThresholdType.MONTHLY_AMOUNT, "5")

        val first = reminder.evaluate(heavyUsage, pricing, threshold)
        val second = reminder.evaluate(heavyUsage, pricing, threshold)

        assertThat(first).isTrue()
        assertThat(second).isFalse()
        scope.cancel()
    }

    @Test
    fun evaluate_thresholdChanged_remindsAgainOnce() = runTest {
        val (reminder, scope) = build()

        reminder.evaluate(heavyUsage, pricing, UsageThresholdConfig(UsageThresholdType.MONTHLY_AMOUNT, "5"))
        val afterChange = reminder.evaluate(
            heavyUsage, pricing, UsageThresholdConfig(UsageThresholdType.MONTHLY_AMOUNT, "3"),
        )
        val suppressedAgain = reminder.evaluate(
            heavyUsage, pricing, UsageThresholdConfig(UsageThresholdType.MONTHLY_AMOUNT, "3"),
        )

        assertThat(afterChange).isTrue()
        assertThat(suppressedAgain).isFalse()
        scope.cancel()
    }

    @Test
    fun evaluate_newMonth_remindsAgainForSameThreshold() = runTest {
        val (reminder, scope) = build()
        val threshold = UsageThresholdConfig(UsageThresholdType.MONTHLY_TOKENS, "10000")

        reminder.evaluate(heavyUsage, pricing, threshold)
        clock.advanceByMillis(31L * 24 * 60 * 60_000)

        val inNewMonth = reminder.evaluate(heavyUsage, pricing, threshold)
        val suppressedAgain = reminder.evaluate(heavyUsage, pricing, threshold)

        assertThat(inNewMonth).isTrue()
        assertThat(suppressedAgain).isFalse()
        scope.cancel()
    }

    @Test
    fun evaluate_belowThreshold_doesNotRemind() = runTest {
        val (reminder, scope) = build()
        val lightUsage = TokenUsage(100, 50, 150)

        val result = reminder.evaluate(
            lightUsage, pricing, UsageThresholdConfig(UsageThresholdType.MONTHLY_TOKENS, "10000"),
        )

        assertThat(result).isFalse()
        scope.cancel()
    }
}
