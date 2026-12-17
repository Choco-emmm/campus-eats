package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var repository: GroupBuyRepository
    private lateinit var pickupPoints: PickupPointRepository

    private val now: Long get() = clock.nowEpochMillis()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L) // 2025-10-09 14:13 CST
        merchants = MerchantRepository(database, clock)
        repository = GroupBuyRepository(database, clock)
        pickupPoints = PickupPointRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun newActivity_defaultsModeFromMerchantSupplyAndKeepsExplicitMode() = runTest {
        val campus = createMerchant("校园小馆", SupplyMode.CAMPUS_GROUP_MEAL)
        val online = createMerchant("线上吐司", SupplyMode.ONLINE_BAKERY)

        val campusActivity = repository.upsert(
            GroupBuyActivityDraft(merchantId = campus.merchant.id)
        )
        val onlineActivity = repository.upsert(
            GroupBuyActivityDraft(merchantId = online.merchant.id)
        )
        assertThat(campusActivity.activityMode).isEqualTo(GroupBuyActivityMode.CAMPUS_GROUP_MEAL)
        assertThat(onlineActivity.activityMode).isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY)

        val overridden = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = campus.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            )
        )
        assertThat(overridden.activityMode).isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY)
    }

    @Test
    fun onlineActivity_neverPersistsSlot_andLocatesWithoutDateOrSlot() = runTest {
        val online = createMerchant("线上吐司", SupplyMode.ONLINE_BAKERY)
        val onlineActivity = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = online.merchant.id,
                openAtEpochMillis = now - 3_600_000L,
                cutoffAtEpochMillis = now + 3_600_000L,
                pickupAtEpochMillis = now + 3_900_000L,
            ),
        )
        assertThat(onlineActivity.mealSlot).isNull()
        assertThat(onlineActivity.mealDateEpochDay).isNull()

        // 线上定位不依赖用餐日 / 餐段：传入错配餐段仍能命中未结束活动。
        val matched = repository.locateOpenActivities(
            online.merchant.id,
            mealDateEpochDay = null,
            mealSlot = CampusMealSlot.DINNER,
            bookingKey = null,
        )
        assertThat(matched.map { it.id }).containsExactly(onlineActivity.id)
    }

    @Test
    fun onlineActivity_upsertClearsLegacyMealDateAndSlotOnUnchangedSave() = runTest {
        val online = createMerchant("线上吐司", SupplyMode.ONLINE_BAKERY)
        val dirtyDay = clock.today().toEpochDay() + 10L
        // 既有脏记录：旧版本误贴了用餐日与餐段，直接走 DAO 播种绕过新建路径。
        database.groupBuyActivityDao().insertActivity(
            com.campuseats.storage.db.GroupBuyActivityEntity(
                id = "legacy-online-dirty",
                merchantId = online.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                channelEntryId = null,
                openAtEpochMillis = now - 3_600_000L,
                cutoffAtEpochMillis = now + 3_600_000L,
                cutoffIsEstimated = false,
                pickupAtEpochMillis = null,
                summary = "旧记录",
                isClosed = false,
                disposition = GroupBuyDisposition.PENDING,
                manuallyEdited = true,
                openLeadMinutesOverride = null,
                cutoffLeadMinutesOverride = null,
                calendarEventId = null,
                timeSource = TimeSource.MANUAL,
                mealDateEpochDay = dirtyDay,
                mealSlot = CampusMealSlot.DINNER,
                bookingKey = null,
                bookingState = BookingState.ACCEPTING,
                followed = false,
                reminderAtEpochMillis = null,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
            ),
        )

        // 编辑器未改动直接保存：草稿不带用餐日 / 餐段，仓储必须清掉既有脏值，不能沿用。
        val saved = repository.upsert(
            GroupBuyActivityDraft(
                id = "legacy-online-dirty",
                merchantId = online.merchant.id,
                openAtEpochMillis = now - 3_600_000L,
                cutoffAtEpochMillis = now + 3_600_000L,
                summary = "旧记录",
            ),
        )
        assertThat(saved.mealDateEpochDay).isNull()
        assertThat(saved.mealSlot).isNull()

        val reloaded = repository.getActivity(saved.id)
        assertThat(reloaded?.mealDateEpochDay).isNull()
        assertThat(reloaded?.mealSlot).isNull()
    }

    @Test
    fun campusActivity_stillScopedByDateAndSlot() = runTest {
        val campus = createMerchant("校园小馆", SupplyMode.CAMPUS_GROUP_MEAL)
        val lunch = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = campus.merchant.id,
                openAtEpochMillis = now - 3_600_000L,
                cutoffAtEpochMillis = now + 3_600_000L,
                pickupAtEpochMillis = now + 3_900_000L,
                mealSlot = CampusMealSlot.LUNCH,
            ),
        )

        assertThat(repository.locateOpenActivities(campus.merchant.id, null, CampusMealSlot.LUNCH, null)
            .map { it.id }).containsExactly(lunch.id)
        assertThat(repository.locateOpenActivities(campus.merchant.id, null, CampusMealSlot.DINNER, null))
            .isEmpty()
    }

    @Test
    fun repositoryStaysPermissive_newActivityForUnsupportedSupplyModeIsPersisted() = runTest {
        // 仓库是持久化边界：形态策略在入口层（`groupBuyActivityEntry()`）。
        // 日程建议、程序化补建与既有夹具都直接走仓储，仓储不得因形态拒绝写入。
        val retail = createMerchant("坚果铺", SupplyMode.RETAIL_BRAND)

        val created = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = retail.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                summary = "零售品牌的程序化活动",
            )
        )

        assertThat(created.activityMode).isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY)
        assertThat(repository.observeActivities().first().map { it.id }).contains(created.id)
        // 入口层对同一形态仍然是拒绝的。
        assertThat(retail.merchant.supplyMode.groupBuyActivityEntry())
            .isInstanceOf(GroupBuyActivityEntry.Rejected::class.java)
    }

    @Test
    fun editingActivity_withoutMode_keepsItsOwnModeEvenIfMerchantChanges() = runTest {
        val campus = createMerchant("校园小馆", SupplyMode.CAMPUS_GROUP_MEAL)
        val online = createMerchant("线上吐司", SupplyMode.ONLINE_BAKERY)
        val created = repository.upsert(GroupBuyActivityDraft(merchantId = campus.merchant.id))

        val updated = repository.upsert(
            GroupBuyActivityDraft(
                id = created.id,
                merchantId = online.merchant.id,
                summary = "换商家改摘要",
            )
        )

        assertThat(updated.activityMode).isEqualTo(GroupBuyActivityMode.CAMPUS_GROUP_MEAL)
        assertThat(updated.summary).isEqualTo("换商家改摘要")
    }

    private suspend fun createMerchant(
        name: String,
        supplyMode: SupplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
    ): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = supplyMode,
            stance = MerchantStance.TO_EXPLORE,
            channels = listOf(
                ChannelEntryDraft(
                    platform = ChannelPlatform.WECHAT_GROUP,
                    label = "群接龙",
                    rawTarget = "campus-eats://group/$name",
                    isPreferred = true,
                )
            ),
        )
    )

    private suspend fun activity(
        merchantId: String,
        cutoffAt: Long? = now + 10 * 60_000L,
        openAt: Long? = now - 60 * 60_000L,
        isClosed: Boolean = false,
        disposition: GroupBuyDisposition = GroupBuyDisposition.PENDING,
        summary: String = "双拼 13.8 元",
    ): GroupBuyActivity = repository.upsert(
        GroupBuyActivityDraft(
            merchantId = merchantId,
            openAtEpochMillis = openAt,
            cutoffAtEpochMillis = cutoffAt,
            pickupAtEpochMillis = cutoffAt?.plus(30 * 60_000L),
            summary = summary,
            isClosed = isClosed,
            disposition = disposition,
        )
    )

    /** 既有历史场次（含不支持开团的形态）直接走 DAO 播种，绕过新建拦截。 */
    private suspend fun legacyActivity(merchantId: String, cutoffAt: Long?) {
        val nowMillis = now
        database.groupBuyActivityDao().insertActivity(
            com.campuseats.storage.db.GroupBuyActivityEntity(
                id = "legacy-$merchantId-$cutoffAt",
                merchantId = merchantId,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                channelEntryId = null,
                openAtEpochMillis = nowMillis - 3_600_000L,
                cutoffAtEpochMillis = cutoffAt,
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
                createdAtEpochMillis = nowMillis,
                updatedAtEpochMillis = nowMillis,
            )
        )
    }

    @Test
    fun upsert_persistsManualActivityAndListsByStartTime() = runTest {
        val merchant = createMerchant("甜品商家A")

        val later = activity(
            merchantId = merchant.merchant.id,
            openAt = now + 2 * 3_600_000L,
            cutoffAt = now + 5 * 3_600_000L,
        )

        // 同一商家重新建活动时 openAt 缺失，应排在最后而不是报错。
        val noStart = activity(merchantId = merchant.merchant.id, openAt = null, cutoffAt = now + 6 * 3_600_000L)

        val listed = repository.observeActivities().first()

        assertThat(listed).hasSize(2)
        assertThat(listed.first().id).isEqualTo(later.id)
        assertThat(listed.last().id).isEqualTo(noStart.id)
        assertThat(listed.first().manuallyEdited).isTrue()
        assertThat(listed.first().summary).isEqualTo("双拼 13.8 元")
        assertThat(repository.getActivity(later.id)?.pickupAtEpochMillis)
            .isEqualTo(later.cutoffAtEpochMillis!! + 30 * 60_000L)
    }

    @Test
    fun setDisposition_joinedAndSkippedAlsoStopReminders() = runTest {
        val merchant = createMerchant("甜品商家A")
        val joined = activity(merchantId = merchant.merchant.id)
        val skipped = activity(merchantId = merchant.merchant.id)
        val watching = activity(merchantId = merchant.merchant.id)

        val joinedAfter = repository.setDisposition(joined.id, GroupBuyDisposition.JOINED)
        val skippedAfter = repository.setDisposition(skipped.id, GroupBuyDisposition.SKIPPED)
        val watchingAfter = repository.setDisposition(watching.id, GroupBuyDisposition.WATCHING)

        assertThat(joinedAfter.disposition).isEqualTo(GroupBuyDisposition.JOINED)
        assertThat(joinedAfter.isClosed).isFalse()
        assertThat(joinedAfter.acceptsReminders).isFalse()
        assertThat(skippedAfter.isClosed).isTrue()
        assertThat(skippedAfter.acceptsReminders).isFalse()
        assertThat(watchingAfter.isClosed).isFalse()
        assertThat(watchingAfter.acceptsReminders).isTrue()

        // 恢复后重新允许提醒（编辑页「停接开关」用它）。
        assertThat(repository.reopen(joined.id).acceptsReminders).isTrue()
        assertThat(repository.setClosed(watching.id, true).acceptsReminders).isFalse()
    }

    @Test
    fun confirmReceipt_writesManualPickupAndClosesActivity_autoCaptureDoesNotOverwrite() = runTest {
        val online = createMerchant("线上吐司", SupplyMode.ONLINE_BAKERY)
        val cutoffPast = now - 3_600_000L
        val created = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = online.merchant.id,
                openAtEpochMillis = cutoffPast - 3_600_000L,
                cutoffAtEpochMillis = cutoffPast,
                pickupAtEpochMillis = null,
                summary = "贝果团",
                bookingState = BookingState.UNKNOWN,
            )
        )

        assertThat(ActivityStageRules.shouldShowReceiptConfirm(created, now)).isTrue()

        val confirmed = repository.confirmReceipt(created.id)

        assertThat(confirmed.isClosed).isTrue()
        assertThat(confirmed.pickupAtEpochMillis).isEqualTo(now)
        assertThat(confirmed.timeSource).isEqualTo(TimeSource.MANUAL)
        assertThat(confirmed.bookingState).isEqualTo(BookingState.CLOSED)
        assertThat(ActivityStageRules.derive(confirmed, now)).isEqualTo(ActivityStage.ENDED)
        assertThat(ActivityStageRules.shouldShowReceiptConfirm(confirmed, now)).isFalse()

        // 后续自动捕获：人工锁定的收货时刻与来源不被覆盖，也不另建活动。
        repository.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = online.merchant.id,
                openAtEpochMillis = now + 3_600_000L,
                cutoffAtEpochMillis = now + 5 * 3_600_000L,
                pickupAtEpochMillis = now + 6 * 3_600_000L,
                summary = "AI 重新识别",
                timeSource = TimeSource.AI,
                autoCaptured = true,
            )
        )
        val stored = requireNotNull(repository.getActivity(created.id))
        assertThat(stored.pickupAtEpochMillis).isEqualTo(now)
        assertThat(stored.timeSource).isEqualTo(TimeSource.MANUAL)
        assertThat(repository.observeActivities().first()).hasSize(1)
    }

    @Test
    fun confirmReceipt_unknownActivityThrows() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { repository.confirmReceipt("no-such-id") }
        }
    }

    @Test
    fun setDisposition_doesNotCascadeDeleteGroupBuyOrders() = runTest {
        val merchant = createMerchant("甜品商家A")
        val target = activity(merchantId = merchant.merchant.id)
        val orders = GroupBuyOrderRepository(database, clock)
        orders.upsert(
            GroupBuyOrderDraft(
                activityId = target.id,
                items = listOf(GroupBuyOrderItem("贝果", 1, 900)),
            )
        )
        assertThat(orders.observeOrdersForActivity(target.id).first()).hasSize(1)

        // 处置流转不得走 REPLACE 先删后插：活动下的跟团订单必须原样保留。
        repository.setDisposition(target.id, GroupBuyDisposition.JOINED)

        assertThat(orders.observeOrdersForActivity(target.id).first()).hasSize(1)
    }

    @Test
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun watchedSessionEntersAndLeavesUrgentWindowWithoutAnotherWrite() = runTest {
        val start = now
        val campus = createMerchant("校园小馆")
        val watched = activity(campus.merchant.id, start + 31 * 60_000L, disposition = GroupBuyDisposition.WATCHING)
        val timed = GroupBuyRepository(database, object : com.campuseats.core.Clock {
            override fun nowEpochMillis() = start + testScheduler.currentTime
            override fun zoneId() = clock.zoneId()
        })
        val emissions = timed.observeUrgentActivities().take(3).toList()
        assertThat(emissions.map { list -> list.map { it.id } })
            .containsExactly(emptyList<String>(), listOf(watched.id), emptyList<String>()).inOrder()
        assertThat(timed.observeBookableActivities().first()).isEmpty()
    }

    @Test
    fun urgentActivities_requireCampusGroupMealWithinWindowAndStillAccepting() = runTest {
        val campus = createMerchant("甜品商家A")
        val otherCampus = createMerchant("甜品商家B")
        val delivery = createMerchant("商家X", supplyMode = SupplyMode.DELIVERY)

        val soon = activity(merchantId = campus.merchant.id, cutoffAt = now + 12 * 60_000L)
        val boundary = activity(merchantId = otherCampus.merchant.id, cutoffAt = now + GroupBuyRepository.URGENT_WINDOW_MILLIS)
        activity(merchantId = campus.merchant.id, cutoffAt = now + GroupBuyRepository.URGENT_WINDOW_MILLIS + 1)
        activity(merchantId = campus.merchant.id, cutoffAt = now - 60_000L)
        legacyActivity(delivery.merchant.id, cutoffAt = now + 5 * 60_000L)
        activity(merchantId = campus.merchant.id, cutoffAt = now + 5 * 60_000L, isClosed = true)
        activity(
            merchantId = campus.merchant.id,
            cutoffAt = now + 5 * 60_000L,
            disposition = GroupBuyDisposition.JOINED,
        )
        activity(merchantId = campus.merchant.id, cutoffAt = null)

        val urgent = repository.observeUrgentActivities().first()

        assertThat(urgent.map { it.id }).containsExactly(soon.id, boundary.id).inOrder()
        assertThat(repository.observeUrgentActivities().first().map { it.cutoffAtEpochMillis })
            .containsExactly(now + 12 * 60_000L, now + GroupBuyRepository.URGENT_WINDOW_MILLIS)
            .inOrder()
    }

    @Test
    fun urgentList_onlyIncludesCampusModeActivities() = runTest {
        val campus = createMerchant("校园小馆", SupplyMode.CAMPUS_GROUP_MEAL)
        val online = createMerchant("线上吐司", SupplyMode.ONLINE_BAKERY)
        val campusSoon = activity(merchantId = campus.merchant.id, cutoffAt = now + 5 * 60_000L)
        // 线上团购即便 5 分钟内截单，也不能进首页校园团餐紧急条。
        val onlineSoon = activity(merchantId = online.merchant.id, cutoffAt = now + 5 * 60_000L)

        val urgent = repository.observeUrgentActivities().first()

        assertThat(urgent.map { it.id }).containsExactly(campusSoon.id)
        assertThat(urgent.map { it.id }).doesNotContain(onlineSoon.id)
    }

    @Test
    fun upsert_persistsSelectedPickupPointAndAllowsUnknownNullToSave() = runTest {
        val merchant = createMerchant("甜品商家A")
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))

        val withPoint = repository.upsert(
            GroupBuyActivityDraft(merchantId = merchant.merchant.id, pickupPointId = "pp-1"),
        )
        assertThat(withPoint.pickupPointId).isEqualTo("pp-1")
        assertThat(repository.getActivity(withPoint.id)?.pickupPointId).isEqualTo("pp-1")

        // 未知取餐点（未匹配）：pickupPointId 为空也能保存成功并落库，不抛错。
        val unmatched = repository.upsert(
            GroupBuyActivityDraft(merchantId = merchant.merchant.id, pickupPointId = null),
        )
        assertThat(unmatched.pickupPointId).isNull()
        assertThat(repository.getActivity(unmatched.id)?.pickupPointId).isNull()
    }

    @Test
    fun upsert_rejectsUnknownMerchantAndMissingDraftId() = runTest {        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                repository.upsert(GroupBuyActivityDraft(merchantId = " ", cutoffAtEpochMillis = now))
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                repository.upsert(GroupBuyActivityDraft(merchantId = "not-exists", cutoffAtEpochMillis = now))
            }
        }
        assertThat(repository.observeActivities().first()).isEmpty()
    }

    @Test
    fun delete_removesActivityOnly() = runTest {
        val merchant = createMerchant("甜品商家A")
        val kept = activity(merchantId = merchant.merchant.id)
        val removed = activity(merchantId = merchant.merchant.id)

        repository.delete(removed.id)

        assertThat(repository.observeActivities().first().map { it.id }).containsExactly(kept.id)
    }

    @Test
    fun autoCapture_upgradesFuzzyCutoffWithLaterPreciseCapture() = runTest {
        val merchant = createMerchant("甜品商家A")
        // 早期模糊预告：仅有推算截单时刻，无开团 / 自取时刻，自动捕获（未人工编辑）。
        val fuzzy = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = null,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                cutoffIsEstimated = true,
                pickupAtEpochMillis = null,
                summary = "早期模糊预告",
                autoCaptured = true,
            )
        )

        val preciseOpen = now + 30 * 60_000L
        val preciseCutoff = now + 90 * 60_000L
        repository.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = preciseOpen,
                cutoffAtEpochMillis = preciseCutoff,
                cutoffIsEstimated = false,
                summary = "后续明确开团",
                autoCaptured = true,
            )
        )

        val merged = repository.getActivity(fuzzy.id)!!
        assertThat(merged.openAtEpochMillis).isEqualTo(preciseOpen)
        assertThat(merged.cutoffAtEpochMillis).isEqualTo(preciseCutoff)
        assertThat(merged.cutoffIsEstimated).isFalse()
        assertThat(merged.manuallyEdited).isFalse()
        assertThat(merged.summary).isEqualTo("早期模糊预告")
    }

    @Test
    fun autoCapture_keepsManualActivityMomentsAgainstPreciseCapture() = runTest {
        val merchant = createMerchant("甜品商家A")
        val manualOpen = now + 2 * 3_600_000L
        val manualCutoff = now + 3 * 3_600_000L
        val manual = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = manualOpen,
                cutoffAtEpochMillis = manualCutoff,
                summary = "人工调整过的活动",
                autoCaptured = false,
            )
        )

        repository.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now + 30 * 60_000L,
                cutoffAtEpochMillis = now + 90 * 60_000L,
                cutoffIsEstimated = false,
                summary = "后续精确捕获",
                autoCaptured = true,
            )
        )

        val kept = repository.getActivity(manual.id)!!
        assertThat(kept.openAtEpochMillis).isEqualTo(manualOpen)
        assertThat(kept.cutoffAtEpochMillis).isEqualTo(manualCutoff)
        assertThat(kept.summary).isEqualTo("人工调整过的活动")
    }

    @Test
    fun upsert_persistsProvidedPickupPointIdsAndOfferedSet() = runTest {
        val merchant = createMerchant("甜品商家A")
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-2", name = "南门"))

        val saved = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                pickupPointId = "pp-1",
                providedPickupPointIds = listOf("pp-2", "pp-1"),
            )
        )

        assertThat(saved.providedPickupPointIds).containsExactly("pp-2", "pp-1")
        val reloaded = repository.getActivity(saved.id)!!
        assertThat(reloaded.providedPickupPointIds).containsExactly("pp-2", "pp-1")
        assertThat(reloaded.offeredPickupPointIds).containsExactly("pp-2", "pp-1")
    }

    @Test
    fun upsert_withoutProvidedIdsKeepsExistingLinks() = runTest {
        val merchant = createMerchant("甜品商家A")
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
        val saved = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                pickupPointId = "pp-1",
                providedPickupPointIds = listOf("pp-1", "pp-2"),
            )
        )

        val kept = repository.upsert(
            GroupBuyActivityDraft(
                id = saved.id,
                merchantId = merchant.merchant.id,
                summary = "改摘要",
            )
        )

        assertThat(kept.providedPickupPointIds).containsExactly("pp-1", "pp-2")
    }

    @Test
    fun autoCapture_sameSessionDifferentPickupPoints_mergesToOneActivityWithMultipleLinks() = runTest {
        val merchant = createMerchant("甜品商家A")
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-2", name = "南门"))

        val base = GroupBuyActivityDraft(
            merchantId = merchant.merchant.id,
            bookingKey = "bk-1",
            mealDateEpochDay = 20_000L,
            mealSlot = CampusMealSlot.LUNCH,
            cutoffAtEpochMillis = now + 30 * 60_000L,
            autoCaptured = true,
        )
        repository.upsertAutoCaptured(
            base.copy(pickupPointId = "pp-1", providedPickupPointIds = listOf("pp-1")),
        )
        repository.upsertAutoCaptured(
            base.copy(pickupPointId = "pp-2", providedPickupPointIds = listOf("pp-2")),
        )

        val activities = repository.observeActivities().first()
        assertThat(activities).hasSize(1)
        val activity = activities.first()
        assertThat(activity.providedPickupPointIds).containsExactly("pp-1", "pp-2")
        assertThat(activity.offeredPickupPointIds).containsExactly("pp-1", "pp-2")
    }

    @Test
    fun upsert_normalizesTags_andPersistsAcrossReload() = runTest {
        val merchant = createMerchant("标签小馆")

        val saved = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "面包甜品团",
                tags = listOf("面包", " 甜品 ", "面包", "  BREAD "),
            )
        )

        assertThat(saved.tags).containsExactly("面包", "甜品", "bread")
        val reloaded = repository.getActivity(saved.id)!!
        assertThat(reloaded.tags).containsExactly("面包", "甜品", "bread")
    }

    @Test
    fun savedActivity_tagsCanBeReusedOnAnotherActivity() = runTest {
        val merchant = createMerchant("同店两团")
        val first = repository.upsert(
            GroupBuyActivityDraft(merchantId = merchant.merchant.id, tags = listOf("面包"))
        )
        val second = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                tags = listOf("面包", "饭团"),
            )
        )

        assertThat(repository.getActivity(first.id)!!.tags).containsExactly("面包")
        assertThat(repository.getActivity(second.id)!!.tags).containsExactly("面包", "饭团")
    }

    @Test
    fun filter_combineModeAndTag_includingUntaggedLegacyActivities() = runTest {
        val campus = createMerchant("校园馆", SupplyMode.CAMPUS_GROUP_MEAL)
        val online = createMerchant("线上店", SupplyMode.ONLINE_BAKERY)
        // 商家是校园团餐，但本活动按次指定为线上团购（覆盖用例）。
        val campusMerchantOnlineActivity = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = campus.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                tags = listOf("面包"),
            )
        )
        val campusTagged = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = campus.merchant.id,
                tags = listOf("面包"),
            )
        )
        // 旧活动：没有标签，仍应在全部与对应形态下可见。
        val campusUntagged = repository.upsert(
            GroupBuyActivityDraft(merchantId = campus.merchant.id)
        )
        val onlineTagged = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = online.merchant.id,
                tags = listOf("饭团"),
            )
        )
        val onlineUntagged = repository.upsert(
            GroupBuyActivityDraft(merchantId = online.merchant.id)
        )

        data class Case(
            val mode: GroupBuyActivityMode?,
            val tag: String?,
            val expected: Set<String>,
        )
        val cases = listOf(
            Case(
                null,
                null,
                setOf(
                    campusMerchantOnlineActivity.id, campusTagged.id, campusUntagged.id,
                    onlineTagged.id, onlineUntagged.id,
                ),
            ),
            Case(GroupBuyActivityMode.CAMPUS_GROUP_MEAL, null, setOf(campusTagged.id, campusUntagged.id)),
            Case(
                GroupBuyActivityMode.ONLINE_GROUP_BUY,
                null,
                setOf(campusMerchantOnlineActivity.id, onlineTagged.id, onlineUntagged.id),
            ),
            Case(null, "面包", setOf(campusMerchantOnlineActivity.id, campusTagged.id)),
            Case(GroupBuyActivityMode.CAMPUS_GROUP_MEAL, "面包", setOf(campusTagged.id)),
            Case(GroupBuyActivityMode.ONLINE_GROUP_BUY, "饭团", setOf(onlineTagged.id)),
            Case(GroupBuyActivityMode.ONLINE_GROUP_BUY, "面包", setOf(campusMerchantOnlineActivity.id)),
            Case(GroupBuyActivityMode.CAMPUS_GROUP_MEAL, "饭团", emptySet()),
        )

        cases.forEachIndexed { index, case ->
            val filtered = repository.observeActivities(
                GroupBuyActivityFilter(mode = case.mode, tag = case.tag),
            ).first().map { it.id }.toSet()
            check(filtered == case.expected) {
                "case #$index mode=${case.mode} tag=${case.tag} expected=${case.expected} actual=$filtered"
            }
        }
    }

    @Test
    fun twoSessions_keepBookableAndClosedStateIndependent() = runTest {
        val merchant = createMerchant("甜品商家A")
        val today = java.time.LocalDate.ofInstant(
            java.time.Instant.ofEpochMilli(now),
            java.time.ZoneId.of("Asia/Shanghai"),
        ).toEpochDay()
        fun draft(summary: String, openAt: Long) = GroupBuyActivityDraft(
            merchantId = merchant.merchant.id,
            summary = summary,
            openAtEpochMillis = openAt,
            mealDateEpochDay = today,
            mealSlot = CampusMealSlot.LUNCH,
            bookingState = BookingState.ACCEPTING,
        )
        val lunch = repository.upsert(draft("午餐团", now - 60_000L))
        val dinner = repository.upsert(draft("晚餐团", now - 30_000L))

        repository.setClosed(lunch.id, true)

        val closed = repository.getActivity(lunch.id)!!
        val intact = repository.getActivity(dinner.id)!!
        assertThat(closed.isClosed).isTrue()
        assertThat(closed.bookingState).isEqualTo(BookingState.CLOSED)
        assertThat(closed.isAccepting).isFalse()
        assertThat(HomeGroupSummary.isHomeBookable(closed, now)).isFalse()

        // 另一场活动的可订状态与首页准入不受影响：两场各自维护停接。
        assertThat(intact.isClosed).isFalse()
        assertThat(intact.isAccepting).isTrue()
        assertThat(HomeGroupSummary.isHomeBookable(intact, now)).isTrue()

        repository.setClosed(lunch.id, false)
        assertThat(repository.getActivity(lunch.id)!!.isAccepting).isTrue()
        assertThat(repository.getActivity(dinner.id)!!.isAccepting).isTrue()
    }

    @Test
    fun upsert_validatesActualPickupPointAgainstProvidedPoints() = runTest {
        val merchant = createMerchant("校验商家")
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-3", name = "东门"))

        // 落在 providedPickupPointIds 范围内可保存。
        val valid = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                providedPickupPointIds = listOf("pp-1", "pp-2"),
                actualPickupPointId = "pp-2",
                pickupNote = " 少葱 ",
            ),
        )
        assertThat(valid.actualPickupPointId).isEqualTo("pp-2")
        assertThat(valid.pickupNote).isEqualTo("少葱")

        // 越界保存必须抛 IllegalArgumentException。
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                repository.upsert(
                    GroupBuyActivityDraft(
                        merchantId = merchant.merchant.id,
                        providedPickupPointIds = listOf("pp-1", "pp-2"),
                        actualPickupPointId = "pp-3",
                    ),
                )
            }
        }

        // 提供点集合为空时允许任意实选取餐点。
        val unrestricted = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                providedPickupPointIds = emptyList(),
                actualPickupPointId = "pp-3",
            ),
        )
        assertThat(unrestricted.actualPickupPointId).isEqualTo("pp-3")
    }

    @Test
    fun joinCampusActivity_setsJoinedKeepsOpenUpdatesMemoryAndValidatesRange() = runTest {
        val merchant = createMerchant("轻跟团商家")
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-out", name = "北门"))
        val watchSources = WatchSourceRepository(database, clock)
        val source = watchSources.save(
            merchantId = merchant.merchant.id,
            sourceName = "群A",
            sourceType = com.campuseats.parser.WatchSourceType.GROUP_CHAT,
        )
        val activity = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                providedPickupPointIds = listOf("pp-1", "pp-2"),
            ),
        )

        // 越界点位拒绝加入。
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                repository.joinCampusActivity(activity.id, "pp-out", null)
            }
        }

        val joined = repository.joinCampusActivity(
            activityId = activity.id,
            actualPickupPointId = "pp-2",
            pickupNote = " 12点取 ",
        )
        assertThat(joined.disposition).isEqualTo(GroupBuyDisposition.JOINED)
        assertThat(joined.isClosed).isFalse()
        assertThat(joined.acceptsReminders).isFalse()
        assertThat(joined.actualPickupPointId).isEqualTo("pp-2")
        assertThat(joined.pickupNote).isEqualTo("12点取")
        assertThat(watchSources.getLastPickupPointId(source.id)).isEqualTo("pp-2")
        // 零订单创建。
        assertThat(GroupBuyOrderRepository(database, clock).observeOrdersForActivity(activity.id).first()).isEmpty()
    }

    @Test
    fun quickCampusJoinCreatesOneJoinedActivityWithoutAnOrder() = runTest {
        val merchant = createMerchant("团餐")
        val joined = repository.quickJoinCampusActivity(merchant.merchant.id, null, "  16号  ")
        assertThat(repository.getAllActivities().single()).isEqualTo(joined)
        assertThat(joined.disposition).isEqualTo(GroupBuyDisposition.JOINED)
        assertThat(joined.pickupNote).isEqualTo("16号")
        assertThat(joined.mealDateEpochDay).isNotNull()
        assertThat(GroupBuyOrderRepository(database, clock).getAllOrders()).isEmpty()
    }

    @Test
    fun joiningCampusMealRejectsOnlineAndLegacySinglePointMismatch() = runTest {
        val merchantId = createMerchant("商家").merchant.id
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        val campus = repository.upsert(GroupBuyActivityDraft(merchantId = merchantId, pickupPointId = "pp-1"))
        val online = repository.upsert(
            GroupBuyActivityDraft(merchantId = merchantId, activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY),
        )
        assertThat(runCatching { repository.joinCampusActivity(campus.id, "pp-out", null) }.exceptionOrNull())
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThat(runCatching { repository.joinCampusActivity(online.id, null, null) }.exceptionOrNull())
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun completeCampusActivity_setsIsClosedTrue() = runTest {
        val merchant = createMerchant("已取餐商家")
        val activity = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
            ),
        )
        val joined = repository.joinCampusActivity(activity.id, null, null)
        assertThat(joined.isClosed).isFalse()

        val completed = repository.completeCampusActivity(activity.id)
        assertThat(completed.isClosed).isTrue()
        assertThat(completed.disposition).isEqualTo(GroupBuyDisposition.JOINED)
        assertThat(ActivityStageRules.derive(completed, now)).isEqualTo(ActivityStage.ENDED)
    }

    @Test
    fun confirmWithoutEditing_exitsPendingVerificationCleanly() = runTest {
        val merchant = createMerchant("核实商家")
        val noTimes = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = null,
                cutoffAtEpochMillis = null,
                pickupAtEpochMillis = null,
                pendingVerification = true,
                autoCaptured = true,
            ),
        )
        assertThat(ActivityStageRules.derive(noTimes, now)).isEqualTo(ActivityStage.PENDING_VERIFICATION)

        val confirmedNoTimes = repository.confirmWithoutEditing(noTimes.id)
        assertThat(confirmedNoTimes.bookingState).isEqualTo(BookingState.ACCEPTING)
        assertThat(confirmedNoTimes.manuallyEdited).isTrue()
        assertThat(ActivityStageRules.derive(confirmedNoTimes, now)).isEqualTo(ActivityStage.BOOKABLE)

        // 仅有未来取餐时刻（缺开订与截单）也应退出待核实。
        val pickupOnly = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = null,
                cutoffAtEpochMillis = null,
                pickupAtEpochMillis = now + 3 * 3_600_000L,
                pendingVerification = true,
                autoCaptured = true,
            ),
        )
        assertThat(ActivityStageRules.derive(pickupOnly, now)).isEqualTo(ActivityStage.PENDING_VERIFICATION)
        val confirmedPickupOnly = repository.confirmWithoutEditing(pickupOnly.id)
        assertThat(ActivityStageRules.derive(confirmedPickupOnly, now)).isEqualTo(ActivityStage.BOOKABLE)

        // 缺开订但有截单与未来取餐也应退出待核实。
        val cutoffAndPickup = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = null,
                cutoffAtEpochMillis = now + 3_600_000L,
                pickupAtEpochMillis = now + 3 * 3_600_000L,
                pendingVerification = true,
                autoCaptured = true,
            ),
        )
        assertThat(ActivityStageRules.derive(cutoffAndPickup, now)).isEqualTo(ActivityStage.PENDING_VERIFICATION)
        val confirmedCutoffAndPickup = repository.confirmWithoutEditing(cutoffAndPickup.id)
        assertThat(ActivityStageRules.derive(confirmedCutoffAndPickup, now)).isEqualTo(ActivityStage.BOOKABLE)
    }

    @Test
    fun listRecentConfirmedByMerchantAndSlot_filtersPendingAndSkippedAndOrdersDescending() = runTest {
        val merchant = createMerchant("历史回溯商家")
        val today = clock.today().toEpochDay()
        // 待核实活动应被排除（未过期且无时刻 → PENDING_VERIFICATION）。
        repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                mealDateEpochDay = today + 10L,
                mealSlot = CampusMealSlot.LUNCH,
                pendingVerification = true,
                autoCaptured = true,
            ),
        )
        // 已跳过活动应被排除。
        repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 3_600_000L,
                cutoffAtEpochMillis = now + 3_600_000L,
                mealDateEpochDay = today + 9L,
                mealSlot = CampusMealSlot.LUNCH,
                disposition = GroupBuyDisposition.SKIPPED,
            ),
        )
        // 晚餐活动不应混入午餐查询。
        val dinner = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 3_600_000L,
                cutoffAtEpochMillis = now + 3_600_000L,
                mealDateEpochDay = today + 8L,
                mealSlot = CampusMealSlot.DINNER,
            ),
        )
        val lunchOld = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 3_600_000L,
                cutoffAtEpochMillis = now + 3_600_000L,
                mealDateEpochDay = today + 5L,
                mealSlot = CampusMealSlot.LUNCH,
            ),
        )
        clock.advanceByMillis(1_000L)
        val lunchMid = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 3_600_000L,
                cutoffAtEpochMillis = now + 3_600_000L,
                mealDateEpochDay = today + 6L,
                mealSlot = CampusMealSlot.LUNCH,
            ),
        )
        clock.advanceByMillis(1_000L)
        val lunchNew = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 3_600_000L,
                cutoffAtEpochMillis = now + 3_600_000L,
                mealDateEpochDay = today + 7L,
                mealSlot = CampusMealSlot.LUNCH,
            ),
        )

        val recentLunch = repository.listRecentConfirmedByMerchantAndSlot(
            merchant.merchant.id,
            CampusMealSlot.LUNCH,
            limit = 2,
        )
        assertThat(recentLunch.map { it.id }).containsExactly(lunchNew.id, lunchMid.id).inOrder()
        assertThat(recentLunch.map { it.id }).doesNotContain(lunchOld.id)

        val recentAll = repository.listRecentConfirmedByMerchant(merchant.merchant.id, limit = 3)
        assertThat(recentAll.map { it.id }).containsExactly(dinner.id, lunchNew.id, lunchMid.id).inOrder()
    }

    @Test
    fun resolveLastPickedPointId_prefersWatchSourceThenFallsBackToRecentCampusActivity() = runTest {
        val merchantWithSource = createMerchant("有来源商家")
        val merchantWithoutSource = createMerchant("无来源商家")
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-2", name = "南门"))

        val watchSources = WatchSourceRepository(database, clock)
        val source = watchSources.save(
            merchantId = merchantWithSource.merchant.id,
            sourceName = "测试群",
            sourceType = com.campuseats.parser.WatchSourceType.GROUP_CHAT,
        )
        watchSources.setLastPickupPointId(source.id, "pp-1")

        // 1. 来源记忆命中且在候选集内时直接返回。
        assertThat(
            repository.resolveLastPickedPointId(
                merchantId = merchantWithSource.merchant.id,
                watchSourceId = source.id,
                candidateIds = setOf("pp-1", "pp-2"),
            ),
        ).isEqualTo("pp-1")

        // 2. 来源记忆不在候选集内时回退到最近校园团餐活动的 actualPickupPointId。
        repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchantWithSource.merchant.id,
                providedPickupPointIds = listOf("pp-1", "pp-2"),
                actualPickupPointId = "pp-2",
            ),
        )
        assertThat(
            repository.resolveLastPickedPointId(
                merchantId = merchantWithSource.merchant.id,
                watchSourceId = source.id,
                candidateIds = setOf("pp-2"),
            ),
        ).isEqualTo("pp-2")

        // 3. 无 WatchSource 商家：回退到最近校园团餐活动的 actualPickupPointId（或旧 pickupPointId）。
        repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchantWithoutSource.merchant.id,
                pickupPointId = "pp-1",
            ),
        )
        clock.advanceByMillis(1_000L)
        repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchantWithoutSource.merchant.id,
                providedPickupPointIds = listOf("pp-1", "pp-2"),
                actualPickupPointId = "pp-2",
            ),
        )
        assertThat(
            repository.resolveLastPickedPointId(
                merchantId = merchantWithoutSource.merchant.id,
                watchSourceId = null,
                candidateIds = setOf("pp-1", "pp-2"),
            ),
        ).isEqualTo("pp-2")
    }

    @Test
    fun joinCampusActivity_onAlreadyJoinedAndClosedActivity_preservesIsClosed() = runTest {
        val merchant = createMerchant("已结束修改取餐点")
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
        val activity = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                providedPickupPointIds = listOf("pp-1", "pp-2"),
            ),
        )
        repository.joinCampusActivity(activity.id, "pp-1", "少辣")
        val closed = repository.completeCampusActivity(activity.id)
        assertThat(closed.disposition).isEqualTo(GroupBuyDisposition.JOINED)
        assertThat(closed.isClosed).isTrue()

        val edited = repository.joinCampusActivity(activity.id, "pp-2", "不加香菜")
        assertThat(edited.isClosed).isTrue()
        assertThat(edited.disposition).isEqualTo(GroupBuyDisposition.JOINED)
        assertThat(edited.actualPickupPointId).isEqualTo("pp-2")
        assertThat(edited.pickupNote).isEqualTo("不加香菜")
        assertThat(HomeGroupSummary.isPendingCampusPickup(edited)).isFalse()
    }

    @Test
    fun activityModeSwitch_campusToOnlineAndBack_preservesActualPickupNoteAndOrders() = runTest {
        val merchant = createMerchant("切换形态商家")
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
        val orders = GroupBuyOrderRepository(database, clock)

        val campus = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                providedPickupPointIds = listOf("pp-1", "pp-2"),
                pickupPointId = "pp-1",
                actualPickupPointId = "pp-2",
                pickupNote = "免葱",
                summary = "原校园团餐",
            ),
        )
        orders.upsert(
            GroupBuyOrderDraft(
                activityId = campus.id,
                items = listOf(GroupBuyOrderItem("双拼饭", 1, 1500)),
            ),
        )

        val switchedOnline = repository.upsert(
            GroupBuyActivityDraft(
                id = campus.id,
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                providedPickupPointIds = campus.providedPickupPointIds,
                pickupPointId = campus.pickupPointId,
                actualPickupPointId = campus.actualPickupPointId,
                pickupNote = campus.pickupNote,
                summary = "切到线上",
            ),
        )
        assertThat(switchedOnline.activityMode).isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY)
        assertThat(switchedOnline.actualPickupPointId).isEqualTo("pp-2")
        assertThat(switchedOnline.pickupNote).isEqualTo("免葱")
        assertThat(orders.observeOrdersForActivity(campus.id).first()).hasSize(1)

        val switchedBackCampus = repository.upsert(
            GroupBuyActivityDraft(
                id = campus.id,
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                providedPickupPointIds = switchedOnline.providedPickupPointIds,
                pickupPointId = switchedOnline.pickupPointId,
                actualPickupPointId = switchedOnline.actualPickupPointId,
                pickupNote = switchedOnline.pickupNote,
                summary = "切回校园",
            ),
        )
        assertThat(switchedBackCampus.activityMode).isEqualTo(GroupBuyActivityMode.CAMPUS_GROUP_MEAL)
        assertThat(switchedBackCampus.actualPickupPointId).isEqualTo("pp-2")
        assertThat(switchedBackCampus.pickupNote).isEqualTo("免葱")
        assertThat(switchedBackCampus.providedPickupPointIds).containsExactly("pp-1", "pp-2")
        assertThat(orders.observeOrdersForActivity(campus.id).first()).hasSize(1)
    }
}
