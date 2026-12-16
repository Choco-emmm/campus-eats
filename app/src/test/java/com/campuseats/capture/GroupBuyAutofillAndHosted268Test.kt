package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.notify.HostedBatchMessage
import com.campuseats.notify.HostedBatchRequest
import com.campuseats.parser.AuditedL2Transport
import com.campuseats.parser.ByokConfig
import com.campuseats.parser.OpenAiCompatibleL2Client
import com.campuseats.parser.ParseMode
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.ActivityStage
import com.campuseats.storage.ActivityStageRules
import com.campuseats.storage.AiEgressAuditRepository
import com.campuseats.storage.AiTokenUsageRepository
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingState
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.PickupPointDraft
import com.campuseats.storage.PickupPointRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TimeSource
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2Transport
import com.campuseats.testutil.FakeOcrEngine
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyAutofillAndHosted268Test {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val dec14 = LocalDate.of(2026, 12, 14)
    private lateinit var db: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var pickupPoints: PickupPointRepository
    private lateinit var aiAudit: AiEgressAuditRepository
    private lateinit var usageRepo: AiTokenUsageRepository

    private fun epochMillis(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(epochMillis(dec14, 9, 0), zone)
        merchants = MerchantRepository(db, clock)
        groupBuys = GroupBuyRepository(db, clock)
        leads = CaptureLeadRepository(db, clock, groupBuys)
        watchSources = WatchSourceRepository(db, clock)
        pickupPoints = PickupPointRepository(db, clock)
        aiAudit = AiEgressAuditRepository(db, clock)
        usageRepo = AiTokenUsageRepository(db, clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun configureLunch(mode: ParseMode): String {
        val id = merchants.createMerchant(
            MerchantDraft(
                name = "幸福小院",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                notes = "私人口味偏好不外发",
                channels = emptyList(),
            ),
        ).merchant.id
        pickupPoints.upsert(PickupPointDraft(id = "gate", name = "广工南门"))
        pickupPoints.upsert(PickupPointDraft(id = "hall", name = "广工三饭"))
        merchants.replaceDefaultPickupPointIds(id, listOf("gate", "hall"))
        merchants.updateBookingWindowRules(
            id,
            listOf(
                BookingWindowRule(
                    id = "lunch",
                    slot = CampusMealSlot.LUNCH,
                    repeat = BookingRepeat.DAILY,
                    openMinuteOfDay = 9 * 60,
                    cutoffMinuteOfDay = 11 * 60,
                    pickupMinuteOfDay = 12 * 60 + 5,
                ),
            ),
        )
        val source = watchSources.save(
            merchantId = id,
            sourceName = "幸福小院群",
            sourceType = WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = mode,
        )
        watchSources.setLastPickupPointId(source.id, "hall")
        return id
    }

    private fun service(transport: FakeL2Transport = FakeL2Transport()) = GroupBuyCaptureService(
        ocrEngine = FakeOcrEngine(),
        merchants = merchants,
        leadRepository = leads,
        groupBuyRepository = groupBuys,
        clock = clock,
        watchSources = watchSources,
        pickupPoints = pickupPoints,
        l2Client = OpenAiCompatibleL2Client(
            configProvider = { ByokConfig("https://api.example.com", "demo-model", "sk-test-key") },
            transport = AuditedL2Transport(transport, aiAudit, usageRepo, clock, redactBeforeSend = { true }),
        ),
    )

    @Test
    fun localDeliveryRangeUsesWindowCutoffAndOpensImmediately() = runTest {
        configureLunch(ParseMode.LOCAL_ONLY)
        clock.setMillis(epochMillis(dec14.plusDays(1), 18, 20))
        service().ingestNotification(
            groupKey = "幸福小院群", messageId = "delivery",
            text = "同学们～12.16午餐接龙开始啦～\n广工配送时间：11:10-11:50",
            epochMillis = clock.nowEpochMillis(),
        )
        val saved = groupBuys.getAllActivities().single()
        assertThat(saved.openAtEpochMillis).isEqualTo(clock.nowEpochMillis())
        assertThat(saved.cutoffAtEpochMillis).isEqualTo(epochMillis(dec14.plusDays(2), 11, 0))
        assertThat(saved.pickupAtEpochMillis).isEqualTo(epochMillis(dec14.plusDays(2), 11, 50))
        assertThat(ActivityStageRules.derive(saved, clock.nowEpochMillis(), zone)).isEqualTo(ActivityStage.BOOKABLE)
    }

    @Test
    fun hostedEarlyRelayDoesNotWaitForRoutineOpening() = runTest {
        val id = configureLunch(ParseMode.AI_HOSTED)
        clock.setMillis(epochMillis(dec14.plusDays(1), 18, 20))
        merchants.updateBookingWindowRules(id, listOf(
            BookingWindowRule(id = "lunch", slot = CampusMealSlot.LUNCH, repeat = BookingRepeat.DAILY,
                openMinuteOfDay = 19 * 60, openDayOffset = 1, cutoffMinuteOfDay = 660),
        ))
        val transport = FakeL2Transport(Result.success(
            """{"choices":[{"message":{"content":"{\"actions\":[{\"action\":\"CREATE\",\"openAt\":\"2026-12-15 19:00\",\"cutoffAt\":\"2026-12-16 11:00\",\"summary\":\"午餐接龙\"}]}"}}]}""",
        ))
        service(transport).ingestHostedBatch(HostedBatchRequest(
            sourceKey = "幸福小院群",
            current = listOf(HostedBatchMessage("m1", "周三午餐接龙", clock.nowEpochMillis(), null, false)),
            history = emptyList(),
        ))
        val saved = groupBuys.getAllActivities().single()
        assertThat(saved.openAtEpochMillis).isEqualTo(clock.nowEpochMillis())
        assertThat(ActivityStageRules.derive(saved, clock.nowEpochMillis(), zone)).isEqualTo(ActivityStage.BOOKABLE)
    }

    @Test
    fun hostedExplicitFutureOpeningKeepsRoutineTime() = runTest {
        configureLunch(ParseMode.AI_HOSTED)
        clock.setMillis(epochMillis(dec14, 8, 0))
        val transport = FakeL2Transport(Result.success(
            """{"choices":[{"message":{"content":"{\"actions\":[{\"action\":\"CREATE\",\"openAt\":\"2026-12-14 09:00\",\"cutoffAt\":\"2026-12-14 11:00\",\"summary\":\"午餐预告\"}]}"}}]}""",
        ))
        service(transport).ingestHostedBatch(HostedBatchRequest(
            sourceKey = "幸福小院群",
            current = listOf(HostedBatchMessage("preview", "今天午餐 9:00 开团", clock.nowEpochMillis(), null, false)),
            history = emptyList(),
        ))
        val saved = groupBuys.getAllActivities().single()
        assertThat(saved.openAtEpochMillis).isEqualTo(epochMillis(dec14, 9, 0))
        assertThat(ActivityStageRules.derive(saved, clock.nowEpochMillis(), zone)).isEqualTo(ActivityStage.UPCOMING)
    }

    @Test
    fun hostedShortMessage_usesMatchedWindowAndSendsOnlyRecentLunchesInOneRequest() = runTest {
        val id = configureLunch(ParseMode.AI_HOSTED)
        for (daysAgo in 1L..5L) {
            val day = dec14.minusDays(daysAgo)
            groupBuys.upsert(
                GroupBuyActivityDraft(
                    merchantId = id,
                    mealDateEpochDay = day.toEpochDay(),
                    mealSlot = if (daysAgo == 2L) CampusMealSlot.DINNER else CampusMealSlot.LUNCH,
                    openAtEpochMillis = epochMillis(day, 8, 40),
                    cutoffAtEpochMillis = epochMillis(day, 10, 50),
                    pickupAtEpochMillis = epochMillis(day, 12, 20),
                    providedPickupPointIds = listOf("gate"),
                    summary = "往期接龙",
                ),
            )
        }
        val transport = FakeL2Transport(
            Result.success(
                """{"choices":[{"message":{"content":"{\"actions\":[{\"action\":\"CREATE\",\"summary\":\"午餐接龙\"}]}"}}]}""",
            ),
        )
        service(transport).ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "幸福小院群",
                current = listOf(HostedBatchMessage("m1", "午餐开团接龙啦", clock.nowEpochMillis(), null, false)),
                history = emptyList(),
            ),
        )
        val text = transport.requests.single().userText
        assertThat(text).contains("2026-12-13")
        assertThat(text).contains("2026-12-11")
        assertThat(text).contains("2026-12-10")
        assertThat(text).doesNotContain("2026-12-12")
        assertThat(text).doesNotContain("2026-12-09")
        assertThat(text).contains("开订 08:40 截单 10:50 取餐 12:20 取餐点：广工南门")
        assertThat(text).contains("上次常选取餐点：广工三饭")
        assertThat(text).contains("取餐 12:05")
        assertThat(text).doesNotContain("私人口味偏好不外发")
        val saved = groupBuys.observeActivities().first().single { it.summary == "午餐接龙" }
        assertThat(saved.providedPickupPointIds).containsExactly("gate", "hall")
        assertThat(saved.pickupAtEpochMillis).isEqualTo(epochMillis(dec14, 12, 5))
    }

    @Test
    fun localShortMessage_fillsLockedDefaultsAndPreservesManualCorrection() = runTest {
        val id = configureLunch(ParseMode.LOCAL_ONLY)
        val capture = service()
        suspend fun notify(messageId: String, text: String) = capture.ingestNotification(
            groupKey = "幸福小院群",
            messageId = messageId,
            text = text,
            epochMillis = clock.nowEpochMillis(),
        )

        notify("m1", "午餐开团接龙啦")
        val first = groupBuys.observeActivities().first().single()
        assertThat(first.pickupAtEpochMillis).isEqualTo(epochMillis(dec14, 12, 5))
        assertThat(first.providedPickupPointIds).containsExactly("gate", "hall")

        groupBuys.upsert(
            GroupBuyActivityDraft(
                id = first.id,
                merchantId = id,
                openAtEpochMillis = first.openAtEpochMillis,
                cutoffAtEpochMillis = first.cutoffAtEpochMillis,
                pickupAtEpochMillis = epochMillis(dec14, 12, 35),
                pickupPointId = "hall",
                providedPickupPointIds = listOf("hall"),
                summary = "人工修正",
            ),
        )
        notify("m2", "午餐开团接龙，今天加菜")
        val saved = groupBuys.observeActivities().first().single()
        assertThat(saved.id).isEqualTo(first.id)
        assertThat(saved.timeSource).isEqualTo(TimeSource.MANUAL)
        assertThat(saved.pickupAtEpochMillis).isEqualTo(epochMillis(dec14, 12, 35))
        assertThat(saved.providedPickupPointIds).containsExactly("hall")
    }

    @Test
    fun hostedMergeAndCreate_preservesManualCorrectionTimesAndProvidedPickupPoints() = runTest {
        val id = configureLunch(ParseMode.AI_HOSTED)
        val initialTransport = FakeL2Transport(
            Result.success(
                """{"choices":[{"message":{"content":"{\"actions\":[{\"action\":\"CREATE\",\"summary\":\"午餐接龙\"}]}"}}]}""",
            ),
        )
        service(initialTransport).ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "幸福小院群",
                current = listOf(HostedBatchMessage("m1", "午餐开团接龙啦", clock.nowEpochMillis(), null, false)),
                history = emptyList(),
            ),
        )
        val first = groupBuys.observeActivities().first().single()
        assertThat(first.pickupAtEpochMillis).isEqualTo(epochMillis(dec14, 12, 5))
        assertThat(first.providedPickupPointIds).containsExactly("gate", "hall")

        val manualOpen = epochMillis(dec14, 8, 50)
        val manualCutoff = epochMillis(dec14, 11, 15)
        val manualPickup = epochMillis(dec14, 12, 35)
        groupBuys.upsert(
            GroupBuyActivityDraft(
                id = first.id,
                merchantId = id,
                openAtEpochMillis = manualOpen,
                cutoffAtEpochMillis = manualCutoff,
                pickupAtEpochMillis = manualPickup,
                pickupPointId = "hall",
                providedPickupPointIds = listOf("hall"),
                summary = "人工修正",
            ),
        )

        val mergeTransport = FakeL2Transport(
            Result.success(
                """{"choices":[{"message":{"content":"{\"actions\":[{\"action\":\"MERGE_UPDATE\",\"targetActivityId\":\"${first.id}\",\"openAt\":\"2026-12-14 09:30\",\"cutoffAt\":\"2026-12-14 11:00\",\"pickupAt\":\"2026-12-14 12:15\",\"pickupPointId\":\"gate\",\"pickupPointRaw\":\"广工南门\",\"summary\":\"AI 托管合并覆盖\"}]}"}}]}""",
            ),
        )
        service(mergeTransport).ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "幸福小院群",
                current = listOf(HostedBatchMessage("m2", "午餐加菜，广工南门 12:15 取餐", clock.nowEpochMillis() + 60_000L, null, false)),
                history = emptyList(),
            ),
        )
        val afterMerge = groupBuys.observeActivities().first().single()
        assertThat(afterMerge.id).isEqualTo(first.id)
        assertThat(afterMerge.manuallyEdited).isTrue()
        assertThat(afterMerge.timeSource).isEqualTo(TimeSource.MANUAL)
        assertThat(afterMerge.openAtEpochMillis).isEqualTo(manualOpen)
        assertThat(afterMerge.cutoffAtEpochMillis).isEqualTo(manualCutoff)
        assertThat(afterMerge.pickupAtEpochMillis).isEqualTo(manualPickup)
        assertThat(afterMerge.providedPickupPointIds).containsExactly("hall")
        assertThat(afterMerge.summary).isEqualTo("人工修正")

        val createTransport = FakeL2Transport(
            Result.success(
                """{"choices":[{"message":{"content":"{\"actions\":[{\"action\":\"CREATE\",\"supplyMode\":\"CAMPUS_GROUP_MEAL\",\"openAt\":\"2026-12-14 09:40\",\"cutoffAt\":\"2026-12-14 10:55\",\"pickupAt\":\"2026-12-14 12:20\",\"pickupPointId\":\"gate\",\"pickupPointRaw\":\"广工南门\",\"summary\":\"AI 托管新建覆盖\"}]}"}}]}""",
            ),
        )
        service(createTransport).ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "幸福小院群",
                current = listOf(HostedBatchMessage("m3", "午餐再补一条，广工南门 12:20 取餐", clock.nowEpochMillis() + 120_000L, null, false)),
                history = emptyList(),
            ),
        )
        val afterCreate = groupBuys.observeActivities().first().single()
        assertThat(afterCreate.id).isEqualTo(first.id)
        assertThat(afterCreate.manuallyEdited).isTrue()
        assertThat(afterCreate.timeSource).isEqualTo(TimeSource.MANUAL)
        assertThat(afterCreate.openAtEpochMillis).isEqualTo(manualOpen)
        assertThat(afterCreate.cutoffAtEpochMillis).isEqualTo(manualCutoff)
        assertThat(afterCreate.pickupAtEpochMillis).isEqualTo(manualPickup)
        assertThat(afterCreate.providedPickupPointIds).containsExactly("hall")
        assertThat(afterCreate.summary).isEqualTo("人工修正")
    }

    @Test
    fun hostedOnlineGroupBuy_createDraftWithoutMealSlot() = runTest {
        val id = merchants.createMerchant(
            MerchantDraft(
                name = "线上吐司",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = emptyList(),
            ),
        ).merchant.id
        watchSources.save(
            merchantId = id,
            sourceName = "吐司福利群",
            sourceType = WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.AI_HOSTED,
        )
        val transport = FakeL2Transport(
            Result.success(
                """{"choices":[{"message":{"content":"{\"actions\":[{\"action\":\"CREATE\",\"supplyMode\":\"ONLINE_BAKERY\",\"openAt\":\"2026-12-14 10:00\",\"cutoffAt\":\"2026-12-14 20:00\",\"summary\":\"晚间团\"}]}"}}]}""",
            ),
        )
        service(transport).ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "吐司福利群",
                current = listOf(HostedBatchMessage("m1", "中午12点开团，今晚截单", clock.nowEpochMillis(), null, false)),
                history = emptyList(),
            ),
        )
        val saved = groupBuys.observeActivities().first().single()
        assertThat(saved.activityMode).isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY)
        assertThat(saved.mealSlot).isNull()
    }

    private fun sampleActivity(
        id: String,
        pickupAt: Long?,
        pointIds: List<String> = emptyList(),
        openAt: Long? = null,
        cutoffAt: Long? = null,
    ) = GroupBuyActivity(
        id = id,
        merchantId = "m-1",
        activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        channelEntryId = null,
        openAtEpochMillis = openAt,
        cutoffAtEpochMillis = cutoffAt,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = pickupAt,
        summary = "历史活动",
        isClosed = true,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = false,
        providedPickupPointIds = pointIds,
        mealDateEpochDay = dec14.minusDays(1).toEpochDay(),
        mealSlot = CampusMealSlot.LUNCH,
        bookingState = BookingState.ACCEPTING,
        createdAtEpochMillis = epochMillis(dec14.minusDays(1), 9, 0),
        updatedAtEpochMillis = epochMillis(dec14.minusDays(1), 9, 0),
    )

    @Test
    fun pureResolver_pickupPriority_explicitOverRuleOverHistory_andDiscardsInverted() {
        val cutoff = epochMillis(dec14, 11, 30)
        val explicitPickup = epochMillis(dec14, 12, 15)
        val rule = BookingWindowRule(
            id = "r-lunch",
            slot = CampusMealSlot.LUNCH,
            openMinuteOfDay = 9 * 60,
            cutoffMinuteOfDay = 11 * 60 + 30,
            pickupMinuteOfDay = 12 * 60,
        )
        val history = listOf(
            sampleActivity(
                id = "h-1",
                pickupAt = epochMillis(dec14.minusDays(1), 12, 30),
                pointIds = listOf("p-hist"),
            ),
        )

        val fromExplicit = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = explicitPickup,
            explicitPointIds = listOf("p-msg"),
            cutoffAtEpochMillis = cutoff,
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = rule,
            effectiveDefaultPointIds = listOf("p-default"),
            recentConfirmedSameSlot = history,
            zoneId = zone,
        )
        assertThat(fromExplicit.pickupAtEpochMillis).isEqualTo(explicitPickup)
        assertThat(fromExplicit.providedPickupPointIds).containsExactly("p-msg")

        val fromRuleAndDefault = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = null,
            explicitPointIds = emptyList(),
            cutoffAtEpochMillis = cutoff,
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = rule,
            effectiveDefaultPointIds = listOf("p-default-1", "p-default-2"),
            recentConfirmedSameSlot = history,
            zoneId = zone,
        )
        assertThat(fromRuleAndDefault.pickupAtEpochMillis).isEqualTo(epochMillis(dec14, 12, 0))
        assertThat(fromRuleAndDefault.providedPickupPointIds)
            .containsExactly("p-default-1", "p-default-2").inOrder()

        val fromHistory = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = null,
            explicitPointIds = emptyList(),
            cutoffAtEpochMillis = cutoff,
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = null,
            effectiveDefaultPointIds = emptyList(),
            recentConfirmedSameSlot = history,
            zoneId = zone,
        )
        assertThat(fromHistory.pickupAtEpochMillis).isEqualTo(epochMillis(dec14, 12, 30))
        assertThat(fromHistory.providedPickupPointIds).containsExactly("p-hist")

        // Anti-inversion guard: fallback candidate < cutoffAt is discarded.
        // A later historical 12:30 pickup must not mask an invalid 12:00 rule.
        val lateCutoff = epochMillis(dec14, 12, 15)
        val discarded = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = null,
            explicitPointIds = emptyList(),
            cutoffAtEpochMillis = lateCutoff,
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = rule,
            effectiveDefaultPointIds = emptyList(),
            recentConfirmedSameSlot = history,
            zoneId = zone,
        )
        assertThat(discarded.pickupAtEpochMillis).isNull()
    }

    @Test
    fun pureResolver_exactCutoffBoundary_equalAllowedAndOneMillisBeforeRejected() {
        val cutoff = epochMillis(dec14, 12, 0)

        val equalAllowed = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = cutoff,
            explicitPointIds = emptyList(),
            cutoffAtEpochMillis = cutoff,
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = null,
            effectiveDefaultPointIds = emptyList(),
            recentConfirmedSameSlot = emptyList(),
            zoneId = zone,
        )
        assertThat(equalAllowed.pickupAtEpochMillis).isEqualTo(cutoff)

        val oneMillisBeforeRejected = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = cutoff - 1L,
            explicitPointIds = emptyList(),
            cutoffAtEpochMillis = cutoff,
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = null,
            effectiveDefaultPointIds = emptyList(),
            recentConfirmedSameSlot = emptyList(),
            zoneId = zone,
        )
        assertThat(oneMillisBeforeRejected.pickupAtEpochMillis).isNull()
    }

    @Test
    fun pureResolver_rejectsDawnAndCrossSlotPickup_andSkipsInvertedHistory() {
        val lunchCutoff = epochMillis(dec14, 11, 30)

        // 午餐取餐晚于 15:00：显式倒挂取餐被硬拦截。
        val lateLunch = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = epochMillis(dec14, 16, 20),
            explicitPointIds = emptyList(),
            cutoffAtEpochMillis = lunchCutoff,
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = null,
            effectiveDefaultPointIds = emptyList(),
            recentConfirmedSameSlot = emptyList(),
            zoneId = zone,
            mealSlot = CampusMealSlot.LUNCH,
        )
        assertThat(lateLunch.pickupAtEpochMillis).isNull()

        // 晚餐取餐早于 12:00：显式倒挂取餐被硬拦截。
        val morningDinner = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = epochMillis(dec14, 10, 30),
            explicitPointIds = emptyList(),
            cutoffAtEpochMillis = epochMillis(dec14, 17, 0),
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = null,
            effectiveDefaultPointIds = emptyList(),
            recentConfirmedSameSlot = emptyList(),
            zoneId = zone,
            mealSlot = CampusMealSlot.DINNER,
        )
        assertThat(morningDinner.pickupAtEpochMillis).isNull()

        // 无凌晨 / 半夜语境的 04:30 取餐：硬拦截。
        val dawn = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = epochMillis(dec14, 4, 30),
            explicitPointIds = emptyList(),
            cutoffAtEpochMillis = lunchCutoff,
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = null,
            effectiveDefaultPointIds = emptyList(),
            recentConfirmedSameSlot = emptyList(),
            zoneId = zone,
            mealSlot = CampusMealSlot.LUNCH,
        )
        assertThat(dawn.pickupAtEpochMillis).isNull()

        // 历史模板沿用：午餐历史 16:20 倒挂被跳过，无其他候选时留空，不据此估算截单。
        val invertedHistory = listOf(
            sampleActivity("h-inverted", pickupAt = epochMillis(dec14.minusDays(1), 16, 20)),
        )
        val fromInvertedHistory = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = null,
            explicitPointIds = emptyList(),
            cutoffAtEpochMillis = lunchCutoff,
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = null,
            effectiveDefaultPointIds = emptyList(),
            recentConfirmedSameSlot = invertedHistory,
            zoneId = zone,
            mealSlot = CampusMealSlot.LUNCH,
        )
        assertThat(fromInvertedHistory.pickupAtEpochMillis).isNull()

        // 预订窗口规则取餐倒挂：规则候选被拒，回落到历史有效时刻。
        val lateRule = BookingWindowRule(
            id = "r-late",
            slot = CampusMealSlot.LUNCH,
            openMinuteOfDay = 9 * 60,
            cutoffMinuteOfDay = 11 * 60 + 30,
            pickupMinuteOfDay = 16 * 60 + 30,
        )
        val validHistory = listOf(
            sampleActivity("h-ok", pickupAt = epochMillis(dec14.minusDays(1), 12, 30)),
        )
        val ruleRejectedFallsBack = GroupBuyAutofillResolver.resolve(
            explicitPickupAt = null,
            explicitPointIds = emptyList(),
            cutoffAtEpochMillis = lunchCutoff,
            mealDateEpochDay = dec14.toEpochDay(),
            matchedRule = lateRule,
            effectiveDefaultPointIds = emptyList(),
            recentConfirmedSameSlot = validHistory,
            zoneId = zone,
            mealSlot = CampusMealSlot.LUNCH,
        )
        assertThat(ruleRejectedFallsBack.pickupAtEpochMillis).isEqualTo(epochMillis(dec14, 12, 30))
    }

    @Test
    fun hostedBatch_mixedEndedCancelledPendingActivities_filtersOpenAndRecentAndIsolatesNotes() = runTest {
        val id = configureLunch(ParseMode.AI_HOSTED)
        val yesterday = dec14.minusDays(1)
        // 1) ENDED via past pickup (isClosed = false) -> excluded from openActivities, included in recentConfirmed.
        val endedByPickup = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = id,
                mealDateEpochDay = yesterday.toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
                openAtEpochMillis = epochMillis(yesterday, 9, 0),
                cutoffAtEpochMillis = epochMillis(yesterday, 11, 0),
                pickupAtEpochMillis = epochMillis(yesterday, 12, 15),
                summary = "昨日已取餐午场",
                providedPickupPointIds = listOf("gate"),
            ),
        )
        // 2) CANCELLED/SKIPPED -> excluded from both openActivities and recentConfirmed.
        val skipped = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = id,
                mealDateEpochDay = dec14.minusDays(2).toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
                openAtEpochMillis = epochMillis(dec14.minusDays(2), 9, 0),
                cutoffAtEpochMillis = epochMillis(dec14.minusDays(2), 11, 0),
                pickupAtEpochMillis = epochMillis(dec14.minusDays(2), 12, 25),
                disposition = GroupBuyDisposition.SKIPPED,
                summary = "前日已跳过午场",
            ),
        )
        // 3) PENDING_VERIFICATION -> kept in openActivities, excluded from recentConfirmed.
        val pendingVerify = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = id,
                mealDateEpochDay = dec14.toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
                summary = "待核实午场",
                autoCaptured = true,
                pendingVerification = true,
            ),
        )
        val transport = FakeL2Transport(
            Result.success(
                """{"choices":[{"message":{"content":"{\"actions\":[{\"action\":\"SKIP\"}]}"}}]}""",
            ),
        )
        service(transport).ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "幸福小院群",
                current = listOf(HostedBatchMessage("m1", "午餐开团接龙啦", clock.nowEpochMillis(), null, false)),
                history = emptyList(),
            ),
        )
        val outbound = transport.requests.single().userText
        val openSection = outbound.substringAfter("进行中活动：").substringBefore("同店近期已确认活动")
        assertThat(openSection).contains(pendingVerify.id)
        assertThat(openSection).doesNotContain(endedByPickup.id)
        assertThat(openSection).doesNotContain(skipped.id)

        val recentSection = outbound.substringAfter("同店近期已确认活动（仅供参考）：")
        assertThat(recentSection).contains("12:15")
        assertThat(recentSection).doesNotContain("12:25")
        assertThat(recentSection).doesNotContain("待核实午场")
        assertThat(outbound).doesNotContain("私人口味偏好不外发")
    }

    @Test
    fun localLateCutoff_doesNotInvertOpenAfterCutoff_andCrossSlotDoesNotUseLunchWindow() = runTest {
        configureLunch(ParseMode.LOCAL_ONLY)
        val capture = service()

        // Late cutoff: now is 11:30, message says 11:00 cutoff -> openAt must not be > cutoffAt.
        clock.setMillis(epochMillis(dec14, 11, 30))
        val lateOut = capture.ingestNotification(
            groupKey = "幸福小院群",
            messageId = "m-late",
            text = "今天午餐 11:00 截单，12:10 取餐",
            epochMillis = clock.nowEpochMillis(),
        )
        assertThat(lateOut).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val lateAct = (lateOut as GroupBuyCaptureOutcome.AutoPromoted).activities.single()
        assertThat(lateAct.cutoffAtEpochMillis).isEqualTo(epochMillis(dec14, 11, 0))
        if (lateAct.openAtEpochMillis != null) {
            assertThat(lateAct.openAtEpochMillis!!).isAtMost(lateAct.cutoffAtEpochMillis!!)
        }

        // Cross-slot message ("明天晚餐开团接龙啦") with only LUNCH rule configured -> DINNER without LUNCH times.
        // Advance clock forward past the 90s MessageAggregator window (do not move clock backwards on same groupKey).
        clock.advanceByMillis(2 * 60_000L)
        val dinnerOut = capture.ingestNotification(
            groupKey = "幸福小院群",
            messageId = "m-dinner",
            text = "明天晚餐开团接龙啦",
            epochMillis = clock.nowEpochMillis(),
        )
        assertThat(dinnerOut).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val dinnerAct = (dinnerOut as GroupBuyCaptureOutcome.AutoPromoted).activities.single()
        assertThat(dinnerAct.mealSlot).isEqualTo(CampusMealSlot.DINNER)
        assertThat(dinnerAct.pickupAtEpochMillis).isNull()
    }

    @Test
    fun hostedBatch_datelessOpenClauseFollowedByDinnerClause_infersDinnerHistoryNotLunchRule() = runTest {
        val id = configureLunch(ParseMode.AI_HOSTED)
        val yesterday = dec14.minusDays(1)
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = id,
                mealDateEpochDay = yesterday.toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
                openAtEpochMillis = epochMillis(yesterday, 9, 0),
                cutoffAtEpochMillis = epochMillis(yesterday, 11, 0),
                pickupAtEpochMillis = epochMillis(yesterday, 12, 10),
                summary = "昨日午场",
            ),
        )
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = id,
                mealDateEpochDay = yesterday.toEpochDay(),
                mealSlot = CampusMealSlot.DINNER,
                openAtEpochMillis = epochMillis(yesterday, 14, 0),
                cutoffAtEpochMillis = epochMillis(yesterday, 16, 30),
                pickupAtEpochMillis = epochMillis(yesterday, 17, 45),
                summary = "昨日晚场",
            ),
        )
        val transport = FakeL2Transport(
            Result.success(
                """{"choices":[{"message":{"content":"{\"actions\":[{\"action\":\"SKIP\"}]}"}}]}""",
            ),
        )
        service(transport).ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "幸福小院群",
                current = listOf(HostedBatchMessage("m1", "明天开团啦，晚餐 17:30 取餐", clock.nowEpochMillis(), null, false)),
                history = emptyList(),
            ),
        )
        val outbound = transport.requests.single().userText
        val recentSection = outbound.substringAfter("同店近期已确认活动（仅供参考）：")
        assertThat(recentSection).contains("17:45")
        assertThat(recentSection).doesNotContain("12:10")
    }

    @Test
    fun hostedBatch_unvalidatedPickupPointId_resolvesByNameOrFallsBackWithoutFkError_andCutoffOnlyIsBookable() = runTest {
        configureLunch(ParseMode.AI_HOSTED)

        // 1) 模型将取餐点名称（而非 id）填入 pickupPointId，且仅提供 cutoffAt（无 openAt/pickupAt）
        val nameAsIdTransport = FakeL2Transport(
            Result.success(
                """{"choices":[{"message":{"content":"{\"actions\":[{\"action\":\"CREATE\",\"supplyMode\":\"CAMPUS_GROUP_MEAL\",\"cutoffAt\":\"2026-12-14 11:00\",\"pickupPointId\":\"广工南门\",\"summary\":\"今日午场南门团\"}]}"}}]}""",
            ),
        )
        val nameOutcome = service(nameAsIdTransport).ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "幸福小院群",
                current = listOf(HostedBatchMessage("m1", "今天午餐 11:00 截单", clock.nowEpochMillis(), null, false)),
                history = emptyList(),
            ),
        )
        assertThat(nameOutcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val firstSaved = groupBuys.observeActivities().first().single { it.summary == "今日午场南门团" }
        assertThat(firstSaved.pickupPointId).isEqualTo("gate")
        assertThat(firstSaved.providedPickupPointIds).containsExactly("gate")
        assertThat(firstSaved.pickupAtEpochMillis).isEqualTo(epochMillis(dec14, 12, 5))
        assertThat(firstSaved.bookingState).isEqualTo(BookingState.ACCEPTING)
        assertThat(ActivityStageRules.derive(firstSaved, clock.nowEpochMillis(), zone))
            .isEqualTo(ActivityStage.BOOKABLE)

        // 2) 模型幻觉生成不存在的 pickupPointId（且原文无匹配取餐点）→ 不触发外键崩溃，回退商家默认取餐点
        val hallucinatedIdTransport = FakeL2Transport(
            Result.success(
                """{"choices":[{"message":{"content":"{\"actions\":[{\"action\":\"CREATE\",\"supplyMode\":\"CAMPUS_GROUP_MEAL\",\"cutoffAt\":\"2026-12-15 11:00\",\"pickupPointId\":\"hallucinated-nonexistent-point\",\"pickupPointRaw\":\"未知地点\",\"summary\":\"明日午场默认点\"}]}"}}]}""",
            ),
        )
        val fallbackOutcome = service(hallucinatedIdTransport).ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "幸福小院群",
                current = listOf(HostedBatchMessage("m2", "明天午餐 11:00 截单", clock.nowEpochMillis(), null, false)),
                history = emptyList(),
            ),
        )
        assertThat(fallbackOutcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val secondSaved = groupBuys.observeActivities().first().single { it.summary == "明日午场默认点" }
        assertThat(secondSaved.pickupPointId).isEqualTo("gate")
        assertThat(secondSaved.providedPickupPointIds).containsExactly("gate", "hall").inOrder()
    }
}
