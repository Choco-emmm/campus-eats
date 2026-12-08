package com.campuseats.notify

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.capture.GroupBuyCaptureOutcome
import com.campuseats.capture.GroupBuyCaptureService
import com.campuseats.storage.CaptureAuditLogRepository
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeNotificationGateway
import com.campuseats.testutil.FakeOcrEngine
import com.google.common.truth.Truth.assertThat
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

/**
 * #18 端到端防误清闭环：薄通知端口 Fake + 真实 Room 内存库 + FakeClock。
 * 覆盖动态渠道匹配、噪声过滤、停接联动，以及每条 `cancelNotification` 红线反例。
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
    private lateinit var auditRepository: CaptureAuditLogRepository
    private lateinit var gateway: FakeNotificationGateway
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
        auditRepository = CaptureAuditLogRepository(database, clock)
        gateway = FakeNotificationGateway()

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
        preferences = UserPreferencesRepository(dataStore)

        sink = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
        )
        orchestrator = NotificationCaptureOrchestrator(
            sink = sink,
            auditRepository = auditRepository,
            preferences = preferences,
            gateway = gateway,
            clock = clock,
        )
    }

    @After
    fun tearDown() {
        prefsScope.cancel()
        database.close()
    }

    private suspend fun setupWhitelist(autoCleanWechatGroup: Boolean = false) {
        preferences.setWechatGroupWhitelist(listOf("甜品团"))
        preferences.setAutoCleanWechatGroup(autoCleanWechatGroup)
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
        id: Int = 1,
        tag: String? = null,
    ) = NotificationSnapshot(
        packageName = packageName,
        channelId = channelId,
        category = category,
        title = title,
        text = text,
        key = "0|$packageName|$id|null|10001",
        tag = tag,
        id = id,
        postTimeMillis = now,
    )

    @Test
    fun singlePersistedMessage_isCleaned_onlyWhenAutoCleanEnabled() = runTest {
        setupWhitelist(autoCleanWechatGroup = true)
        createMerchant()

        val result = orchestrator.handle(
            snap(text = "甜品商家A：明天 11:40 开团下单", id = 7, tag = "tag-7"),
        )

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(result.cleaned).isTrue()
        assertThat(gateway.cancelled).hasSize(1)
        assertThat(gateway.cancelled.first().id).isEqualTo(7)
        assertThat(gateway.cancelled.first().tag).isEqualTo("tag-7")

        val logs = auditRepository.observeLogs().first()
        assertThat(logs).hasSize(1)
        val log = logs.first()
        assertThat(log.cleaned).isTrue()
        assertThat(log.activityId).isNotNull()
        assertThat(log.leadId).isNull()
    }

    @Test
    fun redLine_autoCleanDisabled_doesNotCleanPersistedMessage() = runTest {
        setupWhitelist(autoCleanWechatGroup = false)
        createMerchant()

        val result = orchestrator.handle(snap(text = "甜品商家A：明天 11:40 开团下单"))

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(result.cleaned).isFalse()
        assertThat(gateway.cancelled).isEmpty()
        assertThat(auditRepository.observeLogs().first().first().cleaned).isFalse()
    }

    @Test
    fun redLine_foldedNotification_defaultOnlyCapturesDoesNotClean() = runTest {
        setupWhitelist(autoCleanWechatGroup = true)
        createMerchant()

        val result = orchestrator.handle(
            snap(text = "[3条]甜品商家A：明天 11:40 开团下单"),
        )

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(result.cleaned).isFalse()
        assertThat(gateway.cancelled).isEmpty()
    }

    @Test
    fun foldedNotification_isCleaned_whenGroupForceCleanEnabled() = runTest {
        setupWhitelist(autoCleanWechatGroup = true)
        preferences.setForceCleanFoldedGroup("甜品团", enabled = true)
        createMerchant()

        val result = orchestrator.handle(
            snap(text = "[3条]甜品商家A：明天 11:40 开团下单"),
        )

        assertThat(result.cleaned).isTrue()
        assertThat(gateway.cancelled).hasSize(1)
    }

    @Test
    fun redLine_voipChannel_isIgnoredAndNeverCleaned() = runTest {
        setupWhitelist(autoCleanWechatGroup = true)

        val result = orchestrator.handle(
            snap(
                channelId = "voip_norify_channel_silent1751631527047",
                category = "call",
                title = "通话邀请",
                text = "语音通话",
            ),
        )

        assertThat(result.decision).isInstanceOf(ChannelDecision.Rejected::class.java)
        assertThat((result.decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.VOIP_CALL_CHANNEL)
        assertThat(result.cleaned).isFalse()
        assertThat(gateway.cancelled).isEmpty()
        val log = auditRepository.observeLogs().first().first()
        assertThat(log.rejectReason).isEqualTo(RejectReason.VOIP_CALL_CHANNEL.name)
    }

    @Test
    fun redLine_callCategory_isNeverCleaned() = runTest {
        setupWhitelist(autoCleanWechatGroup = true)

        val result = orchestrator.handle(snap(category = "call", text = "通话"))

        assertThat((result.decision as ChannelDecision.Rejected).reason)
            .isEqualTo(RejectReason.VOIP_CALL_CHANNEL)
        assertThat(gateway.cancelled).isEmpty()
    }

    @Test
    fun redLine_fulfillmentNotice_isNotCleaned() = runTest {
        setupWhitelist(autoCleanWechatGroup = true)

        val result = orchestrator.handle(snap(text = "商家X: @所有人 到了"))

        assertThat((result.decision as ChannelDecision.Rejected).reason)
            .isEqualTo(RejectReason.FULFILLMENT_NOTICE)
        assertThat(gateway.cancelled).isEmpty()
    }

    @Test
    fun redLine_weidianOpsAndLogistics_areNeverCleaned() = runTest {
        preferences.setWeidianMerchantWhitelist(listOf("面包商家B"))
        preferences.setAutoCleanWeidian(true)

        val ops = orchestrator.handle(
            snap(
                packageName = "com.koudai.weidian.buyer",
                channelId = "mipush|com.koudai.weidian.buyer|default",
                title = "微店小游戏",
                text = "大包菜驾到！",
            ),
        )
        assertThat((ops.decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.WEIDIAN_OPS_MESSAGE)

        val logistics = orchestrator.handle(
            snap(
                packageName = "com.koudai.weidian.buyer",
                channelId = "mipush|com.koudai.weidian.buyer|101688",
                title = "面包商家B",
                text = "面包商家B: 付款成功！你购买的面包",
            ),
        )
        assertThat((logistics.decision as ChannelDecision.Rejected).reason).isEqualTo(RejectReason.WEIDIAN_LOGISTICS)

        assertThat(gateway.cancelled).isEmpty()
    }

    @Test
    fun redLine_sinkThrows_doesNotCleanAndRecordsFailure() = runTest {
        setupWhitelist(autoCleanWechatGroup = true)
        val failingSink = object : NotificationCaptureSink {
            override suspend fun ingestNotification(
                groupKey: String,
                messageId: String,
                text: String,
                epochMillis: Long,
                channelTarget: String?,
            ): GroupBuyCaptureOutcome = throw RuntimeException("db down")
        }
        val failingOrchestrator = NotificationCaptureOrchestrator(
            sink = failingSink,
            auditRepository = auditRepository,
            preferences = preferences,
            gateway = gateway,
            clock = clock,
        )

        val result = failingOrchestrator.handle(snap(text = "甜品商家A：明天 11:40 开团下单"))

        assertThat(result.cleaned).isFalse()
        assertThat(gateway.cancelled).isEmpty()
        val log = auditRepository.observeLogs().first().first()
        assertThat(log.outcome).isEqualTo("Failed")
        assertThat(log.cleaned).isFalse()
    }

    @Test
    fun redLine_noiseIgnoredByParser_isNotCleaned() = runTest {
        setupWhitelist(autoCleanWechatGroup = true)

        val result = orchestrator.handle(snap(text = "[转账] 已收款"))

        assertThat(result.outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(result.cleaned).isFalse()
        assertThat(gateway.cancelled).isEmpty()
    }

    @Test
    fun leadCreated_auditLinksLeadId_andIsNotCleanedWithoutAutoClean() = runTest {
        setupWhitelist(autoCleanWechatGroup = false)
        createMerchant()

        val result = orchestrator.handle(snap(text = "甜品商家A：明天中午菜单 开团"))

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        assertThat(result.cleaned).isFalse()
        val log = auditRepository.observeLogs().first().first()
        assertThat(log.leadId).isNotNull()
        assertThat(log.activityId).isNull()
    }

    @Test
    fun closedExisting_countsAsPersisted_andCanCleanWhenEligible() = runTest {
        setupWhitelist(autoCleanWechatGroup = true)
        val merchant = createMerchant()
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                summary = "双拼 13.8 元",
            )
        )

        val result = orchestrator.handle(snap(text = "甜品商家A：以上接龙都有，现在停接"))

        assertThat(result.outcome).isInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        assertThat(result.cleaned).isTrue()
        assertThat(gateway.cancelled).hasSize(1)
        val log = auditRepository.observeLogs().first().first()
        assertThat(log.activityId).isNotNull()
    }
}
