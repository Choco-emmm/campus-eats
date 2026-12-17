package com.campuseats.storage

import com.campuseats.core.DAY_MILLIS
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 阶段派生 / 归档规则纯函数表驱动测试：覆盖 spec #202 优先级表每一行，
 * 以及校园团餐 7 天归档、线上团购永不自动归档两条口径。
 */
class ActivityStageTest {

    private val now = 1_760_000_000_000L

    private fun activity(
        id: String = "a-1",
        merchantId: String = "m-1",
        activityMode: GroupBuyActivityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        openAt: Long? = null,
        cutoffAt: Long? = null,
        pickupAt: Long? = null,
        isClosed: Boolean = false,
        disposition: GroupBuyDisposition = GroupBuyDisposition.PENDING,
        bookingState: BookingState = BookingState.UNKNOWN,
        mealDateEpochDay: Long? = null,
        summary: String = "双拼 13.8 元",
    ) = GroupBuyActivity(
        id = id,
        merchantId = merchantId,
        activityMode = activityMode,
        channelEntryId = null,
        openAtEpochMillis = openAt,
        cutoffAtEpochMillis = cutoffAt,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = pickupAt,
        summary = summary,
        isClosed = isClosed,
        disposition = disposition,
        manuallyEdited = true,
        mealDateEpochDay = mealDateEpochDay,
        bookingState = bookingState,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun order(id: String, activityId: String) = GroupBuyOrder(
        id = id,
        activityId = activityId,
        items = listOf(GroupBuyOrderItem("贝果", 1, 900)),
        totalPaidCents = null,
        totalManuallyOverridden = false,
        shipDateEpochDay = null,
        courier = null,
        origin = null,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    @Test
    fun closedJoinedOnlineOrderStaysOnMerchantUntilImported() {
        val joined = activity(activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY, isClosed = true,
            disposition = GroupBuyDisposition.JOINED)
        val orders = listOf(order("o", joined.id))
        assertThat(MerchantActiveActivitySummary.isVisible(joined, orders, emptySet(), now)).isTrue()
        assertThat(MerchantActiveActivitySummary.isVisible(joined, orders, setOf("o"), now)).isFalse()
    }

    @Test
    fun derive_priorityTable_eachRowMapsToExpectedStage() {
        val future = now + 2 * 3_600_000L
        val past = now - 2 * 3_600_000L

        data class Case(
            val name: String,
            val activity: GroupBuyActivity,
            val expected: ActivityStage,
        )
        val cases = listOf(
            Case("停接标记直接判已结束", activity(isClosed = true, cutoffAt = future), ActivityStage.ENDED),
            Case("取餐已过判已结束", activity(openAt = past, cutoffAt = future, pickupAt = past), ActivityStage.ENDED),
            Case("截单已过判已截单", activity(openAt = past, cutoffAt = past, pickupAt = future), ActivityStage.CUTOFF),
            Case("CLOSED 且截单为空判已截单", activity(openAt = past, bookingState = BookingState.CLOSED), ActivityStage.CUTOFF),
            Case("开订时刻未到判待开订", activity(openAt = future), ActivityStage.UPCOMING),
            Case("开订已到且截单未过判可订中", activity(openAt = past, cutoffAt = future), ActivityStage.BOOKABLE),
            Case("开订已到且截单为空判可订中", activity(openAt = past), ActivityStage.BOOKABLE),
            Case("仅有截单且未过判可订中", activity(cutoffAt = future), ActivityStage.BOOKABLE),
            Case("三时间全空且待核实判待核实", activity(bookingState = BookingState.UNKNOWN), ActivityStage.PENDING_VERIFICATION),
        )

        cases.forEachIndexed { index, case ->
            val actual = ActivityStageRules.derive(case.activity, now)
            check(actual == case.expected) {
                "case #$index ${case.name}: expected ${case.expected}, got $actual"
            }
        }
    }

    @Test
    fun derive_missingTimesNeverYieldZombieBookable() {
        // 三时间全空但状态为正在接单：信息不足仍归待核实，不会变成永远可订。
        val acceptingNoTimes = activity(bookingState = BookingState.ACCEPTING)
        assertThat(ActivityStageRules.derive(acceptingNoTimes, now))
            .isEqualTo(ActivityStage.PENDING_VERIFICATION)

        // 仅有取餐时刻且未到：既不在开订也不在截单口径内，归待核实。
        val pickupOnlyFuture = activity(pickupAt = now + 3_600_000L, bookingState = BookingState.ACCEPTING)
        assertThat(ActivityStageRules.derive(pickupOnlyFuture, now))
            .isEqualTo(ActivityStage.PENDING_VERIFICATION)
    }

    @Test
    fun derive_cutoffPastOutranksFuturePickup() {
        // 截单已过优先于取餐时刻：即便取餐在未来，也先判已截单。
        val activity = activity(openAt = now - 3_600_000L, cutoffAt = now - 60_000L, pickupAt = now + 3_600_000L)
        assertThat(ActivityStageRules.derive(activity, now)).isEqualTo(ActivityStage.CUTOFF)
    }

    @Test
    fun derive_closedWithFutureOpenTimeIsCutoffNotUpcoming() {
        // CLOSED 且无截单时刻：先命中已截单，不再落到开订时刻未到。
        val activity = activity(openAt = now + 3_600_000L, bookingState = BookingState.CLOSED)
        assertThat(ActivityStageRules.derive(activity, now)).isEqualTo(ActivityStage.CUTOFF)
    }

    @Test
    fun archive_campusMealAfterSevenDaysWithoutUnfinishedOrdersGoesToHistory() {
        val oldCutoff = now - 8 * DAY_MILLIS

        val archived = activity(id = "a-old", cutoffAt = oldCutoff)
        assertThat(
            ActivityStageRules.isAutoArchived(archived, emptyList(), emptySet(), now),
        ).isTrue()

        // 不足 7 天不归档。
        val recent = activity(id = "a-recent", cutoffAt = now - 6 * DAY_MILLIS)
        assertThat(
            ActivityStageRules.isAutoArchived(recent, emptyList(), emptySet(), now),
        ).isFalse()

        // 仍有未完成订单（未入库）不归档。
        val withUnfinished = activity(id = "a-pending", cutoffAt = oldCutoff)
        val orders = listOf(order("o-1", withUnfinished.id))
        assertThat(
            ActivityStageRules.isAutoArchived(withUnfinished, orders, emptySet(), now),
        ).isFalse()

        // 订单已入库（已完成）可以归档。
        assertThat(
            ActivityStageRules.isAutoArchived(withUnfinished, orders, setOf("o-1"), now),
        ).isTrue()
    }

    @Test
    fun archive_onlineGroupBuyNeverAutoArchivedRegardlessOfAge() {
        val oldCutoff = now - 30 * DAY_MILLIS
        val online = activity(
            id = "a-online",
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            cutoffAt = oldCutoff,
        )
        assertThat(
            ActivityStageRules.isAutoArchived(online, emptyList(), emptySet(), now),
        ).isFalse()
    }

    @Test
    fun archive_campusMealWithoutCutoffIsNotAutoArchived() {
        val noCutoff = activity(cutoffAt = null)
        assertThat(
            ActivityStageRules.isAutoArchived(noCutoff, emptyList(), emptySet(), now),
        ).isFalse()
    }

    @Test
    fun historyBucket_endedAndArchivedGoToHistory_joinedOnlineOldCutoffStaysActive() {
        val ended = activity(id = "a-ended", isClosed = true, cutoffAt = now - DAY_MILLIS)
        val archivedCampus = activity(id = "a-archived", cutoffAt = now - 8 * DAY_MILLIS)
        val onlineOld = activity(
            id = "a-online-old",
            disposition = GroupBuyDisposition.JOINED,
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            cutoffAt = now - 30 * DAY_MILLIS,
        )

        assertThat(ActivityStageRules.isInHistory(ended, emptyList(), emptySet(), now)).isTrue()
        assertThat(ActivityStageRules.isInHistory(archivedCampus, emptyList(), emptySet(), now)).isTrue()
        assertThat(ActivityStageRules.isInHistory(onlineOld, emptyList(), emptySet(), now)).isFalse()
    }

    @Test
    fun partition_bookableSortedByCutoffAsc_cutoffAndHistorySeparated() {
        val later = activity(id = "a-later", cutoffAt = now + 5 * 3_600_000L, openAt = now - 3_600_000L)
        val sooner = activity(id = "a-sooner", cutoffAt = now + 3_600_000L, openAt = now - 3_600_000L)
        val cutoff = activity(
            id = "a-cutoff",
            disposition = GroupBuyDisposition.JOINED,
            cutoffAt = now - 3_600_000L,
            openAt = now - 4 * 3_600_000L,
            pickupAt = now + 3_600_000L,
        )
        val ended = activity(id = "a-ended", isClosed = true)

        val bucket = ActivityListAssembler.partition(
            activities = listOf(later, sooner, cutoff, ended),
            ordersByActivity = emptyMap(),
            importedOrderIds = emptySet(),
            nowMillis = now,
        )

        assertThat(bucket.bookable.map { it.id }).containsExactly("a-sooner", "a-later").inOrder()
        assertThat(bucket.all.map { it.id }).containsExactly("a-later", "a-sooner", "a-cutoff")
        assertThat(bucket.history.map { it.id }).containsExactly("a-ended")
    }

    @Test
    fun receiptConfirm_afterCutoffOrJoinedOnlineWithNoReceiptTime() {
        val past = now - 2 * 3_600_000L
        val future = now + 2 * 3_600_000L

        data class Case(val name: String, val activity: GroupBuyActivity, val expected: Boolean)
        val cases = listOf(
            Case("已跟团线上订单可直接收货", activity(activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                disposition = GroupBuyDisposition.JOINED, openAt = past), true),
            Case("已截单且无收货时刻展示", activity(openAt = past, cutoffAt = past, pickupAt = null), true),
            Case("已截单但已有收货时刻不展示", activity(openAt = past, cutoffAt = past, pickupAt = future), false),
            Case("已结束不展示", activity(isClosed = true, cutoffAt = past, pickupAt = null), false),
            Case("可订中不展示", activity(openAt = past, cutoffAt = future, pickupAt = null), false),
            Case("待开订不展示", activity(openAt = future, pickupAt = null), false),
            Case("待核实不展示", activity(bookingState = BookingState.UNKNOWN, pickupAt = null), false),
        )

        cases.forEachIndexed { index, case ->
            val actual = ActivityStageRules.shouldShowReceiptConfirm(case.activity, now)
            check(actual == case.expected) {
                "case #$index ${case.name}: expected ${case.expected}, got $actual"
            }
        }
    }

    @Test
    fun partition_bookableDoesNotDependOnMealDate() {
        // 明天用餐日的团今晚仍进可订中：派生口径不读用餐日字段。
        val tomorrowLunch = activity(
            id = "a-tomorrow",
            cutoffAt = now + 3_600_000L,
            openAt = now - 3_600_000L,
        )
        val bucket = ActivityListAssembler.partition(
            activities = listOf(tomorrowLunch),
            ordersByActivity = emptyMap(),
            importedOrderIds = emptySet(),
            nowMillis = now,
        )
        assertThat(bucket.bookable.map { it.id }).containsExactly("a-tomorrow")
        assertThat(bucket.history).isEmpty()
    }

    @Test
    fun derive_cutoffOnlyWithAutofilledPickup_bookableWhenAccepting_pendingWhenUnknown() {
        val futureCutoff = now + 3_600_000L
        val futurePickup = now + 2 * 3_600_000L

        val acceptingWithPickup = activity(
            openAt = null,
            cutoffAt = futureCutoff,
            pickupAt = futurePickup,
            bookingState = BookingState.ACCEPTING,
        )
        assertThat(ActivityStageRules.derive(acceptingWithPickup, now)).isEqualTo(ActivityStage.BOOKABLE)

        val unknownWithPickup = activity(
            openAt = null,
            cutoffAt = futureCutoff,
            pickupAt = futurePickup,
            bookingState = BookingState.UNKNOWN,
        )
        assertThat(ActivityStageRules.derive(unknownWithPickup, now))
            .isEqualTo(ActivityStage.PENDING_VERIFICATION)

        val acceptingPastPickup = activity(
            openAt = null,
            cutoffAt = futureCutoff,
            pickupAt = now - 60_000L,
            bookingState = BookingState.ACCEPTING,
        )
        assertThat(ActivityStageRules.derive(acceptingPastPickup, now)).isEqualTo(ActivityStage.ENDED)

        val acceptingPastCutoff = activity(
            openAt = null,
            cutoffAt = now - 60_000L,
            pickupAt = futurePickup,
            bookingState = BookingState.ACCEPTING,
        )
        assertThat(ActivityStageRules.derive(acceptingPastCutoff, now)).isEqualTo(ActivityStage.CUTOFF)
    }

    @Test
    fun merchantSummary_isVisible_forwardsZoneToStageAndHistory() {
        val mealDay = LocalDate.of(2026, 12, 14)
        val utcInstant = Instant.parse("2026-12-14T16:30:00Z").toEpochMilli()
        val campusNoTimes = activity(
            openAt = null,
            cutoffAt = null,
            pickupAt = null,
            mealDateEpochDay = mealDay.toEpochDay(),
            bookingState = BookingState.UNKNOWN,
        )

        // 2026-12-14 16:30 UTC == 2026-12-15 00:30 Asia/Shanghai（已过用餐日次日零点 → 归历史不可见）
        assertThat(
            MerchantActiveActivitySummary.isVisible(
                activity = campusNoTimes,
                orders = emptyList(),
                importedOrderIds = emptySet(),
                nowMillis = utcInstant,
                zone = ZoneId.of("Asia/Shanghai"),
            ),
        ).isFalse()

        // 同一时刻在 UTC 仍属 2026-12-14（未过期 → 待核实仍可见）
        assertThat(
            MerchantActiveActivitySummary.isVisible(
                activity = campusNoTimes,
                orders = emptyList(),
                importedOrderIds = emptySet(),
                nowMillis = utcInstant,
                zone = ZoneId.of("UTC"),
            ),
        ).isTrue()
    }
}
