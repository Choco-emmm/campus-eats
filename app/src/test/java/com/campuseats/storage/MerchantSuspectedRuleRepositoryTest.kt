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
class MerchantSuspectedRuleRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var repository: MerchantSuspectedRuleRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        repository = MerchantSuspectedRuleRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun seedMerchant(): String =
        merchants.createQuickMerchant("家常小馆", SupplyMode.DELIVERY).merchant.id

    @Test
    fun mergeCandidates_insertsActiveRulesAndDeduplicatesNormalizedText() = runTest {
        val merchantId = seedMerchant()

        val first = repository.mergeCandidates(
            merchantId,
            listOf(
                SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "每天中午 12 点开团"),
                SuspectedRuleCandidate(SuspectedRuleCategory.WEEKDAY, "周三不出摊"),
            ),
        )
        assertThat(first).hasSize(2)

        // 去空白 / 忽略大小写后同一条不重复入列，只刷新水位线。
        val second = repository.mergeCandidates(
            merchantId,
            listOf(
                SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, " 每天中午 12 点开团 "),
            ),
        )
        assertThat(second).hasSize(2)
        assertThat(second.map { it.category to it.text }).containsExactly(
            SuspectedRuleCategory.OPEN_CUTOFF_PACE to "每天中午 12 点开团",
            SuspectedRuleCategory.WEEKDAY to "周三不出摊",
        )
    }

    @Test
    fun ignore_blocksRevivalOfSameTextAcrossSubsequentMerges() = runTest {
        val merchantId = seedMerchant()
        val seeded = repository.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.COMMAND_NOISE, "口令含「今天的团」")),
        )
        val rule = seeded.single()

        repository.ignore(merchantId, rule.id)

        // 同文本再次进入提炼候选：硬拦截，不得复活为 ACTIVE。
        val merged = repository.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.COMMAND_NOISE, "口令含「今天的团」")),
        )
        assertThat(merged).isEmpty()

        val stored = repository.get(merchantId, rule.id)
        requireNotNull(stored)
        assertThat(stored.status).isEqualTo(SuspectedRuleStatus.IGNORED)
        assertThat(repository.isIgnored(merchantId, " 口令含「今天的团」 ")).isTrue()
    }

    @Test
    fun observeActive_excludesIgnoredRules() = runTest {
        val merchantId = seedMerchant()
        val seeded = repository.mergeCandidates(
            merchantId,
            listOf(
                SuspectedRuleCandidate(SuspectedRuleCategory.PICKUP_POINT, "三饭天台"),
                SuspectedRuleCandidate(SuspectedRuleCategory.WEEKDAY, "周五休摊"),
            ),
        )
        repository.ignore(merchantId, seeded.first().id)

        val active = repository.observeActive(merchantId).first()
        assertThat(active).hasSize(1)
        assertThat(active.single().category).isEqualTo(SuspectedRuleCategory.WEEKDAY)
    }

    @Test
    fun remove_promotedRule_leavesNoSuspectedRow() = runTest {
        val merchantId = seedMerchant()
        val seeded = repository.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "傍晚 6 点开团")),
        )
        repository.remove(merchantId, seeded.single().id)

        assertThat(repository.listActive(merchantId)).isEmpty()
        assertThat(repository.listAll(merchantId)).isEmpty()
    }

    @Test
    fun clearActive_deletesOnlyActiveRulesAndKeepsIgnoredSuppressed() = runTest {
        val merchantId = seedMerchant()
        val seeded = repository.mergeCandidates(
            merchantId,
            listOf(
                SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "傍晚 6 点开团"),
                SuspectedRuleCandidate(SuspectedRuleCategory.WEEKDAY, "周三不出摊"),
            ),
        )
        repository.ignore(merchantId, seeded.first().id)

        repository.clearActive(merchantId)

        assertThat(repository.listActive(merchantId)).isEmpty()
        val ignored = requireNotNull(repository.get(merchantId, seeded.first().id))
        assertThat(ignored.status).isEqualTo(SuspectedRuleStatus.IGNORED)
        assertThat(repository.isIgnored(merchantId, "傍晚 6 点开团")).isTrue()
    }

    @Test
    fun mergeCandidates_capsActiveAtFiveAndTrimsOldest() = runTest {
        val merchantId = seedMerchant()
        val firstBatch = repository.mergeCandidates(
            merchantId,
            listOf(
                SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "规律一"),
                SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "规律二"),
                SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "规律三"),
            ),
        )
        assertThat(firstBatch).hasSize(3)

        val secondBatch = repository.mergeCandidates(
            merchantId,
            listOf(
                SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "规律四"),
                SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "规律五"),
                SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "规律六"),
            ),
        )

        assertThat(secondBatch).hasSize(5)
        assertThat(secondBatch.map { it.text }).containsExactly(
            "规律二", "规律三", "规律四", "规律五", "规律六",
        )
        assertThat(repository.listActive(merchantId).map { it.text }).doesNotContain("规律一")
    }

    @Test
    fun mergeCandidates_dedupesExistingActiveRuleWithoutDuplicating() = runTest {
        val merchantId = seedMerchant()
        repository.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.PICKUP_POINT, "三饭天台")),
        )

        val merged = repository.mergeCandidates(
            merchantId,
            listOf(
                SuspectedRuleCandidate(SuspectedRuleCategory.PICKUP_POINT, " 三饭天台 "),
                SuspectedRuleCandidate(SuspectedRuleCategory.WEEKDAY, "周五休摊"),
            ),
        )

        assertThat(merged.map { it.text }).containsExactly("三饭天台", "周五休摊")
    }
}
