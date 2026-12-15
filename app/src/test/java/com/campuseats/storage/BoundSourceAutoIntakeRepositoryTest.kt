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

    private suspend fun createMerchant(name: String, mode: SupplyMode = SupplyMode.ONLINE_BAKERY): MerchantProfile =
        merchants.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = mode,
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
    fun onlineCrossDayOpenActivity_mergesIntoContinuation() = runTest {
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
        // 跨天续报：活动仍在进行中（未过截单），并入同一场，不重复建单。
        repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                mealDateEpochDay = today + 1,
                summary = "明天的团",
                autoCaptured = true,
            )
        )

        assertThat(repository.observeActivities().first()).hasSize(1)
    }

    @Test
    fun onlinePastCutoffActivity_doesNotMergeCrossDay() = runTest {
        val merchant = createMerchant("线上吐司")
        val today = clock.today().toEpochDay()

        repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                mealDateEpochDay = today,
                cutoffAtEpochMillis = now - 60 * 60_000L,
                summary = "已截单的团",
                autoCaptured = true,
            )
        )
        // 上一场已过截单，不算进行中：跨天新单独立成场。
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

    @Test
    fun deliveryMerchant_newActivityRejectedAtEntryLayer() = runTest {
        val merchant = createMerchant("常驻外卖店", SupplyMode.DELIVERY)

        // 入口层（手动开团 / 线索转化）拒绝；仓储只做持久化，不在这里拦。
        val entryRejected = runCatching {
            merchant.merchant.supplyMode.requireGroupBuyActivityEntry()
        }
        assertThat(entryRejected.isFailure).isTrue()
        assertThat(repository.observeActivities().first()).isEmpty()

        // 仓储本身保持宽松：程序化补建（日程建议 / 订单直录）不被形态策略打断。
        val created = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "程序化补建",
            )
        )
        assertThat(repository.observeActivities().first().map { it.id }).contains(created.id)
    }

    @Test
    fun retailBrandMerchant_newActivityRejectedAtEntryLayer() = runTest {
        val merchant = createMerchant("零售品牌店", SupplyMode.RETAIL_BRAND)

        val entryRejected = runCatching {
            merchant.merchant.supplyMode.requireGroupBuyActivityEntry()
        }
        assertThat(entryRejected.isFailure).isTrue()
        assertThat(repository.observeActivities().first()).isEmpty()

        // 仓储宽松：自动捕获层即便走到仓储也写得进去，是否成场由采集侧 `supportsActivity()` 判定。
        val created = repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "采集侧已判形态后仍落到仓储",
                autoCaptured = true,
            )
        )
        assertThat(created).isNotNull()
        assertThat(repository.observeActivities().first()).isNotEmpty()
    }

    @Test
    fun legacyActivityOfUnsupportedMode_stillReadableAndEditable() = runTest {
        val merchant = createMerchant("常驻外卖店", SupplyMode.DELIVERY)
        val now = clock.nowEpochMillis()
        database.groupBuyActivityDao().insertActivity(
            com.campuseats.storage.db.GroupBuyActivityEntity(
                id = "legacy-1",
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                channelEntryId = null,
                openAtEpochMillis = now,
                cutoffAtEpochMillis = null,
                cutoffIsEstimated = false,
                pickupAtEpochMillis = null,
                summary = "历史遗留场次",
                isClosed = false,
                disposition = GroupBuyDisposition.PENDING,
                manuallyEdited = false,
                openLeadMinutesOverride = null,
                cutoffLeadMinutesOverride = null,
                calendarEventId = null,
                timeSource = TimeSource.MANUAL,
                mealDateEpochDay = null,
                mealSlot = null,
                bookingKey = null,
                bookingState = BookingState.ACCEPTING,
                followed = false,
                reminderAtEpochMillis = null,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )
        )

        val loaded = repository.observeActivities().first().single()
        assertThat(loaded.summary).isEqualTo("历史遗留场次")

        // 既有场次仍可编辑：走带 id 的更新路径，不被新建拦截。
        val edited = repository.upsert(
            GroupBuyActivityDraft(
                id = loaded.id,
                merchantId = merchant.merchant.id,
                summary = "历史场次已更新",
            )
        )
        assertThat(edited.summary).isEqualTo("历史场次已更新")
    }

    @Test
    fun sameSlotTwoBookings_onlySplitWhenBookingKeyDiffers() = runTest {
        val merchant = createMerchant("二饭团", SupplyMode.CAMPUS_GROUP_MEAL)
        val today = clock.today().toEpochDay()

        fun draft(bookingKey: String?, summary: String) = GroupBuyActivityDraft(
            merchantId = merchant.merchant.id,
            mealDateEpochDay = today,
            mealSlot = CampusMealSlot.LUNCH,
            bookingKey = bookingKey,
            summary = summary,
            autoCaptured = true,
        )

        repository.upsertWatchCaptured(draft("group-a", "接龙A"))
        repository.upsertWatchCaptured(draft("group-b", "接龙B"))
        val initial = repository.observeActivities().first()
        assertThat(initial).hasSize(2)
        val idA = initial.first { it.bookingKey == "group-a" }.id
        val idB = initial.first { it.bookingKey == "group-b" }.id

        // 携带同一 bookingKey 的补说明并入 A；键不同的 B 保持独立成场。
        repository.upsertWatchCaptured(draft("group-a", "接龙A 补说明"))
        val afterKeyed = repository.observeActivities().first()
        assertThat(afterKeyed).hasSize(2)
        assertThat(afterKeyed.single { it.bookingKey == "group-a" }.id).isEqualTo(idA)
        assertThat(afterKeyed.single { it.bookingKey == "group-b" }.id).isEqualTo(idB)

        // 无 bookingKey 的消息按同日同餐段并入既有同场，不新建第三场。
        repository.upsertWatchCaptured(draft(null, "无键补充"))
        assertThat(repository.observeActivities().first()).hasSize(2)
    }

    // AC4：线上团购同日两条明确不同团链接 → 分别成场；仅同日不足以证明是同一团。
    @Test
    fun onlineBakery_distinctBookingKeysSameDay_staySeparate() = runTest {
        val merchant = createMerchant("线上吐司", SupplyMode.ONLINE_BAKERY)
        val today = clock.today().toEpochDay()

        repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                mealDateEpochDay = today,
                bookingKey = "MINI_PROGRAM:#小程序://群接龙/tokena",
                summary = "独立团 A",
                autoCaptured = true,
            )
        )
        repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                mealDateEpochDay = today,
                bookingKey = "MINI_PROGRAM:#小程序://群接龙/tokenb",
                summary = "独立团 B",
                autoCaptured = true,
            )
        )

        val activities = repository.observeActivities().first()
        assertThat(activities).hasSize(2)
        assertThat(activities.map { it.bookingKey }.toSet()).containsExactly(
            "MINI_PROGRAM:#小程序://群接龙/tokena",
            "MINI_PROGRAM:#小程序://群接龙/tokenb",
        )
    }

    // AC4：线上团购同一条团链接重复发布 → 归并到同一场，不重复建团。
    @Test
    fun onlineBakery_sameBookingKeyRepeatedPublish_mergesIntoOne() = runTest {
        val merchant = createMerchant("线上吐司", SupplyMode.ONLINE_BAKERY)
        val today = clock.today().toEpochDay()

        val base = GroupBuyActivityDraft(
            merchantId = merchant.merchant.id,
            mealDateEpochDay = today,
            bookingKey = "MINI_PROGRAM:#小程序://群接龙/demotoken",
            summary = "重复发布",
            autoCaptured = true,
        )
        repository.upsertWatchCaptured(base)
        repository.upsertWatchCaptured(base.copy(summary = "重复发布补说明"))

        val activities = repository.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.single().bookingKey)
            .isEqualTo("MINI_PROGRAM:#小程序://群接龙/demotoken")
    }

    // AC3：草稿带明确预订标识时不静默归并到标识缺失的旧活动；身份不清的旧场保留待人工核实。
    @Test
    fun keyedDraft_doesNotClaimLegacyKeylessActivity() = runTest {
        val merchant = createMerchant("二饭团", SupplyMode.CAMPUS_GROUP_MEAL)
        val today = clock.today().toEpochDay()

        val legacy = repository.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                mealDateEpochDay = today,
                mealSlot = CampusMealSlot.LUNCH,
                bookingKey = null,
                summary = "旧活动，无预订标识",
                autoCaptured = true,
            )
        )!!

        repository.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                mealDateEpochDay = today,
                mealSlot = CampusMealSlot.LUNCH,
                bookingKey = "MINI_PROGRAM:#小程序://群接龙/tokenx",
                summary = "带标识的新接龙",
                autoCaptured = true,
            )
        )

        val activities = repository.observeActivities().first()
        assertThat(activities).hasSize(2)
        val keptLegacy = activities.single { it.id == legacy.id }
        val newActivity = activities.single { it.id != legacy.id }
        assertThat(keptLegacy.bookingKey).isNull()
        assertThat(keptLegacy.summary).isEqualTo("旧活动，无预订标识")
        assertThat(newActivity.bookingKey).isEqualTo("MINI_PROGRAM:#小程序://群接龙/tokenx")
    }

    @Test
    fun closedJoinedOnlineGroupBuy_doesNotSwallowNewOnlineActivity() = runTest {
        val merchant = createMerchant("大橘馒头", SupplyMode.ONLINE_BAKERY)
        val oldActivity = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                openAtEpochMillis = clock.nowEpochMillis(),
                summary = "上期开售",
                disposition = GroupBuyDisposition.JOINED,
                isClosed = true,
            ),
        )
        // 推进 6 天模拟下一期开团（大橘馒头 12-09 旧团 → 12-15 新团）。
        clock.advanceByMillis(6L * 24 * 60 * 60 * 1000)

        val newActivity = repository.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                openAtEpochMillis = clock.nowEpochMillis(),
                summary = "新一期小程序开售咯",
                autoCaptured = true,
            ),
        )

        assertThat(newActivity).isNotNull()
        assertThat(newActivity!!.id).isNotEqualTo(oldActivity.id)
        assertThat(repository.observeActivities().first()).hasSize(2)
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
