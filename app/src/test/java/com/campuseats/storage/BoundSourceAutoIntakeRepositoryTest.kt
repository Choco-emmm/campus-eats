package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.capture.AutoCaptureSuppressionPort
import com.campuseats.parser.WatchSourceType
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
class BoundSourceAutoIntakeRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var repository: GroupBuyRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var suppression: FakeSuppressionPort

    private val now: Long get() = clock.nowEpochMillis()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L) // 2025-10-09 14:13 CST
        merchants = MerchantRepository(database, clock)
        watchSources = WatchSourceRepository(database, clock)
        suppression = FakeSuppressionPort()
        repository = GroupBuyRepository(database, clock, suppressionPort = suppression)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun createMerchant(name: String): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = SupplyMode.ONLINE_BAKERY,
            stance = MerchantStance.TO_EXPLORE,
            channels = emptyList(),
        )
    )

    @Test
    fun estimatedCutoffThenPrecise_updatesSameActivity_andClearsEstimateFlag() = runTest {
        val merchant = createMerchant("线上吐司")

        repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                cutoffIsEstimated = true,
                summary = "首轮估算截单",
                autoCaptured = true,
            )
        )
        val first = repository.observeActivities().first().single()

        val preciseCutoff = now + 30 * 60_000L
        repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                cutoffAtEpochMillis = preciseCutoff,
                cutoffIsEstimated = false,
                summary = "后续明确截单",
                autoCaptured = true,
            )
        )

        val activities = repository.observeActivities().first()
        assertThat(activities).hasSize(1)
        val merged = activities.single()
        assertThat(merged.id).isEqualTo(first.id)
        assertThat(merged.cutoffAtEpochMillis).isEqualTo(preciseCutoff)
        assertThat(merged.cutoffIsEstimated).isFalse()
    }

    @Test
    fun sameSessionFromTwoGroups_mergesIntoSingleActivity() = runTest {
        val merchant = createMerchant("线上吐司")

        repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "A 群接龙",
                autoCaptured = true,
            )
        )
        repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "B 群接龙",
                autoCaptured = true,
            )
        )

        assertThat(repository.observeActivities().first()).hasSize(1)
    }

    @Test
    fun deletedAutoActivity_suppressesOneRebuildThenAllowsAgain() = runTest {
        val merchant = createMerchant("线上吐司")
        val activity = repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "自动建出的场次",
                autoCaptured = true,
            )
        )!!

        repository.delete(activity.id)
        assertThat(suppression.suppressed).isNotEmpty()

        // 删除后的下一条同场次消息：被一次性抑制，不重建活动。
        val blocked = repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "重建消息",
                autoCaptured = true,
            )
        )
        assertThat(blocked).isNull()
        assertThat(repository.observeActivities().first()).isEmpty()
        // 一次性：抑制标记已释放。
        assertThat(suppression.suppressed).isEmpty()

        // 再下一条消息不再被抑制，正常成场。
        val rebuilt = repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "再次消息",
                autoCaptured = true,
            )
        )
        assertThat(rebuilt).isNotNull()
        assertThat(repository.observeActivities().first()).hasSize(1)
    }

    @Test
    fun manualActivityDeletion_doesNotRecordSuppression() = runTest {
        val merchant = createMerchant("线上吐司")
        val manual = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "人工建的场次",
                autoCaptured = false,
            )
        )

        repository.delete(manual.id)

        assertThat(suppression.suppressed).isEmpty()
    }

    @Test
    fun differentDaySameMerchant_doesNotMergeAcrossDays() = runTest {
        val merchant = createMerchant("线上吐司")
        val today = clock.today().toEpochDay()

        repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                mealDateEpochDay = today,
                summary = "今天的团",
                autoCaptured = true,
            )
        )
        repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                mealDateEpochDay = today + 1,
                summary = "明天的团",
                autoCaptured = true,
            )
        )

        assertThat(repository.observeActivities().first()).hasSize(2)
    }

    @Test
    fun renamedGroup_oldNameSuggestsCandidate_newRowResolvesBound() = runTest {
        val merchant = createMerchant("线上吐司")
        watchSources.save(merchant.merchant.id, "吐司老群", WatchSourceType.GROUP_CHAT)

        // 旧名已不精确命中；只读建议仍给出相似已绑来源候选。
        assertThat(watchSources.resolveBound("吐司老群已解散")).isInstanceOf(BoundSourceMatch.Unbound::class.java)
        val candidates = watchSources.suggestSimilar("吐司老群已解散")
        assertThat(candidates).hasSize(1)
        assertThat(candidates.single().merchantId).isEqualTo(merchant.merchant.id)

        // 显式确认后新增一行（同商家、新群名），新名精确命中即 Bound。
        watchSources.save(merchant.merchant.id, "吐司新群", WatchSourceType.GROUP_CHAT)
        val resolved = watchSources.resolveBound("吐司新群")
        assertThat(resolved).isInstanceOf(BoundSourceMatch.Bound::class.java)
        assertThat((resolved as BoundSourceMatch.Bound).source.merchantId).isEqualTo(merchant.merchant.id)
    }

    private class FakeSuppressionPort : AutoCaptureSuppressionPort {
        val suppressed = mutableSetOf<String>()

        override suspend fun suppressSession(sessionKey: String) {
            suppressed += sessionKey
        }

        override suspend fun consumeSuppression(sessionKey: String): Boolean {
            return suppressed.remove(sessionKey)
        }
    }
}
