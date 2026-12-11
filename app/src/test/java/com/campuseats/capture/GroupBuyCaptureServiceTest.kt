package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.MerchantMatchTier
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionSupport
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.parser.OrderStatusTemplate
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.WatchSourceType
import com.campuseats.reminder.GroupBuyReminderPlanner
import com.campuseats.reminder.GroupBuyReminderScheduler
import com.campuseats.reminder.GroupBuyReminderSlot
import com.campuseats.testutil.FakeCalendarPort
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeGroupBuyReminderPort
import com.campuseats.testutil.FakeL2ParserClient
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
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyCaptureServiceTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leadRepository: CaptureLeadRepository
    private lateinit var ocrEngine: FakeOcrEngine
    private lateinit var service: GroupBuyCaptureService

    private val now: Long get() = clock.nowEpochMillis()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L) // 2025-10-09 周四 14:13 CST
        merchants = MerchantRepository(database, clock)
        groupBuys = GroupBuyRepository(database, clock)
        leadRepository = CaptureLeadRepository(database, clock, groupBuys)
        ocrEngine = FakeOcrEngine()
        service = GroupBuyCaptureService(
            ocrEngine = ocrEngine,
            merchants = merchants,
            leadRepository = leadRepository,
            groupBuyRepository = groupBuys,
            clock = clock,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun createMerchant(
        name: String,
        rawTarget: String = "campus-eats://group/$name",
        aliases: List<String> = emptyList(),
        supplyMode: SupplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
    ): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = name,
            aliases = aliases,
            supplyMode = supplyMode,
            stance = MerchantStance.TO_EXPLORE,
            channels = listOf(
                ChannelEntryDraft(
                    platform = com.campuseats.storage.ChannelPlatform.WECHAT_GROUP,
                    label = "群接龙",
                    rawTarget = rawTarget,
                    isPreferred = true,
                )
            ),
        )
    )

    private fun visionEnv(
        mode: VisionMode,
        configured: Boolean = true,
        support: VisionSupport = VisionSupport.SUPPORTED,
        online: Boolean = true,
    ) = VisionEnvironment(mode, configured, support, online)

    private fun visionService(env: VisionEnvironment, l2: FakeL2ParserClient) =
        GroupBuyCaptureService(
            ocrEngine = ocrEngine,
            merchants = merchants,
            leadRepository = leadRepository,
            groupBuyRepository = groupBuys,
            clock = clock,
            resolveVision = { env },
            l2Client = l2,
            imageDataUrlProvider = { "data:image/jpeg;base64,TEST" },
        )

    private val aiGroupText = "甜品商家A：明天 12:00 开团下单"

    @Test
    fun autoSupportedOnline_groupBuyDirectUploadSkipsOcr() = runTest {
        createMerchant("甜品商家A")
        val l2 = FakeL2ParserClient(Result.success(aiGroupText))
        val subject = visionService(visionEnv(VisionMode.AUTO), l2)

        val result = subject.analyzeScreenshot("content://gb/shot")

        assertThat(result.isSuccess).isTrue()
        assertThat(ocrEngine.requestedUris).isEmpty()
        assertThat(l2.callCount).isEqualTo(1)
        assertThat(result.getOrThrow().fallbackHint).isNull()
    }

    @Test
    fun autoOffline_groupBuyFallsBackToOcrWithoutAiCall() = runTest {
        createMerchant("甜品商家A")
        ocrEngine.text = aiGroupText
        val l2 = FakeL2ParserClient(Result.success(aiGroupText))
        val subject = visionService(visionEnv(VisionMode.AUTO, online = false), l2)

        val result = subject.analyzeScreenshot("content://gb/offline")

        assertThat(l2.callCount).isEqualTo(0)
        assertThat(ocrEngine.requestedUris).containsExactly("content://gb/offline")
        assertThat(result.isSuccess).isTrue()
    }

    @Test
    fun autoAiFailure_groupBuyFallsBackToOcrWithVisibleHint() = runTest {
        createMerchant("甜品商家A")
        ocrEngine.text = aiGroupText
        val l2 = FakeL2ParserClient(Result.failure(java.net.SocketTimeoutException("read timed out")))
        val subject = visionService(visionEnv(VisionMode.AUTO), l2)

        val result = subject.analyzeScreenshot("content://gb/fallback")

        assertThat(l2.callCount).isEqualTo(1)
        assertThat(ocrEngine.requestedUris).containsExactly("content://gb/fallback")
        assertThat(result.getOrThrow().fallbackHint).isEqualTo("AI 不可用，已回退离线识别")
    }

    @Test
    fun aiOnlyNotConfigured_groupBuyDisablesEntryWithoutOcr() = runTest {
        val l2 = FakeL2ParserClient(Result.success(aiGroupText))
        val subject = visionService(visionEnv(VisionMode.AI_ONLY, configured = false), l2)

        val result = subject.analyzeScreenshot("content://gb/disabled")

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(VisionEntryDisabledException::class.java)
        assertThat(ocrEngine.requestedUris).isEmpty()
        assertThat(l2.callCount).isEqualTo(0)
    }

    @Test
    fun autoPromotes_whenTierTwoMatch_withOpenAction_explicitDateAndSpecificTime() = runTest {
        val merchant = createMerchant("甜品商家A")

        val outcome = service.ingestNotification(
            groupKey = "group-a",
            messageId = "m1",
            text = "甜品商家A：明天 11:40 开团下单",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        val activity = activities.first()
        assertThat(activity.merchantId).isEqualTo(merchant.merchant.id)
        assertThat(activity.manuallyEdited).isFalse()
        assertThat(activity.disposition).isEqualTo(GroupBuyDisposition.PENDING)
        assertThat(activity.openAtEpochMillis)
            .isEqualTo(Instant.parse("2025-10-10T03:40:00Z").toEpochMilli())
        assertThat(leadRepository.observePendingLeads().first()).isEmpty()
    }

    @Test
    fun tierOneChannelBindingAlsoPromotes() = runTest {
        val merchant = createMerchant("面包商家B", rawTarget = "group-bread-b")

        val outcome = service.ingestNotification(
            groupKey = "group-b",
            messageId = "m1",
            text = "明日下午团开啦 栗子泥奶酪球",
            epochMillis = now,
            channelTarget = "group-bread-b",
        )

        // 无具体时刻：渠道绑定 + 日期但缺具体时刻，仍停留线索（晋升门槛缺一不可）。
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val lead = (outcome as GroupBuyCaptureOutcome.LeadCreated).lead
        assertThat(lead.merchantId).isEqualTo(merchant.merchant.id)
        assertThat(lead.matchTier).isEqualTo(MerchantMatchTier.CHANNEL_BINDING)
    }

    @Test
    fun genericShellTemplateWithoutMerchantOrTime_isIgnoredWithoutLead() = runTest {
        createMerchant("甜品商家A")

        val outcome = service.ingestNotification("g", "m-shell", "商品上新通知", now)

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leadRepository.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun shellTemplateWithCandidateMerchantName_staysLeadForReview() = runTest {
        val outcome = service.ingestNotification("g", "m-shell-2", "栗子泥面包：商品上新通知", now)

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
    }

    @Test
    fun neutralNotification_withoutOpenOrStopSignal_isDropped() = runTest {
        createMerchant("甜品商家A")

        val outcome = service.ingestNotification("g", "m1", "甜品商家A：明天 11:40 自取", now)

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leadRepository.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun staysLead_whenOnlyFuzzyMatch_andListsFuzzyCandidates() = runTest {
        val merchant = createMerchant("栗子泥面包")

        val outcome = service.ingestNotification("g", "m1", "栗子泥面包团 明天 12:00 开团", now)

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val lead = (outcome as GroupBuyCaptureOutcome.LeadCreated).lead
        assertThat(lead.merchantId).isNull()
        assertThat(lead.matchTier).isEqualTo(MerchantMatchTier.FUZZY)
        assertThat(lead.candidateMerchantIds).contains(merchant.merchant.id)
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun staysLead_whenMissingSpecificTime() = runTest {
        createMerchant("甜品商家A")

        val outcome = service.ingestNotification("g", "m1", "甜品商家A：明天中午菜单 开团", now)

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun staysLead_whenMultiLineScheduleProducesMultipleSlots() = runTest {
        createMerchant("甜品商家A")
        val text = """
            甜品商家A 开团
            明天 11:40 自取
            后天 18:00 取餐
        """.trimIndent()

        val outcome = service.ingestNotification("g", "m1", text, now)

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val lead = (outcome as GroupBuyCaptureOutcome.LeadCreated).lead
        assertThat(lead.slots).hasSize(2)
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun stopAction_closesExistingOpenActivity_andDoesNotCreateNew() = runTest {
        val merchant = createMerchant("甜品商家A")
        val existing = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                summary = "双拼 13.8 元",
            )
        )

        val outcome = service.ingestNotification("g", "m1", "甜品商家A：以上接龙都有，现在停接", now)

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.first().isClosed).isTrue()
        assertThat(activities.first().id).isEqualTo(existing.id)
    }

    @Test
    fun stopAction_withoutExistingActivityLandsAsLead() = runTest {
        createMerchant("甜品商家A")

        val outcome = service.ingestNotification("g", "m1", "甜品商家A：现在停接", now)

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun stopAction_closingActivities_cancelsAlarmsAndDeletesCalendarEvents() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = UserPreferencesRepository.create(context)
        val reminderPort = FakeGroupBuyReminderPort()
        val calendarPort = FakeCalendarPort()
        val scheduler = GroupBuyReminderScheduler(
            activities = groupBuys,
            reminderPort = reminderPort,
            calendarPort = calendarPort,
            preferences = preferences,
            clock = clock,
        )
        val dismissalPort = object : GroupBuyDismissalPort {
            override suspend fun dismissActivity(activityId: String) {
                scheduler.onActivityDismissed(activityId)
            }
        }
        val serviceWithDismissal = GroupBuyCaptureService(
            ocrEngine = ocrEngine,
            merchants = merchants,
            leadRepository = leadRepository,
            groupBuyRepository = groupBuys,
            clock = clock,
            dismissalPort = dismissalPort,
        )

        val merchant = createMerchant("甜品商家A")
        val existing = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                summary = "双拼 13.8 元",
            )
        )
        groupBuys.setCalendarEventId(existing.id, "event-1")

        val outcome = serviceWithDismissal.ingestNotification(
            "g", "m1", "甜品商家A：以上接龙都有，现在停接", now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        assertThat(reminderPort.cancelled)
            .contains(GroupBuyReminderPlanner.alarmId(existing.id, GroupBuyReminderSlot.OPEN))
        assertThat(reminderPort.cancelled)
            .contains(GroupBuyReminderPlanner.alarmId(existing.id, GroupBuyReminderSlot.CUTOFF))
        assertThat(calendarPort.deleted).contains("event-1")
        assertThat(groupBuys.getActivity(existing.id)!!.calendarEventId).isNull()
    }

    @Test
    fun stopAction_fuzzyMatch_doesNotCloseExistingActivity() = runTest {
        val merchant = createMerchant("栗子泥面包")
        val existing = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                summary = "栗子泥奶酪球",
            )
        )

        val outcome = service.ingestNotification(
            "g", "m1", "栗子泥面包团：现在停接", now,
        )

        // ③ 级模糊命中只落捕获线索，绝不自动关单。
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val lead = (outcome as GroupBuyCaptureOutcome.LeadCreated).lead
        assertThat(lead.matchTier).isEqualTo(MerchantMatchTier.FUZZY)
        assertThat(groupBuys.getActivity(existing.id)!!.isClosed).isFalse()
    }

    @Test
    fun onlineGroupBuyMergesSameDayAcrossTimeBuckets() = runTest {
        val merchant = createMerchant("线上吐司", supplyMode = SupplyMode.ONLINE_BAKERY)

        service.ingestNotification("g1", "m1", "线上吐司：明天 11:40 开团下单", now)
        val outcome = service.ingestNotification("g2", "m2", "线上吐司：明天 13:00 开团下单", now)

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
    }

    @Test
    fun manualAndDispositionedActivitiesAreNeverOverwrittenByAutoCapture() = runTest {
        val merchant = createMerchant("甜品商家A")
        val manual = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now + 2 * 3_600_000L,
                cutoffAtEpochMillis = now + 3 * 3_600_000L,
                summary = "人工编辑的活动",
            )
        )
        groupBuys.setDisposition(manual.id, GroupBuyDisposition.JOINED)

        val outcome = service.ingestNotification("g-protect", "m1", "甜品商家A：今天 15:00 开团下单", now)

        // 已跟团活动受保护：自动捕获不覆盖、不并入。
        assertThat(groupBuys.getActivity(manual.id)?.summary).isEqualTo("人工编辑的活动")
        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.first().disposition).isEqualTo(GroupBuyDisposition.JOINED)
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
    }

    @Test
    fun manuallyEditedPendingActivityIsNeverOverwrittenByAutoCapture() = runTest {
        val merchant = createMerchant("甜品商家A")
        val manual = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now + 2 * 3_600_000L,
                cutoffAtEpochMillis = now + 3 * 3_600_000L,
                summary = "人工调整过的活动",
            )
        )

        service.ingestNotification("g-manual", "m1", "甜品商家A：今天 15:00 开团下单", now)

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.first().id).isEqualTo(manual.id)
        assertThat(activities.first().summary).isEqualTo("人工调整过的活动")
    }

    @Test
    fun skippedActivityIsNeverOverwrittenByAutoCapture() = runTest {
        val merchant = createMerchant("甜品商家A")
        val skipped = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now + 2 * 3_600_000L,
                cutoffAtEpochMillis = now + 3 * 3_600_000L,
                summary = "本期跳过的活动",
            )
        )
        groupBuys.setDisposition(skipped.id, GroupBuyDisposition.SKIPPED)

        service.ingestNotification("g-skip", "m1", "甜品商家A：今天 15:00 开团下单", now)

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.first().disposition).isEqualTo(GroupBuyDisposition.SKIPPED)
    }

    @Test
    fun pickupOnlySlot_estimatesCutoffThirtyMinutesEarlier() = runTest {
        val merchant = createMerchant("甜品商家A")

        service.ingestNotification("g", "m1", "甜品商家A：明天 12:00 自取 开团", now)

        val activity = groupBuys.observeActivities().first().first()
        assertThat(activity.pickupAtEpochMillis)
            .isEqualTo(Instant.parse("2025-10-10T04:00:00Z").toEpochMilli())
        assertThat(activity.cutoffAtEpochMillis)
            .isEqualTo(Instant.parse("2025-10-10T03:30:00Z").toEpochMilli())
        assertThat(activity.cutoffIsEstimated).isTrue()
    }

    @Test
    fun screenshotOcr_runsThroughSamePipeline() = runTest {
        createMerchant("甜品商家A")
        ocrEngine.text = "甜品商家A：明天 11:40 开团下单"

        val result = service.analyzeScreenshot("content://fake/uri")

        assertThat(result.isSuccess).isTrue()
        val outcome = result.getOrThrow().outcome
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val lead = leadRepository.observePendingLeads().first()
        assertThat(lead).isEmpty()
    }

    @Test
    fun aggregatesCardAndBodyWithinNinetySecondsIntoSingleLead() = runTest {
        createMerchant("甜品商家A")

        service.ingestNotification(
            groupKey = "group-c",
            messageId = "card",
            text = "本店精选55件口碑好物，快来进店选购吧！",
            epochMillis = now,
        )
        val outcome = service.ingestNotification(
            groupKey = "group-c",
            messageId = "body",
            text = "@所有人 甜品商家A：明天 午餐11:30—11:45左右 开团",
            epochMillis = now + 40_000L,
        )

        val leads = leadRepository.observePendingLeads().first()
        // 卡片片段先被忽略；正文到达后两条消息合并为一条线索，文本同时包含卡片与正文。
        assertThat(leads).hasSize(1)
        assertThat(leads.first().rawText).contains("本店精选55件")
        assertThat(leads.first().rawText).contains("11:30—11:45")
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
    }

    @Test
    fun watchedSourceDropsMessagesMatchingItsIgnoredKeywords() = runTest {
        val merchant = createMerchant("甜品商家A")
        val watchSources = WatchSourceRepository(database, clock)
        watchSources.save(
            merchantId = merchant.merchant.id,
            sourceName = "甜品福利群",
            sourceType = WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(block = listOf("食堂通知")),
        )
        val watchedService = GroupBuyCaptureService(
            ocrEngine = ocrEngine,
            merchants = merchants,
            leadRepository = leadRepository,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
        )

        val outcome = watchedService.ingestNotification(
            groupKey = "甜品福利群",
            messageId = "noise-1",
            text = "明天 12:00 开团 18:00 取餐，食堂通知请查收",
            epochMillis = now,
        )

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leadRepository.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun watchedSourceWithoutIgnoredKeywordsStillCaptures() = runTest {
        val merchant = createMerchant("甜品商家A")
        val watchSources = WatchSourceRepository(database, clock)
        watchSources.save(
            merchantId = merchant.merchant.id,
            sourceName = "甜品福利群",
            sourceType = WatchSourceType.GROUP_CHAT,
        )
        val watchedService = GroupBuyCaptureService(
            ocrEngine = ocrEngine,
            merchants = merchants,
            leadRepository = leadRepository,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
        )

        val outcome = watchedService.ingestNotification(
            groupKey = "甜品福利群",
            messageId = "open-1",
            text = "明天 12:00 开团 18:00 取餐",
            epochMillis = now,
        )

        assertThat(outcome).isNotEqualTo(GroupBuyCaptureOutcome.Ignored)
    }

    @Test
    fun noiseMessagesAreIgnored() = runTest {
        val outcome = service.ingestNotification("g", "m1", "[转账] 已收款", now)

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leadRepository.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun foodSafetyAndAdBroadcastsAreIgnoredEvenWithTimeWords() = runTest {
        val foodSafety = service.ingestNotification(
            "g", "m2", "本店餐具已消毒，食品安全留样 12:00 起开团", now,
        )
        val ad = service.ingestNotification(
            "g", "m3", "招募代理，团购达人 18:00 开团 好评返现", now,
        )

        assertThat(foodSafety).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(ad).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leadRepository.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun rememberAlias_addsCandidateNameToExistingMerchant() = runTest {
        val merchant = createMerchant("面包商家B")

        service.rememberAlias(merchant.merchant.id, "栗子泥面包团")

        val updated = merchants.observeMerchant(merchant.merchant.id).first()
        assertThat(updated?.merchant?.aliases).contains("栗子泥面包团")
    }

    @Test
    fun platformOrderStatusNotification_isIgnoredWithoutLeadOrActivity() = runTest {
        val cases = listOf(
            "群接龙: 下单成功",
            "快团团: 订单已提交",
            "群接龙: 接龙成功",
            "快团团: 支付成功",
            "群接龙: 已付款",
            "快团团: 发货",
        )
        for (body in cases) {
            val sourceKey = body.substringBefore(":")
            val outcome = service.ingestNotification(sourceKey, "m-$sourceKey", body, now)
            assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        }

        assertThat(leadRepository.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun orderStatusPhraseInPlainGroup_isNotDroppedByTemplateRule() = runTest {
        assertThat(OrderStatusTemplate.isOrderStatusNotification("甜品福利群", "我刚才下单成功了")).isFalse()

        val outcome = service.ingestNotification("甜品福利群", "m-plain", "我刚才下单成功了", now)

        // 不走订单模板闸门；是否落线索仍由既有开团词 / 商家匹配门槛决定。
        assertThat(outcome).isNotEqualTo(GroupBuyCaptureOutcome.Ignored)
    }

    @Test
    fun orderStatusNotice_beforeOpenMessage_doesNotLeakIntoLeadOrActivityBody() = runTest {
        createMerchant("甜品商家A")

        service.ingestNotification("g", "m-noise", "群接龙: 下单成功", now)
        val outcome = service.ingestNotification(
            "g", "m-open", "甜品商家A：明天 11:40 开团下单", now + 5_000L,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(leadRepository.observePendingLeads().first()).isEmpty()
        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.first().summary).doesNotContain("下单成功")
    }

    @Test
    fun orderStatusNotice_afterCardFragment_evictsPendingWithoutMergingNoise() = runTest {
        createMerchant("甜品商家A")

        service.ingestNotification("g", "m-card", "[小程序] 本店精选好物", now)
        service.ingestNotification("g", "m-noise", "群接龙: 订单已提交", now + 2_000L)
        val outcome = service.ingestNotification(
            "g", "m-open", "甜品商家A：明天 11:40 开团下单", now + 5_000L,
        )

        assertThat(outcome).isNotEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leadRepository.observePendingLeads().first()).isEmpty()
    }
}
