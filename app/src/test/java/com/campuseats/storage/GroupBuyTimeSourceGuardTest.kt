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
class GroupBuyTimeSourceGuardTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var repository: GroupBuyRepository

    private val now: Long get() = clock.nowEpochMillis()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        repository = GroupBuyRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun createMerchant(): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = "甜品商家A",
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
            stance = MerchantStance.TO_EXPLORE,
            channels = listOf(
                ChannelEntryDraft(
                    platform = ChannelPlatform.WECHAT_GROUP,
                    label = "群接龙",
                    rawTarget = "campus-eats://group/甜品商家A",
                    isPreferred = true,
                ),
            ),
        ),
    )

    @Test
    fun manualLockedActivity_isNotOverwrittenByAiReRecognition() = runTest {
        val merchant = createMerchant()
        // 人工表面保存（autoCaptured=false）→ manuallyEdited=true，这才是锁定信号；
        // 缺省 / 旧数据默认 MANUAL 不代表人工手改。
        val manual = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 10 * 60_000L,
                pickupAtEpochMillis = now + 40 * 60_000L,
                summary = "双拼 13.8 元",
                pickupPointRaw = "七饭天台",
                timeSource = TimeSource.MANUAL,
                autoCaptured = false,
            ),
        )
        assertThat(manual.manuallyEdited).isTrue()
        assertThat(manual.timeSource).isEqualTo(TimeSource.MANUAL)

        // 模拟 AI 再次识别：给出另一组时刻与取餐点描述，只应作为建议候选，不得落库覆盖。
        val reRecognized = repository.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now + 2 * 3_600_000L,
                cutoffAtEpochMillis = now + 5 * 3_600_000L,
                pickupAtEpochMillis = now + 6 * 3_600_000L,
                summary = "AI 重新识别的摘要",
                pickupPointRaw = "三饭自提点",
                timeSource = TimeSource.AI,
                autoCaptured = true,
            ),
        )

        assertThat(reRecognized?.id).isEqualTo(manual.id)
        val stored = requireNotNull(repository.getActivity(manual.id))
        // 人工时刻与人工来源均未被改写。
        assertThat(stored.openAtEpochMillis).isEqualTo(manual.openAtEpochMillis)
        assertThat(stored.cutoffAtEpochMillis).isEqualTo(manual.cutoffAtEpochMillis)
        assertThat(stored.pickupAtEpochMillis).isEqualTo(manual.pickupAtEpochMillis)
        assertThat(stored.timeSource).isEqualTo(TimeSource.MANUAL)
        // 人工保留的取餐点原文未被新识别覆盖。
        assertThat(stored.pickupPointRaw).isEqualTo("七饭天台")
        // 重新识别没有另建活动，候选只停留在建议层。
        assertThat(repository.observeActivities().first()).hasSize(1)
    }

    @Test
    fun manualLockedActivity_isNotOverwrittenByLocalRuleReRecognition() = runTest {
        val merchant = createMerchant()
        val manual = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                cutoffAtEpochMillis = now + 10 * 60_000L,
                summary = "手改团",
                timeSource = TimeSource.MANUAL,
                autoCaptured = false,
            ),
        )
        assertThat(manual.manuallyEdited).isTrue()

        val reRecognized = repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                cutoffAtEpochMillis = now + 90 * 60_000L,
                summary = "规则再次识别",
                timeSource = TimeSource.LOCAL_RULE,
                autoCaptured = true,
            ),
        )

        assertThat(reRecognized?.id).isEqualTo(manual.id)
        val stored = requireNotNull(repository.getActivity(manual.id))
        assertThat(stored.cutoffAtEpochMillis).isEqualTo(manual.cutoffAtEpochMillis)
        assertThat(stored.timeSource).isEqualTo(TimeSource.MANUAL)
    }

    @Test
    fun newAutoCapturedActivity_recordsInferredTimeSourceAndRawText() = runTest {
        val merchant = createMerchant()

        val activity = repository.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                cutoffAtEpochMillis = now + 30 * 60_000L,
                pickupAtEpochMillis = now + 60 * 60_000L,
                summary = "规则识别团",
                pickupPointRaw = "三饭",
                timeSource = TimeSource.LOCAL_RULE,
                autoCaptured = true,
            ),
        )

        requireNotNull(activity)
        assertThat(activity.timeSource).isEqualTo(TimeSource.LOCAL_RULE)
        assertThat(activity.pickupPointRaw).isEqualTo("三饭")
    }
}
