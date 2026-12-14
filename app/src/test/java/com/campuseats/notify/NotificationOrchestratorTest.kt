package com.campuseats.notify

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.capture.CaptureAlert
import com.campuseats.capture.CaptureAlertPort
import com.campuseats.capture.GroupBuyActivitySavePort
import com.campuseats.capture.GroupBuyCaptureOutcome
import com.campuseats.capture.GroupBuyCaptureService
import com.campuseats.capture.GroupBuyDismissalPort
import com.campuseats.capture.NoOpCaptureAlertPort
import com.campuseats.capture.NoOpGroupBuyActivitySavePort
import com.campuseats.capture.StopClosureLocatability
import com.campuseats.parser.LocalKeywordCategory
import com.campuseats.parser.ParseMode
import com.campuseats.parser.TriggerAttachmentKind
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.BookingState
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureAuditLogRepository
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MealBookingWindow
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TimeSource
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.FakeOcrEngine
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/**
 * 端到端捕获闭环：薄通知端口 Fake + 真实 Room 内存库 + FakeClock。
 * 覆盖免白名单默认捕获、私聊静默丢弃、屏蔽来源、捕获日志边界与「绝不清通知」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationOrchestratorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var auditRepository: CaptureAuditLogRepository
    private lateinit var prefsScope: CoroutineScope
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var sink: GroupBuyCaptureService
    private lateinit var orchestrator: NotificationCaptureOrchestrator

    private val now: Long get() = clock.nowEpochMillis()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        groupBuys = GroupBuyRepository(database, clock)
        leads = CaptureLeadRepository(database, clock, groupBuys)
        watchSources = WatchSourceRepository(database, clock)
        auditRepository = CaptureAuditLogRepository(database, clock)

        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("notify_prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "prefs.preferences_pb").toOkioPath() },
            ),
            scope = prefsScope,
        )
        preferences = UserPreferencesRepository(dataStore, clock)

        sink = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            globalKeywordsProvider = { preferences.observePreferences().first().globalKeywords },
            watchSources = watchSources,
        )
        orchestrator = NotificationCaptureOrchestrator(
            sink = sink,
            auditRepository = auditRepository,
            preferences = preferences,
        )
    }

    @After
    fun tearDown() {
        prefsScope.cancel()
        database.close()
    }

    private suspend fun createMerchant(name: String = "甜品商家A") = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
            stance = MerchantStance.TO_EXPLORE,
            channels = listOf(
                ChannelEntryDraft(
                    platform = com.campuseats.storage.ChannelPlatform.WECHAT_GROUP,
                    label = "群接龙",
                    rawTarget = "campus-eats://group/$name",
                    isPreferred = true,
                )
            ),
        )
    )

    private fun snap(
        packageName: String = "com.tencent.mm",
        channelId: String? = "message_channel_1751631527047",
        category: String? = "msg",
        title: String? = "甜品团",
        text: String,
        expandedText: String? = null,
        id: Int = 1,
        tag: String? = null,
    ) = NotificationSnapshot(
        packageName = packageName,
        channelId = channelId,
        category = category,
        title = title,
        text = text,
        expandedText = expandedText,
        key = "0|$packageName|$id|null|10001",
        tag = tag,
        id = id,
        postTimeMillis = now,
    )

    @Test
    fun defaultCapture_withoutWhitelist_leavesSilentLeadAndLogsLeadSource() = runTest {
        createMerchant()

        val result = orchestrator.handle(snap(text = "甜品商家A：明天 11:40 开团下单", id = 7))

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val lead = result.outcome as GroupBuyCaptureOutcome.LeadCreated
        assertThat(lead.silent).isTrue()
        val logs = auditRepository.observeLogs().first()
        assertThat(logs).hasSize(1)
        val log = logs.first()
        assertThat(log.sourceName).isEqualTo(NotifySource.WECHAT_GROUP.name)
        assertThat(log.title).isEqualTo("甜品团")
        assertThat(log.activityId).isNull()
        assertThat(log.leadId).isNotNull()
    }

    @Test
    fun shellTemplateNotification_isDroppedWithoutLeadOrAuditLog() = runTest {
        createMerchant()

        val result = orchestrator.handle(snap(text = "商品上新通知", id = 11))

        assertThat(result.outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(auditRepository.observeLogs().first()).isEmpty()
    }

    @Test
    fun expandedTextCarryingRealGroupBuy_isParsedFromLongerExpandedBody() = runTest {
        createMerchant()

        val result = orchestrator.handle(
            snap(
                text = "商品上新通知",
                expandedText = "甜品商家A：明天 11:40 开团下单",
                id = 12,
            )
        )

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val lead = (result.outcome as GroupBuyCaptureOutcome.LeadCreated).lead
        assertThat(lead.slots).isNotEmpty()
    }

    @Test
    fun shorterExpandedText_fallsBackToBasicSummary() = runTest {
        createMerchant()

        val result = orchestrator.handle(
            snap(
                text = "甜品商家A：明天 11:40 开团下单",
                expandedText = "上新通知",
                id = 13,
            )
        )

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
    }

    @Test
    fun privateChatWithoutGroupBuySignal_isDroppedWithoutLeadOrAuditLog() = runTest {
        createMerchant()

        val result = orchestrator.handle(snap(text = "妈：明天 11:40 回家吃饭"))

        assertThat(result.outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(auditRepository.observeLogs().first()).isEmpty()
    }

    @Test
    fun nonTargetPackage_isDroppedWithoutAuditLog() = runTest {
        val result = orchestrator.handle(
            snap(packageName = "com.some.chat.app", title = "闲聊", text = "明天 11:40 开团")
        )

        assertThat((result.decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.UNKNOWN_PACKAGE)
        assertThat(auditRepository.observeLogs().first()).isEmpty()
    }

    @Test
    fun ignoredSource_isDropped_untilRestored() = runTest {
        createMerchant()
        preferences.addIgnoredSource("甜品团")

        val blocked = orchestrator.handle(snap(text = "甜品商家A：明天 11:40 开团下单"))

        assertThat((blocked.decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.IGNORED_SOURCE)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(auditRepository.observeLogs().first()).isEmpty()

        preferences.removeIgnoredSource("甜品团")
        val restored = orchestrator.handle(snap(text = "甜品商家A：明天 11:40 开团下单", id = 2))

        assertThat(restored.outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
    }

    @Test
    fun voipChannel_isDroppedWithoutAuditLog() = runTest {
        val result = orchestrator.handle(
            snap(
                channelId = "voip_norify_channel_silent1751631527047",
                category = "call",
                title = "通话邀请",
                text = "语音通话",
            )
        )

        assertThat((result.decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.VOIP_CALL_CHANNEL)
        assertThat(auditRepository.observeLogs().first()).isEmpty()
    }

    @Test
    fun fulfillmentNotice_isDroppedWithoutAuditLog() = runTest {
        val result = orchestrator.handle(snap(text = "商家X: @所有人 到了"))

        assertThat((result.decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.FULFILLMENT_NOTICE)
        assertThat(auditRepository.observeLogs().first()).isEmpty()
    }

    @Test
    fun weidianOpsAndLogistics_areDroppedWithoutAuditLog() = runTest {
        val ops = orchestrator.handle(
            snap(
                packageName = "com.koudai.weidian.buyer",
                channelId = "mipush|com.koudai.weidian.buyer|default",
                title = "微店小游戏",
                text = "大包菜驾到！",
            )
        )
        assertThat((ops.decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.WEIDIAN_OPS_MESSAGE)

        val logistics = orchestrator.handle(
            snap(
                packageName = "com.koudai.weidian.buyer",
                channelId = "mipush|com.koudai.weidian.buyer|101688",
                title = "面包商家B",
                text = "面包商家B: 付款成功！你购买的面包",
            )
        )
        assertThat((logistics.decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.WEIDIAN_LOGISTICS)

        assertThat(auditRepository.observeLogs().first()).isEmpty()
    }

    @Test
    fun weidianMerchant_isCapturedByDefault() = runTest {
        createMerchant("面包商家B")

        val result = orchestrator.handle(
            snap(
                packageName = "com.koudai.weidian.buyer",
                channelId = "mipush|com.koudai.weidian.buyer|101688",
                category = null,
                title = "面包商家B",
                text = "面包商家B: 明天 12:00 开团",
            )
        )

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val log = auditRepository.observeLogs().first().first()
        assertThat(log.sourceName).isEqualTo(NotifySource.WEIDIAN.name)
        assertThat(log.title).isEqualTo("面包商家B")
    }

    @Test
    fun sinkThrows_recordsFailureWithoutBodyPreview() = runTest {
        val failingSink = object : NotificationCaptureSink {
            override suspend fun ingestNotification(
                groupKey: String,
                messageId: String,
                text: String,
                epochMillis: Long,
                channelTarget: String?,
                isOwnMessage: Boolean,
            ): GroupBuyCaptureOutcome = throw RuntimeException("db down")
        }
        val failingOrchestrator = NotificationCaptureOrchestrator(
            sink = failingSink,
            auditRepository = auditRepository,
            preferences = preferences,
        )

        val result = failingOrchestrator.handle(snap(text = "甜品商家A：明天 11:40 开团下单"))

        assertThat(result.outcome).isNull()
        val log = auditRepository.observeLogs().first().first()
        assertThat(log.outcome).isEqualTo("Failed")
        assertThat(log.bodyPreview).isNull()
    }

    @Test
    fun leadCreated_auditLinksLeadId() = runTest {
        createMerchant()

        val result = orchestrator.handle(snap(text = "甜品商家A：明天中午菜单 开团"))

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val log = auditRepository.observeLogs().first().first()
        assertThat(log.leadId).isNotNull()
        assertThat(log.activityId).isNull()
    }

    @Test
    fun closedExisting_linksActivityId() = runTest {
        val merchant = createMerchant()
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                summary = "双拼 13.8 元",
            )
        )

        val result = orchestrator.handle(snap(text = "甜品商家A：以上都有，现在停接"))

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        val log = auditRepository.observeLogs().first().first()
        assertThat(log.activityId).isNotNull()
    }

    @Test
    fun notification_openWordWithStopWord_doesNotCloseActivity() = runTest {
        val merchant = createMerchant()
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                summary = "双拼 13.8 元",
            )
        )

        val result = orchestrator.handle(snap(text = "甜品商家A：今天开团，现在停接"))

        assertThat(result.outcome).isNotInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        val reloaded = groupBuys.observeActivities().first().single()
        assertThat(reloaded.isClosed).isFalse()
    }

    @Test
    fun notification_priceWithStopWord_doesNotCloseActivity() = runTest {
        val merchant = createMerchant()
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                summary = "双拼 13.8 元",
            )
        )

        val result = orchestrator.handle(snap(text = "甜品商家A：双拼 13.8 元，现在停接"))

        assertThat(result.outcome).isNotInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        val reloaded = groupBuys.observeActivities().first().single()
        assertThat(reloaded.isClosed).isFalse()
    }

    @Test
    fun notification_cutoffLabelWithStopWord_doesNotCloseActivity() = runTest {
        val merchant = createMerchant()
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                summary = "双拼 13.8 元",
            )
        )

        val result = orchestrator.handle(snap(text = "甜品商家A：截单时间：明天 18:00，现在停接"))

        assertThat(result.outcome).isNotInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        val reloaded = groupBuys.observeActivities().first().single()
        assertThat(reloaded.isClosed).isFalse()
    }

    @Test
    fun pureStatusPhrase_uniqueMatch_closesActivityAndDismissesReminder() = runTest {
        val dismissal = RecordingDismissalPort()
        val stopService = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            globalKeywordsProvider = { preferences.observePreferences().first().globalKeywords },
            watchSources = watchSources,
            dismissalPort = dismissal,
        )
        val stopOrchestrator = NotificationCaptureOrchestrator(
            sink = stopService,
            auditRepository = auditRepository,
            preferences = preferences,
        )
        val merchant = createMerchant()
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                summary = "午餐单",
                mealDateEpochDay = clock.today().toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
            )
        )

        val result = stopOrchestrator.handle(snap(text = "甜品商家A：今天午餐已停接"))

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        assertThat(dismissal.dismissed).hasSize(1)
        val closed = groupBuys.observeActivities().first().single()
        assertThat(closed.isClosed).isTrue()
    }

    @Test
    fun pureStatusPhrase_noUniqueMatch_leavesActivitiesOpen() = runTest {
        val merchant = createMerchant()
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                summary = "午餐单",
                mealDateEpochDay = clock.today().toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
            )
        )
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                summary = "晚餐单",
                mealDateEpochDay = clock.today().toEpochDay(),
                mealSlot = CampusMealSlot.DINNER,
            )
        )

        val result = orchestrator.handle(snap(text = "甜品商家A：现在停接"))

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        groupBuys.observeActivities().first().forEach { assertThat(it.isClosed).isFalse() }
    }

    @Test
    fun customOpenKeyword_capturesMessageThatDefaultsDrop() = runTest {
        createMerchant("面包商家B")
        val text = "面包商家B：明天 11:40 出炉"

        val dropped = orchestrator.handle(snap(text = text, id = 1))
        assertThat(dropped.outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(auditRepository.observeLogs().first()).isEmpty()

        preferences.addGlobalKeyword(LocalKeywordCategory.OPEN, "出炉")
        val captured = orchestrator.handle(snap(text = text, id = 2))

        assertThat(captured.outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        assertThat(auditRepository.observeLogs().first()).hasSize(1)
    }

    @Test
    fun customIgnoreKeyword_blocksCaptureWithoutLeadOrAuditLog() = runTest {
        createMerchant()
        preferences.addGlobalKeyword(LocalKeywordCategory.BLOCK, "广告")

        val result = orchestrator.handle(snap(text = "甜品商家A：明天 11:40 开团 广告位招租"))

        assertThat(result.outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(auditRepository.observeLogs().first()).isEmpty()
    }

    @Test
    fun groupBuyPlatformOrderStatusNotice_isDroppedWithoutLeadOrAuditLog() = runTest {
        val cases = listOf(
            "群接龙: 下单成功",
            "快团团: 订单已提交",
            "群接龙: 接龙成功",
            "快团团: 支付成功",
            "群接龙: 已付款",
            "快团团: 发货",
        )
        cases.forEachIndexed { index, body ->
            val result = orchestrator.handle(
                snap(title = "服务通知", text = body, id = 30 + index),
            )
            assertThat((result.decision as ChannelDecision.Rejected).reason)
                .isEqualTo(RejectReason.ORDER_STATUS_NOTICE)
            assertThat(result.outcome).isNull()
        }

        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(auditRepository.observeLogs().first()).isEmpty()
    }

    @Test
    fun openGroupBuyCopy_fromGroupChat_isStillCaptured() = runTest {
        createMerchant()

        val result = orchestrator.handle(
            snap(text = "甜品商家A：明天 11:40 快来接龙", id = 41),
        )

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
    }

    @Test
    fun plainChatOrderPhrase_isNotBlockedByOrderStatusRule() = runTest {
        val result = orchestrator.handle(
            snap(title = "闲聊群", text = "我刚才下单成功了", id = 42),
        )

        assertThat(result.decision).isInstanceOf(ChannelDecision.Accepted::class.java)
    }

    @Test
    fun boundDmServiceHandleOnly_openOrder_promotesToBoundMerchant_noAlias() = runTest {
        val merchant = createMerchant()
        watchSources.save(merchant.merchant.id, "客服小王", WatchSourceType.MERCHANT_DM)

        // AC1：私聊只写客服名、不写店名；绑定会话后归属到已知商家，客服名不被自动写成别名。
        val result = orchestrator.handle(
            snap(title = "客服小王", text = "客服小王：明天 12:00 开团下单", id = 70),
        )

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.merchantId).isEqualTo(merchant.merchant.id)
        // AC3：没有明确截单时截单字段留空，由 UI 兜底，不反推时间。
        assertThat(activity.cutoffAtEpochMillis).isNull()
        assertThat(activity.pickupAtEpochMillis).isNull()
        val stored = merchants.observeMerchant(merchant.merchant.id).first()
        assertThat(stored?.merchant?.aliases).isEmpty()
    }

    @Test
    fun boundDmServiceHandleOnly_futureCutoffLandsPendingActivity_noAlias() = runTest {
        val merchant = createMerchant()
        watchSources.save(merchant.merchant.id, "客服小王", WatchSourceType.MERCHANT_DM)

        // 未来截单预告定位不到既有场次时，落待核实开团活动保留原文，不走停接关单、不落停接线索；
        // 客服名不作为候选店名，也不自动落别名。
        val result = orchestrator.handle(
            snap(title = "客服小王", text = "客服小王：明天 11:30 截单", id = 71),
        )

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.merchantId).isEqualTo(merchant.merchant.id)
        assertThat(activity.bookingState).isEqualTo(BookingState.UNKNOWN)
        assertThat(activity.cutoffAtEpochMillis).isNotNull()
        assertThat(leads.observePendingLeads().first()).isEmpty()
        val stored = merchants.observeMerchant(merchant.merchant.id).first()
        assertThat(stored?.merchant?.aliases).isEmpty()
    }

    @Test
    fun boundGroupMissingSpeaker_viaOrchestrator_promotesWithEvidenceReason() = runTest {
        val merchant = createMerchant()
        watchSources.save(merchant.merchant.id, "甜品福利群", WatchSourceType.GROUP_CHAT)

        val result = orchestrator.handle(
            snap(title = "甜品福利群", text = "@所有人 明天 11:30 开团，栗子泥奶酪球", id = 50),
        )

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val promoted = result.outcome as GroupBuyCaptureOutcome.AutoPromoted
        assertThat(promoted.reason).isNotNull()
        assertThat(promoted.reason).isNotEmpty()
        assertThat(groupBuys.observeActivities().first()).hasSize(1)
    }

    @Test
    fun conditionalBoundSource_dropsMessageWithoutAnyConfiguredCondition() = runTest {
        val merchant = createMerchant()
        watchSources.save(
            merchant.merchant.id,
            "甜品福利群",
            WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.CONDITIONAL,
            triggerAtAll = true,
            triggerSenders = listOf("客服小王"),
            triggerAttachments = listOf(TriggerAttachmentKind.MINI_PROGRAM),
            triggerKeywords = listOf("接龙"),
        )

        // 群友闲聊：无 @所有人、非指定发送人、无附件、无触发词，闸门静默丢弃。
        val result = orchestrator.handle(
            snap(title = "甜品福利群", text = "阿莉：这个多少钱一份", id = 80),
        )

        assertThat(result.outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(auditRepository.observeLogs().first()).isEmpty()
    }

    @Test
    fun emptyConditionBoundSource_notificationIsNotParsed() = runTest {
        val merchant = createMerchant()
        // CONDITIONAL 且一项条件都没勾选：纯本地与 AI 托管一视同仁，通知不解析、不落线索、不建活动。
        watchSources.save(
            merchant.merchant.id,
            "甜品福利群",
            WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.CONDITIONAL,
            parseMode = ParseMode.LOCAL_ONLY,
            triggerAtAll = false,
            triggerSenders = emptyList(),
            triggerAttachments = emptyList(),
            triggerKeywords = emptyList(),
        )

        val result = orchestrator.handle(
            snap(title = "甜品福利群", text = "甜品商家A：明天 11:30 开团，栗子泥奶酪球", id = 85),
        )

        assertThat(result.outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(auditRepository.observeLogs().first()).isEmpty()
    }

    @Test
    fun emptyConditionBoundSource_triggersZeroAiClientCall() = runTest {
        val merchant = createMerchant()
        watchSources.save(
            merchant.merchant.id,
            "甜品福利群",
            WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.CONDITIONAL,
            parseMode = ParseMode.AI_HOSTED,
            triggerAtAll = false,
            triggerSenders = emptyList(),
            triggerAttachments = emptyList(),
            triggerKeywords = emptyList(),
        )

        val l2 = FakeL2ParserClient()
        val aiSink = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            globalKeywordsProvider = { preferences.observePreferences().first().globalKeywords },
            watchSources = watchSources,
            l2Client = l2,
        )
        val aiOrchestrator = NotificationCaptureOrchestrator(
            sink = aiSink,
            auditRepository = auditRepository,
            preferences = preferences,
        )

        val result = aiOrchestrator.handle(
            snap(title = "甜品福利群", text = "甜品商家A：明天 11:30 开团，栗子泥奶酪球", id = 86),
        )

        assertThat(result.outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        // 空条件来源在闸门处即被丢弃：不进入 AI 托管解析，L2 客户端零调用。
        assertThat(l2.callCount).isEqualTo(0)
    }

    @Test
    fun conditionalBoundSource_passesWhenAtAllConditionHit() = runTest {
        val merchant = createMerchant()
        watchSources.save(
            merchant.merchant.id,
            "甜品福利群",
            WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.CONDITIONAL,
            triggerAtAll = true,
        )

        val result = orchestrator.handle(
            snap(title = "甜品福利群", text = "@所有人 明天 11:30 开团，栗子泥奶酪球", id = 81),
        )

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(auditRepository.observeLogs().first()).hasSize(1)
    }

    @Test
    fun conditionalBoundSource_passesWhenConfiguredKeywordHit() = runTest {
        val merchant = createMerchant("面包商家B")
        watchSources.save(
            merchant.merchant.id,
            "面包群",
            WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.CONDITIONAL,
            triggerKeywords = listOf("开团"),
        )

        val result = orchestrator.handle(
            snap(title = "面包群", text = "面包商家B：明天开团，火腿芝士", id = 82),
        )

        // 触发词命中且为已绑定来源：不再退回线索，直接落活动。
        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(groupBuys.observeActivities().first()).hasSize(1)
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    @Test
    fun anyNotificationBoundSource_passesMessageIntoParseWithoutSignalDependency() = runTest {
        val merchant = createMerchant()
        watchSources.save(
            merchant.merchant.id,
            "客服小王",
            WatchSourceType.MERCHANT_DM,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.LOCAL_ONLY,
        )

        // 收到即触发：不依赖 @所有人 / 卡片 / 链接 / 触发词，进入本地解析路径。
        val result = orchestrator.handle(
            snap(title = "客服小王", text = "客服小王：明天 12:00 开团下单", id = 83),
        )

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.merchantId).isEqualTo(merchant.merchant.id)
    }

    @Test
    fun groupMemberQuestion_viaOrchestrator_isDropped() = runTest {
        val result = orchestrator.handle(
            snap(title = "闲聊群", text = "请问明天还有团吗？", id = 51),
        )

        assertThat(result.outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(auditRepository.observeLogs().first()).isEmpty()
    }

    @Test
    fun genericCard_viaOrchestrator_isDropped() = runTest {
        val result = orchestrator.handle(
            snap(title = "某群", text = "[小程序] 本店精选55件口碑好物，快来进店选购吧！", id = 52),
        )

        assertThat(result.outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun crossDayNotice_leadSlotsAnchorMealDateAndKeepRawSourceText() = runTest {
        // AC2 + AC4：跨日通知经编排落线索后，截单候选落在正文明确用餐日，且每条候选保留原文片段。
        val result = orchestrator.handle(
            snap(
                title = "未收录群",
                text = "12.11 周五午餐接龙开始啦，11:10-11:50 取餐，10:30 截单",
                id = 61,
            ),
        )

        val lead = (result.outcome as GroupBuyCaptureOutcome.LeadCreated).lead
        val slots = lead.slots
        assertThat(slots).isNotEmpty()
        val cutoff = slots.first { it.cutoffMinuteOfDay == 10 * 60 + 30 }
        assertThat(cutoff.dateEpochDay).isEqualTo(LocalDate.of(2025, 12, 11).toEpochDay())
        assertThat(cutoff.dateEpochDay).isNotEqualTo(clock.today().toEpochDay())
        slots.forEach { slot ->
            assertWithMessage("线索候选必须能追溯到来源原文片段")
                .that(slot.rawText?.isNotBlank())
                .isTrue()
        }
    }

    @Test
    fun ambiguousSessions_viaOrchestrator_keepsLeadCandidatesWithoutAutoPromote() = runTest {
        // AC5：多场并存无法唯一定位时，保留全部候选线索，不静默选第一场，也不自动建活动。
        val result = orchestrator.handle(
            snap(
                title = "未收录群",
                text = "12.11 午餐接龙 11:10-11:50 取餐，10:30 截单；12.12 午餐接龙 11:10-11:50 取餐",
                id = 62,
            ),
        )

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val lead = (result.outcome as GroupBuyCaptureOutcome.LeadCreated).lead
        assertThat(lead.slots.size).isGreaterThan(1)
        // 两场分属不同用餐日，全部候选保留在线索上，不静默取第一场归场。
        assertThat(lead.slots.map { it.dateEpochDay }.distinct())
            .containsExactly(
                LocalDate.of(2025, 12, 11).toEpochDay(),
                LocalDate.of(2025, 12, 12).toEpochDay(),
            )
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun unboundGroupClearOpen_viaOrchestrator_leavesSilentLeadWithReason() = runTest {
        val result = orchestrator.handle(
            snap(title = "未收录群", text = "栗子泥面包团：明天 12:00 开团", id = 53),
        )

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val lead = result.outcome as GroupBuyCaptureOutcome.LeadCreated
        assertThat(lead.silent).isTrue()
        assertThat(lead.reason).isNotNull()
        assertThat(lead.reason).isNotEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun orderStatusNotice_countsBySource_withoutLeadActivityOrAuditLog() = runTest {
        val cases = listOf("群接龙: 下单成功", "快团团: 订单已提交")
        cases.forEachIndexed { index, body ->
            val result = orchestrator.handle(
                snap(title = "服务通知", text = body, id = 60 + index),
            )
            assertThat(result.outcome).isNull()
            assertThat((result.decision as ChannelDecision.Rejected).reason)
                .isEqualTo(RejectReason.ORDER_STATUS_NOTICE)
        }

        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(auditRepository.observeLogs().first()).isEmpty()
        // 来源级计数按来源 App 包名归集；健康卡只留元数据，不落标题 / 正文 / 群名。
        assertThat(orchestrator.filteredNoiseCounts()).containsEntry("com.tencent.mm", 2)
        val health = preferences.observeNotificationHealth().first()
        assertThat(health.latestOrNull?.sourceAppPackage).isEqualTo("com.tencent.mm")
        assertThat(health.latestOrNull?.bodyPresent).isTrue()
        assertThat(preferences.readNotificationHealthJson()).doesNotContain("下单成功")
    }

    @Test
    fun mixedBatch_onlyOrderStatusTemplateIsFiltered() = runTest {
        val merchant = createMerchant()
        watchSources.save(merchant.merchant.id, "甜品福利群", WatchSourceType.GROUP_CHAT)

        val boundGroupOpen = orchestrator.handle(
            snap(title = "甜品福利群", text = "@所有人 明天 11:30 开团，栗子泥奶酪球", id = 70),
        )
        assertThat(boundGroupOpen.outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)

        val plainOpen = orchestrator.handle(
            snap(title = "面包群", text = "面包商家B：明天 12:00 开团", id = 71),
        )
        assertThat(plainOpen.outcome).isNotEqualTo(GroupBuyCaptureOutcome.Ignored)

        val noise = orchestrator.handle(
            snap(title = "服务通知", text = "群接龙: 下单成功", id = 72),
        )
        assertThat((noise.decision as ChannelDecision.Rejected).reason)
            .isEqualTo(RejectReason.ORDER_STATUS_NOTICE)

        val leads = leads.observePendingLeads().first()
        val activities = groupBuys.observeActivities().first()
        assertThat(leads.all { it.rawText?.contains("下单成功") != true }).isTrue()
        assertThat(activities.all { it.summary?.contains("下单成功") != true }).isTrue()
        // 并列样本里只有订单状态模板被过滤；计数按来源 App 包名归集为 1。
        assertThat(orchestrator.filteredNoiseCounts()).containsEntry("com.tencent.mm", 1)
    }

    //region 明确停接：唯一场次关闭、不可唯一定位留线索、倒计时不停接

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun millis(y: Int, m: Int, d: Int, h: Int, minute: Int): Long =
        LocalDate.of(y, m, d).atTime(h, minute).atZone(zone).toInstant().toEpochMilli()

    /** 停接表驱动用例的独立内存仓库，避免用例间活动 / 线索互相污染定位。 */
    private class StopRepos(
        val merchants: MerchantRepository,
        val groupBuys: GroupBuyRepository,
        val leads: CaptureLeadRepository,
        val watchSources: WatchSourceRepository,
        val database: CampusEatsDatabase,
    )

    private fun newRepos(): StopRepos {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val merchants = MerchantRepository(db, clock)
        val groupBuys = GroupBuyRepository(db, clock)
        val leads = CaptureLeadRepository(db, clock, groupBuys)
        val watchSources = WatchSourceRepository(db, clock)
        return StopRepos(merchants, groupBuys, leads, watchSources, db)
    }

    private suspend fun StopRepos.createBoundMerchant(name: String): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
            stance = MerchantStance.TO_EXPLORE,
            channels = listOf(
                ChannelEntryDraft(
                    platform = com.campuseats.storage.ChannelPlatform.WECHAT_GROUP,
                    label = "群接龙",
                    rawTarget = "campus-eats://group/$name",
                    isPreferred = true,
                ),
            ),
        )
    )

    private suspend fun StopRepos.boboWindows(merchantId: String) {
        merchants.updateBookingWindow(
            merchantId, CampusMealSlot.LUNCH,
            MealBookingWindow(openMinuteOfDay = 19 * 60, cutoffMinuteOfDay = 10 * 60 + 30, openDayOffset = 1),
        )
        merchants.updateBookingWindow(
            merchantId, CampusMealSlot.DINNER,
            MealBookingWindow(openMinuteOfDay = 12 * 60 + 30, cutoffMinuteOfDay = 14 * 60 + 30),
        )
    }

    private suspend fun StopRepos.seedActivity(
        merchantId: String,
        date: LocalDate,
        slot: CampusMealSlot,
        openAt: Long?,
        cutoffAt: Long?,
        pickupAt: Long? = null,
        summary: String,
    ): GroupBuyActivity = groupBuys.upsertAutoCaptured(
        GroupBuyActivityDraft(
            merchantId = merchantId,
            openAtEpochMillis = openAt,
            cutoffAtEpochMillis = cutoffAt,
            pickupAtEpochMillis = pickupAt,
            summary = summary,
            mealDateEpochDay = date.toEpochDay(),
            mealSlot = slot,
        )
    )!!

    private fun StopRepos.buildService(
        dismissal: RecordingDismissalPort,
        savePort: GroupBuyActivitySavePort = NoOpGroupBuyActivitySavePort,
        alertPort: CaptureAlertPort = NoOpCaptureAlertPort,
    ): GroupBuyCaptureService = GroupBuyCaptureService(
        ocrEngine = FakeOcrEngine(),
        merchants = merchants,
        leadRepository = leads,
        groupBuyRepository = groupBuys,
        clock = clock,
        globalKeywordsProvider = { preferences.observePreferences().first().globalKeywords },
        watchSources = watchSources,
        dismissalPort = dismissal,
        activitySavedPort = savePort,
        alerts = alertPort,
    )

    private enum class ExpectedOutcome { CLOSED_EXISTING, LEAD_CREATED, CUTOFF_UPDATED }

    private class StopClosureCase(
        val name: String,
        val title: String,
        val body: String,
        val clockMillis: Long,
        val expectation: ExpectedOutcome,
        val expectedReason: StopClosureLocatability? = null,
        val seed: suspend StopRepos.() -> List<GroupBuyActivity>,
    )

    @Test
    fun stopClosure_tableDriven_assertsActivityLeadAndReminderSync() = runTest {
        val cases = listOf(
            StopClosureCase(
                name = "唯一午餐场次停接，同商家晚餐保持可订",
                title = "波波福利群",
                body = "波波团餐：10.10 午餐已截单，停止接单",
                clockMillis = millis(2025, 10, 10, 10, 20),
                expectation = ExpectedOutcome.CLOSED_EXISTING,
                seed = {
                    val merchant = createBoundMerchant("波波团餐")
                    watchSources.save(merchant.merchant.id, "波波福利群", WatchSourceType.GROUP_CHAT)
                    val lunch = seedActivity(
                        merchant.merchant.id, LocalDate.of(2025, 10, 10), CampusMealSlot.LUNCH,
                        openAt = millis(2025, 10, 10, 10, 0), cutoffAt = millis(2025, 10, 10, 10, 30),
                        summary = "10.10 午餐",
                    )
                    val dinner = seedActivity(
                        merchant.merchant.id, LocalDate.of(2025, 10, 10), CampusMealSlot.DINNER,
                        openAt = millis(2025, 10, 10, 17, 30), cutoffAt = millis(2025, 10, 10, 19, 0),
                        summary = "10.10 晚餐",
                    )
                    listOf(lunch, dinner)
                },
            ),
            StopClosureCase(
                name = "多场并存只留线索，不静默选一场关闭",
                title = "波波福利群",
                body = "波波团餐：现在停接",
                clockMillis = millis(2025, 10, 10, 13, 0),
                expectation = ExpectedOutcome.LEAD_CREATED,
                expectedReason = StopClosureLocatability.MULTIPLE_MATCHING_ACTIVITIES,
                seed = {
                    val merchant = createBoundMerchant("波波团餐")
                    watchSources.save(merchant.merchant.id, "波波福利群", WatchSourceType.GROUP_CHAT)
                    val lunch = seedActivity(
                        merchant.merchant.id, LocalDate.of(2025, 10, 10), CampusMealSlot.LUNCH,
                        openAt = millis(2025, 10, 10, 10, 0), cutoffAt = millis(2025, 10, 10, 10, 30),
                        summary = "10.10 午餐",
                    )
                    val dinner = seedActivity(
                        merchant.merchant.id, LocalDate.of(2025, 10, 10), CampusMealSlot.DINNER,
                        openAt = millis(2025, 10, 10, 17, 30), cutoffAt = millis(2025, 10, 10, 19, 0),
                        summary = "10.10 晚餐",
                    )
                    listOf(lunch, dinner)
                },
            ),
            StopClosureCase(
                name = "只有日期无午晚餐，落待确认线索",
                title = "波波福利群",
                body = "波波团餐：10.10 已截单，停止接单",
                clockMillis = millis(2025, 10, 10, 10, 20),
                expectation = ExpectedOutcome.LEAD_CREATED,
                expectedReason = StopClosureLocatability.DATE_ONLY_NO_MEAL_SLOT,
                seed = {
                    val merchant = createBoundMerchant("波波团餐")
                    watchSources.save(merchant.merchant.id, "波波福利群", WatchSourceType.GROUP_CHAT)
                    listOf(
                        seedActivity(
                            merchant.merchant.id, LocalDate.of(2025, 10, 10), CampusMealSlot.LUNCH,
                            openAt = millis(2025, 10, 10, 10, 0), cutoffAt = millis(2025, 10, 10, 10, 30),
                            summary = "10.10 午餐",
                        ),
                    )
                },
            ),
            StopClosureCase(
                name = "只有午晚餐无明确日期，落待确认线索",
                title = "波波福利群",
                body = "波波团餐：午餐已停接",
                clockMillis = millis(2025, 10, 10, 10, 20),
                expectation = ExpectedOutcome.LEAD_CREATED,
                expectedReason = StopClosureLocatability.MEAL_SLOT_ONLY_NO_DATE,
                seed = {
                    val merchant = createBoundMerchant("波波团餐")
                    watchSources.save(merchant.merchant.id, "波波福利群", WatchSourceType.GROUP_CHAT)
                    listOf(
                        seedActivity(
                            merchant.merchant.id, LocalDate.of(2025, 10, 10), CampusMealSlot.LUNCH,
                            openAt = millis(2025, 10, 10, 10, 0), cutoffAt = millis(2025, 10, 10, 10, 30),
                            summary = "10.10 午餐",
                        ),
                    )
                },
            ),
            StopClosureCase(
                name = "未绑定来源只落静默线索",
                title = "未收录群",
                body = "栗子泥面包团：现在停接",
                clockMillis = millis(2025, 10, 10, 13, 0),
                expectation = ExpectedOutcome.LEAD_CREATED,
                expectedReason = StopClosureLocatability.SOURCE_NOT_BOUND,
                seed = { emptyList() },
            ),
            StopClosureCase(
                name = "倒计时只更新截单时间，不触发停接",
                title = "波波福利群",
                body = "波波团餐：还有 10 分钟截单",
                clockMillis = millis(2025, 10, 10, 10, 20),
                expectation = ExpectedOutcome.CUTOFF_UPDATED,
                seed = {
                    val merchant = createBoundMerchant("波波团餐")
                    watchSources.save(merchant.merchant.id, "波波福利群", WatchSourceType.GROUP_CHAT)
                    listOf(
                        seedActivity(
                            merchant.merchant.id, LocalDate.of(2025, 10, 10), CampusMealSlot.LUNCH,
                            openAt = millis(2025, 10, 10, 10, 0), cutoffAt = millis(2025, 10, 10, 10, 30),
                            summary = "10.10 午餐",
                        ),
                    )
                },
            ),
            StopClosureCase(
                name = "跨午夜窗口内的明天午餐唯一定位停接",
                title = "波波福利群",
                body = "波波团餐：明天午餐已停接",
                clockMillis = millis(2025, 10, 9, 20, 0),
                expectation = ExpectedOutcome.CLOSED_EXISTING,
                seed = {
                    val merchant = createBoundMerchant("波波团餐")
                    watchSources.save(merchant.merchant.id, "波波福利群", WatchSourceType.GROUP_CHAT)
                    boboWindows(merchant.merchant.id)
                    listOf(
                        seedActivity(
                            merchant.merchant.id, LocalDate.of(2025, 10, 10), CampusMealSlot.LUNCH,
                            openAt = millis(2025, 10, 10, 10, 0), cutoffAt = millis(2025, 10, 10, 10, 30),
                            summary = "10.10 午餐",
                        ),
                    )
                },
            ),
            StopClosureCase(
                name = "跨日未来日期只关闭对应场次",
                title = "波波福利群",
                body = "波波团餐：12.11 午餐已截单，停止接单",
                clockMillis = millis(2025, 10, 10, 10, 20),
                expectation = ExpectedOutcome.CLOSED_EXISTING,
                seed = {
                    val merchant = createBoundMerchant("波波团餐")
                    watchSources.save(merchant.merchant.id, "波波福利群", WatchSourceType.GROUP_CHAT)
                    val target = seedActivity(
                        merchant.merchant.id, LocalDate.of(2025, 12, 11), CampusMealSlot.LUNCH,
                        openAt = millis(2025, 12, 11, 10, 0), cutoffAt = millis(2025, 12, 11, 10, 30),
                        summary = "12.11 午餐",
                    )
                    val other = seedActivity(
                        merchant.merchant.id, LocalDate.of(2025, 12, 12), CampusMealSlot.LUNCH,
                        openAt = millis(2025, 12, 12, 10, 0), cutoffAt = millis(2025, 12, 12, 10, 30),
                        summary = "12.12 午餐",
                    )
                    listOf(target, other)
                },
            ),
            StopClosureCase(
                name = "预订窗口边界外无定位，落待确认线索",
                title = "波波福利群",
                body = "波波团餐：现在停接",
                clockMillis = millis(2025, 10, 10, 11, 0),
                expectation = ExpectedOutcome.LEAD_CREATED,
                expectedReason = StopClosureLocatability.NO_SLOT_IDENTITY,
                seed = {
                    val merchant = createBoundMerchant("波波团餐")
                    watchSources.save(merchant.merchant.id, "波波福利群", WatchSourceType.GROUP_CHAT)
                    boboWindows(merchant.merchant.id)
                    emptyList()
                },
            ),
            StopClosureCase(
                name = "身份完整但作用域内无可关闭活动，落待确认线索",
                title = "波波福利群",
                body = "波波团餐：10.10 午餐已截单，停止接单",
                clockMillis = millis(2025, 10, 10, 10, 20),
                expectation = ExpectedOutcome.LEAD_CREATED,
                expectedReason = StopClosureLocatability.NO_MATCHING_ACTIVITY,
                seed = {
                    val merchant = createBoundMerchant("波波团餐")
                    watchSources.save(merchant.merchant.id, "波波福利群", WatchSourceType.GROUP_CHAT)
                    listOf(
                        seedActivity(
                            merchant.merchant.id, LocalDate.of(2025, 10, 11), CampusMealSlot.LUNCH,
                            openAt = millis(2025, 10, 11, 10, 0), cutoffAt = millis(2025, 10, 11, 10, 30),
                            summary = "10.11 午餐",
                        ),
                    )
                },
            ),
        )

        cases.forEachIndexed { index, case ->
            clock.setMillis(case.clockMillis)
            val repos = newRepos()
            try {
                val seeded = case.seed(repos)
                val dismissal = RecordingDismissalPort()
                val service = repos.buildService(dismissal)
                val subject = NotificationCaptureOrchestrator(
                    sink = service,
                    auditRepository = auditRepository,
                    preferences = preferences,
                )

                val beforeTimes = seeded.associate {
                    it.id to Triple(it.openAtEpochMillis, it.cutoffAtEpochMillis, it.pickupAtEpochMillis)
                }

                val result = subject.handle(snap(title = case.title, text = case.body, id = 200 + index))

                when (case.expectation) {
                    ExpectedOutcome.CLOSED_EXISTING -> {
                        val closed = result.outcome as GroupBuyCaptureOutcome.ClosedExisting
                        assertThat(closed.activities).hasSize(1)
                        val target = repos.groupBuys.getActivity(closed.activities.first().id)!!
                        assertThat(target.isClosed).isTrue()
                        assertThat(target.bookingState).isEqualTo(BookingState.CLOSED)
                        // 人工开团 / 截单 / 取餐时间不被停接联动改写。
                        val before = beforeTimes[target.id]!!
                        assertThat(target.openAtEpochMillis).isEqualTo(before.first)
                        assertThat(target.cutoffAtEpochMillis).isEqualTo(before.second)
                        assertThat(target.pickupAtEpochMillis).isEqualTo(before.third)
                        assertThat(dismissal.dismissed).containsExactly(target.id)
                        assertThat(repos.leads.observePendingLeads().first()).isEmpty()
                        // 同商家其他场次状态与可订性不变。
                        seeded.filterNot { it.id == target.id }.forEach { other ->
                            val reloaded = repos.groupBuys.getActivity(other.id)!!
                            assertThat(reloaded.isClosed).isFalse()
                            assertThat(reloaded.bookingState).isEqualTo(other.bookingState)
                            val otherBefore = beforeTimes[other.id]!!
                            assertThat(reloaded.openAtEpochMillis).isEqualTo(otherBefore.first)
                            assertThat(reloaded.cutoffAtEpochMillis).isEqualTo(otherBefore.second)
                            assertThat(reloaded.pickupAtEpochMillis).isEqualTo(otherBefore.third)
                        }
                    }
                    ExpectedOutcome.LEAD_CREATED -> {
                        val lead = result.outcome as GroupBuyCaptureOutcome.LeadCreated
                        assertThat(lead.reasonCode).isEqualTo(case.expectedReason)
                        assertWithMessage("线索必须保留停接正文片段")
                            .that(lead.lead.rawText).isNotNull()
                        assertThat(lead.lead.rawText).contains(case.body.lineSequence().first())
                        assertThat(dismissal.dismissed).isEmpty()
                        seeded.forEach { activity ->
                            val reloaded = repos.groupBuys.getActivity(activity.id)!!
                            assertThat(reloaded.isClosed).isFalse()
                        }
                    }
                    ExpectedOutcome.CUTOFF_UPDATED -> {
                        val cutoff = result.outcome as GroupBuyCaptureOutcome.CutoffUpdated
                        val activity = repos.groupBuys.getActivity(cutoff.activity.id)!!
                        assertThat(activity.isClosed).isFalse()
                        assertThat(activity.isAccepting).isTrue()
                        assertThat(dismissal.dismissed).isEmpty()
                    }
                }
            } finally {
                repos.database.close()
            }
        }
    }

    private class RecordingDismissalPort : GroupBuyDismissalPort {
        val dismissed = mutableListOf<String>()
        override suspend fun dismissActivity(activityId: String) { dismissed += activityId }
    }

    //region 截单倒计时：唯一场次更新截单、多场只留线索、不误停接、提醒次数可观察

    private enum class CountdownExpectation { CUTOFF_UPDATED, LEAD_CREATED }

    private class CountdownCase(
        val name: String,
        val title: String,
        val body: String,
        val clockMillis: Long,
        val expectation: CountdownExpectation,
        val expectedCutoff: Long?,
        val expectedReschedules: Int,
        val expectedAlerts: Int,
        val seed: suspend StopRepos.() -> List<GroupBuyActivity>,
    )

    @Test
    fun countdownCutoff_tableDriven_assertsActivityCountStateCutoffAndReminders() = runTest {
        val cases = listOf(
            CountdownCase(
                name = "唯一场次只更新截单时间，保持接单并重排一次提醒",
                title = "波波福利群",
                body = "波波团餐：还有 10 分钟截单",
                clockMillis = millis(2025, 10, 10, 10, 20),
                expectation = CountdownExpectation.CUTOFF_UPDATED,
                expectedCutoff = millis(2025, 10, 10, 10, 30),
                expectedReschedules = 1,
                expectedAlerts = 1,
                seed = {
                    val merchant = createBoundMerchant("波波团餐")
                    watchSources.save(merchant.merchant.id, "波波福利群", WatchSourceType.GROUP_CHAT)
                    listOf(
                        seedActivity(
                            merchant.merchant.id, LocalDate.of(2025, 10, 10), CampusMealSlot.LUNCH,
                            openAt = millis(2025, 10, 10, 10, 0), cutoffAt = millis(2025, 10, 10, 10, 30),
                            summary = "10.10 午餐",
                        ),
                    )
                },
            ),
            CountdownCase(
                name = "晚餐倒计时只更新晚餐，午餐场次与截单时刻保持不变",
                title = "波波福利群",
                body = "波波团餐：晚餐还有 10 分钟截单",
                clockMillis = millis(2025, 10, 10, 18, 0),
                expectation = CountdownExpectation.CUTOFF_UPDATED,
                expectedCutoff = millis(2025, 10, 10, 18, 10),
                expectedReschedules = 1,
                expectedAlerts = 1,
                seed = {
                    val merchant = createBoundMerchant("波波团餐")
                    watchSources.save(merchant.merchant.id, "波波福利群", WatchSourceType.GROUP_CHAT)
                    val lunch = seedActivity(
                        merchant.merchant.id, LocalDate.of(2025, 10, 10), CampusMealSlot.LUNCH,
                        openAt = millis(2025, 10, 10, 10, 0), cutoffAt = millis(2025, 10, 10, 10, 30),
                        summary = "10.10 午餐",
                    )
                    val dinner = seedActivity(
                        merchant.merchant.id, LocalDate.of(2025, 10, 10), CampusMealSlot.DINNER,
                        openAt = millis(2025, 10, 10, 17, 30), cutoffAt = millis(2025, 10, 10, 19, 0),
                        summary = "10.10 晚餐",
                    )
                    listOf(lunch, dinner)
                },
            ),
            CountdownCase(
                name = "午晚两场并存只落线索，不新建活动、不误停接、不重复提醒",
                title = "波波福利群",
                body = "波波团餐：还有 10 分钟截单",
                clockMillis = millis(2025, 10, 10, 13, 0),
                expectation = CountdownExpectation.LEAD_CREATED,
                expectedCutoff = null,
                expectedReschedules = 0,
                expectedAlerts = 0,
                seed = {
                    val merchant = createBoundMerchant("波波团餐")
                    watchSources.save(merchant.merchant.id, "波波福利群", WatchSourceType.GROUP_CHAT)
                    val lunch = seedActivity(
                        merchant.merchant.id, LocalDate.of(2025, 10, 10), CampusMealSlot.LUNCH,
                        openAt = millis(2025, 10, 10, 10, 0), cutoffAt = millis(2025, 10, 10, 10, 30),
                        summary = "10.10 午餐",
                    )
                    val dinner = seedActivity(
                        merchant.merchant.id, LocalDate.of(2025, 10, 10), CampusMealSlot.DINNER,
                        openAt = millis(2025, 10, 10, 17, 30), cutoffAt = millis(2025, 10, 10, 19, 0),
                        summary = "10.10 晚餐",
                    )
                    listOf(lunch, dinner)
                },
            ),
            CountdownCase(
                name = "人工锁定场次倒计时不覆盖，落静默线索",
                title = "波波福利群",
                body = "波波团餐：还有 10 分钟截单",
                clockMillis = millis(2025, 10, 10, 10, 20),
                expectation = CountdownExpectation.LEAD_CREATED,
                expectedCutoff = null,
                expectedReschedules = 0,
                expectedAlerts = 0,
                seed = {
                    val merchant = createBoundMerchant("波波团餐")
                    watchSources.save(merchant.merchant.id, "波波福利群", WatchSourceType.GROUP_CHAT)
                    val manual = groupBuys.upsert(
                        GroupBuyActivityDraft(
                            merchantId = merchant.merchant.id,
                            openAtEpochMillis = millis(2025, 10, 10, 10, 0),
                            cutoffAtEpochMillis = millis(2025, 10, 10, 10, 30),
                            summary = "人工确认场次",
                            mealDateEpochDay = LocalDate.of(2025, 10, 10).toEpochDay(),
                            mealSlot = CampusMealSlot.LUNCH,
                        ),
                    )
                    listOf(manual)
                },
            ),
            CountdownCase(
                name = "未绑定来源倒计时只落静默线索，不建活动也不提醒",
                title = "未收录群",
                body = "栗子泥面包团：还有 10 分钟截单",
                clockMillis = millis(2025, 10, 10, 10, 20),
                expectation = CountdownExpectation.LEAD_CREATED,
                expectedCutoff = null,
                expectedReschedules = 0,
                expectedAlerts = 0,
                seed = { emptyList() },
            ),
        )

        cases.forEachIndexed { index, case ->
            clock.setMillis(case.clockMillis)
            val repos = newRepos()
            try {
                val seeded = case.seed(repos)
                val dismissal = RecordingDismissalPort()
                val savePort = RecordingSavePort()
                val alertPort = RecordingAlertPort()
                val service = repos.buildService(dismissal, savePort, alertPort)
                val subject = NotificationCaptureOrchestrator(
                    sink = service,
                    auditRepository = auditRepository,
                    preferences = preferences,
                )

                val beforeCutoffs = seeded.associate { it.id to it.cutoffAtEpochMillis }
                val result = subject.handle(snap(title = case.title, text = case.body, id = 300 + index))
                val activities = repos.groupBuys.observeActivities().first()

                // 外部可观察行为：活动数量不因倒计时消息新增或复制出估算 / 已停接的重复活动。
                assertThat(activities).hasSize(seeded.size)

                when (case.expectation) {
                    CountdownExpectation.CUTOFF_UPDATED -> {
                        val cutoff = result.outcome as GroupBuyCaptureOutcome.CutoffUpdated
                        val target = repos.groupBuys.getActivity(cutoff.activity.id)!!
                        assertThat(target.isClosed).isFalse()
                        assertThat(target.isAccepting).isTrue()
                        assertThat(target.bookingState).isEqualTo(BookingState.ACCEPTING)
                        assertThat(target.cutoffAtEpochMillis).isEqualTo(case.expectedCutoff)
                        assertThat(target.cutoffIsEstimated).isFalse()
                        assertThat(target.timeSource).isEqualTo(TimeSource.LOCAL_RULE)
                        assertThat(savePort.saved).hasSize(case.expectedReschedules)
                        assertThat(savePort.saved).containsExactly(target.id)
                        assertThat(alertPort.alerts).hasSize(case.expectedAlerts)
                        assertThat(dismissal.dismissed).isEmpty()
                        // 未被定位的其他场次：停接状态与截单时刻原样保留。
                        seeded.filterNot { it.id == target.id }.forEach { other ->
                            val reloaded = repos.groupBuys.getActivity(other.id)!!
                            assertThat(reloaded.isClosed).isFalse()
                            assertThat(reloaded.cutoffAtEpochMillis).isEqualTo(beforeCutoffs[other.id])
                        }
                    }
                    CountdownExpectation.LEAD_CREATED -> {
                        val lead = result.outcome as GroupBuyCaptureOutcome.LeadCreated
                        assertThat(savePort.saved).isEmpty()
                        assertThat(alertPort.alerts).hasSize(case.expectedAlerts)
                        assertThat(dismissal.dismissed).isEmpty()
                        seeded.forEach { activity ->
                            val reloaded = repos.groupBuys.getActivity(activity.id)!!
                            assertThat(reloaded.isClosed).isFalse()
                            assertThat(reloaded.cutoffAtEpochMillis).isEqualTo(beforeCutoffs[activity.id])
                        }
                        assertThat(repos.leads.observePendingLeads().first()).isNotEmpty()
                        if (case.name.startsWith("人工锁定") || case.name.startsWith("未绑定来源")) {
                            assertThat(lead.silent).isTrue()
                        }
                    }
                }
            } finally {
                repos.database.close()
            }
        }
    }

    @Test
    fun boundGroupClearOpenThroughOrchestrator_promotesActivityWithoutPendingLead() = runTest {
        val target = createMerchant("甜品商家A")
        watchSources.save(target.merchant.id, "甜品福利群", WatchSourceType.GROUP_CHAT)

        val result = orchestrator.handle(
            snap(title = "甜品福利群", text = "甜品商家A：明天 11:30 开团，栗子泥奶酪球", id = 192)
        )

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(groupBuys.observeActivities().first()).hasSize(1)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        val logs = auditRepository.observeLogs().first()
        assertThat(logs).hasSize(1)
    }

    @Test
    fun unboundChatWithoutFeature_afterOpenLead_isIgnoredWithoutLeadTextOrAuditLog_zeroAi() = runTest {
        val l2 = FakeL2ParserClient()
        val aiSink = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            globalKeywordsProvider = { preferences.observePreferences().first().globalKeywords },
            watchSources = watchSources,
            l2Client = l2,
        )
        val aiOrchestrator = NotificationCaptureOrchestrator(
            sink = aiSink,
            auditRepository = auditRepository,
            preferences = preferences,
        )

        val open = aiOrchestrator.handle(
            snap(text = "甜品商家A：明天 11:40 开团下单", id = 1),
        )
        assertThat(open.outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)

        clock.advanceByMillis(14_000L)
        val chat = aiOrchestrator.handle(
            snap(text = "[T3] 今天天气不错哈哈哈", id = 2),
        )

        // 未命中开团 / 接龙 / 截单特征的闲聊：不落第二条线索、不追加进既有线索正文、不写捕获日志。
        assertThat(chat.outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        val pending = leads.observePendingLeads().first()
        assertThat(pending).hasSize(1)
        assertThat(pending.single().rawText).doesNotContain("天气")
        assertThat(pending.single().rawText).doesNotContain("哈哈")
        assertThat(auditRepository.observeLogs().first()).hasSize(1)
        assertThat(l2.callCount).isEqualTo(0)
    }

    @Test
    fun plainChatAlone_isIgnoredWithoutLeadAuditLogOrAiCall() = runTest {
        val l2 = FakeL2ParserClient()
        val aiSink = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            globalKeywordsProvider = { preferences.observePreferences().first().globalKeywords },
            watchSources = watchSources,
            l2Client = l2,
        )
        val aiOrchestrator = NotificationCaptureOrchestrator(
            sink = aiSink,
            auditRepository = auditRepository,
            preferences = preferences,
        )

        val result = aiOrchestrator.handle(
            snap(text = "[T3] 今天天气不错哈哈哈", id = 1),
        )

        assertThat(result.outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(auditRepository.observeLogs().first()).isEmpty()
        assertThat(l2.callCount).isEqualTo(0)
    }

    @Test
    fun atAllWithoutFeatureKeywords_stillLandsLead_withoutAiCall() = runTest {
        val l2 = FakeL2ParserClient()
        val aiSink = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            globalKeywordsProvider = { preferences.observePreferences().first().globalKeywords },
            watchSources = watchSources,
            l2Client = l2,
        )
        val aiOrchestrator = NotificationCaptureOrchestrator(
            sink = aiSink,
            auditRepository = auditRepository,
            preferences = preferences,
        )

        // @所有人 是明确的召集信号：正文不含开团 / 接龙 / 截单词也应留线索，方便用户回看。
        val result = aiOrchestrator.handle(
            snap(text = "@所有人 下午的取餐点改到3栋楼下", id = 2),
        )

        assertThat(result.outcome).isNotEqualTo(GroupBuyCaptureOutcome.Ignored)
        val pending = leads.observePendingLeads().first()
        assertThat(pending).hasSize(1)
        assertThat(pending.single().rawText).contains("3栋楼下")
        assertThat(l2.callCount).isEqualTo(0)
    }

    private class RecordingSavePort : GroupBuyActivitySavePort {
        val saved = mutableListOf<String>()
        override suspend fun onActivitySaved(activityId: String) { saved += activityId }
    }

    private class RecordingAlertPort : CaptureAlertPort {
        val alerts = mutableListOf<CaptureAlert>()
        override fun show(alert: CaptureAlert) { alerts += alert }
    }

    //endregion
}

