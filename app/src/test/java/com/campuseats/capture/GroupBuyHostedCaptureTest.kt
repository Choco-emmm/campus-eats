package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.AiModule
import com.campuseats.parser.AuditedL2Transport
import com.campuseats.parser.ByokConfig
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.OpenAiCompatibleL2Client
import com.campuseats.parser.ParseMode
import com.campuseats.parser.ParseInput
import com.campuseats.parser.TokenUsage
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.AiEgressAuditRepository
import com.campuseats.storage.AiTokenUsageRepository
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.WatchSource
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2ParserClient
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
import java.net.SocketTimeoutException

/** 测试用假排程：不做真实 sleep，待触发动作由测试协程内同步执行；记录每次重排的延迟供断言。 */
class FakeHostedBatchScheduler : HostedBatchScheduler {
    data class Scheduled(val delayMillis: Long, val action: suspend () -> Unit)

    val scheduled = mutableMapOf<String, Scheduled>()

    override fun schedule(sourceKey: String, delayMillis: Long, action: suspend () -> Unit) {
        scheduled[sourceKey] = Scheduled(delayMillis, action)
    }

    override fun cancel(sourceKey: String) {
        scheduled.remove(sourceKey)
    }

    /** 同步执行某来源待触发动作（在调用协程内运行）。 */
    suspend fun runDue(sourceKey: String) {
        scheduled.remove(sourceKey)?.action?.invoke()
    }

    fun pendingDelay(sourceKey: String): Long? = scheduled[sourceKey]?.delayMillis
}

/**
 * 来源级 AI 托管：防抖合批、结构化动作落地、失败降级、零外发边界、私人备注剔除、审计与 Token 统计。
 * 防抖计时经注入的假时钟与假排程器驱动，不做真实等待。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyHostedCaptureTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var scheduler: FakeHostedBatchScheduler
    private lateinit var coordinator: HostedDebounceCoordinator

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
        leads = CaptureLeadRepository(database, clock, groupBuys)
        watchSources = WatchSourceRepository(database, clock)
        scheduler = FakeHostedBatchScheduler()
        coordinator = HostedDebounceCoordinator(clock = clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun service(l2: L2ParserClient, dismissalPort: GroupBuyDismissalPort = NoOpGroupBuyDismissalPort) =
        GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
            l2Client = l2,
            hostedCoordinator = coordinator,
            hostedScheduler = scheduler,
            dismissalPort = dismissalPort,
        )

    private suspend fun seedMerchantAndHostedSource(
        name: String = "甜品商家A",
        sourceName: String = "甜品福利群",
        note: String? = null,
    ): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
            stance = MerchantStance.TO_EXPLORE,
            notes = note,
            channels = listOf(
                ChannelEntryDraft(
                    platform = com.campuseats.storage.ChannelPlatform.WECHAT_GROUP,
                    label = "群接龙",
                    rawTarget = "campus-eats://group/$name",
                    isPreferred = true,
                ),
            ),
        ),
    ).also { merchant ->
        watchSources.save(
            merchantId = merchant.merchant.id,
            sourceName = sourceName,
            sourceType = WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.AI_HOSTED,
        )
    }

    //region AC1：15 秒静默合批；持续来消息 30 秒强制触发

    @Test
    fun debounce_coalescesBurstWithinSilenceWindow_intoSingleModelCall() = runTest {
        seedMerchantAndHostedSource()
        val l2 = FakeL2ParserClient(Result.success("""{"action":"SKIP"}"""))
        val svc = service(l2)

        svc.ingestNotification("甜品福利群", "m1", "甜品商家A 开团卡片", now)
        clock.advanceByMillis(2_000)
        svc.ingestNotification("甜品福利群", "m2", "栗子泥奶酪球 13.8 元", now)
        clock.advanceByMillis(3_000)
        svc.ingestNotification("甜品福利群", "m3", "明天 11:40 自取", now)

        // 静默窗口内连发：重排到最后一条 +15 秒。
        assertThat(scheduler.pendingDelay("甜品福利群")).isEqualTo(15_000L)
        clock.advanceByMillis(15_000)
        scheduler.runDue("甜品福利群")

        assertThat(l2.callCount).isEqualTo(1)
        val outbound: ParseInput = l2.calls.single()
        assertThat(outbound.text).contains("栗子泥奶酪球 13.8 元")
        assertThat(outbound.text).contains("明天 11:40 自取")
    }

    @Test
    fun debounce_continuousMessages_forceFireAtMaxWait() = runTest {
        seedMerchantAndHostedSource()
        val l2 = FakeL2ParserClient(
            Result.success(
                """{"action":"CREATE","supplyMode":"CAMPUS_GROUP_MEAL","summary":"栗子泥奶酪球合集"}""",
            ),
        )
        val svc = service(l2)

        svc.ingestNotification("甜品福利群", "m1", "甜品商家A 开团", now)
        clock.advanceByMillis(10_000)
        svc.ingestNotification("甜品福利群", "m2", "栗子泥奶酪球 13.8 元", now)
        clock.advanceByMillis(10_000)
        svc.ingestNotification("甜品福利群", "m3", "明天 11:40 自取", now)

        // 持续来消息：最迟首条 +30 秒强制触发，仍合并为一次调用。
        assertThat(scheduler.pendingDelay("甜品福利群")).isEqualTo(10_000L)
        clock.advanceByMillis(10_000)
        scheduler.runDue("甜品福利群")

        assertThat(l2.callCount).isEqualTo(1)
        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.first().summary).contains("栗子泥奶酪球合集")
    }

    //endregion

    //region AC2：四种结构化动作分别落到正确结果

    @Test
    fun hostedAction_createActivity_landsNewActivity() = runTest {
        seedMerchantAndHostedSource()
        val l2 = FakeL2ParserClient(
            Result.success(
                """
                {
                  "action": "CREATE",
                  "supplyMode": "CAMPUS_GROUP_MEAL",
                  "openAt": "2025-10-10 11:40",
                  "cutoffAt": "2025-10-10 11:30",
                  "pickupAt": "2025-10-10 11:40",
                  "pickupPointRaw": "三饭",
                  "summary": "栗子泥奶酪球 13.8 元"
                }
                """.trimIndent(),
            ),
        )
        val svc = service(l2)

        svc.ingestNotification("甜品福利群", "m1", "甜品商家A：明天团开啦", now)
        clock.advanceByMillis(15_000)
        scheduler.runDue("甜品福利群")

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        with(activities.first()) {
            assertThat(summary).isEqualTo("栗子泥奶酪球 13.8 元")
            assertThat(activityMode).isEqualTo(GroupBuyActivityMode.CAMPUS_GROUP_MEAL)
            assertThat(pickupPointRaw).isEqualTo("三饭")
            assertThat(openAtEpochMillis).isNotNull()
        }
    }

    @Test
    fun hostedAction_mergeUpdate_targetsSpecifiedActivity() = runTest {
        val merchant = seedMerchantAndHostedSource()
        val existing = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                pickupAtEpochMillis = now + 90 * 60_000L,
                summary = "",
                autoCaptured = true,
            ),
        )
        val l2 = FakeL2ParserClient(
            Result.success(
                """
                {
                  "action": "MERGE_UPDATE",
                  "targetActivityId": "${existing.id}",
                  "summary": "栗子泥奶酪球 13.8 元"
                }
                """.trimIndent(),
            ),
        )
        val svc = service(l2)

        svc.ingestNotification("甜品福利群", "m1", "甜品商家A：补一下菜单", now)
        clock.advanceByMillis(15_000)
        scheduler.runDue("甜品福利群")

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.first().id).isEqualTo(existing.id)
        // 既有空白摘要由模型一句话摘要补缺。
        assertThat(activities.first().summary).isEqualTo("栗子泥奶酪球 13.8 元")
        // 模型未回传的时刻不被 null 覆写，沿用既有值。
        assertThat(activities.first().openAtEpochMillis).isEqualTo(existing.openAtEpochMillis)
        assertThat(activities.first().cutoffAtEpochMillis).isEqualTo(existing.cutoffAtEpochMillis)
        assertThat(activities.first().pickupAtEpochMillis).isEqualTo(existing.pickupAtEpochMillis)
    }

    @Test
    fun hostedAction_mergeUpdate_crossMealScope_isNotMergedIntoWrongSession() = runTest {
        val merchant = seedMerchantAndHostedSource()
        val zone = clock.zoneId()
        fun at(hour: Int, minute: Int): Long = java.time.LocalDate.of(2025, 10, 10)
            .atTime(hour, minute)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
        val lunchOpen = at(12, 0)
        val lunchCutoff = at(12, 30)
        val lunchPickup = at(12, 45)
        val dinnerOpen = at(18, 0)
        val dinnerCutoff = at(18, 30)
        val dinnerPickup = at(18, 45)
        val lunch = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = lunchOpen,
                cutoffAtEpochMillis = lunchCutoff,
                pickupAtEpochMillis = lunchPickup,
                summary = "午餐双拼 13.8 元",
                autoCaptured = true,
            ),
        )
        val l2 = FakeL2ParserClient(
            Result.success(
                """
                {
                  "action": "MERGE_UPDATE",
                  "targetActivityId": "${lunch.id}",
                  "openAt": "2025-10-10 18:00",
                  "cutoffAt": "2025-10-10 18:30",
                  "pickupAt": "2025-10-10 18:45",
                  "summary": "晚餐双拼 15 元"
                }
                """.trimIndent(),
            ),
        )
        val svc = service(l2)

        svc.ingestNotification("甜品福利群", "m1", "甜品商家A：明晚六点开团，双拼 15 元", now)
        clock.advanceByMillis(15_000)
        scheduler.runDue("甜品福利群")

        val activities = groupBuys.observeActivities().first()
        // 明晚的新团没有被并进明午：一场未多、一场未少。
        assertThat(activities).hasSize(2)
        val untouchedLunch = activities.single { it.id == lunch.id }
        assertThat(untouchedLunch.summary).isEqualTo("午餐双拼 13.8 元")
        assertThat(untouchedLunch.openAtEpochMillis).isEqualTo(lunchOpen)
        assertThat(untouchedLunch.cutoffAtEpochMillis).isEqualTo(lunchCutoff)
        assertThat(untouchedLunch.pickupAtEpochMillis).isEqualTo(lunchPickup)
        // AI 解析结果不丢，按晚餐场次落到新活动。
        val dinner = activities.single { it.id != lunch.id }
        assertThat(dinner.summary).isEqualTo("晚餐双拼 15 元")
        assertThat(dinner.openAtEpochMillis).isEqualTo(dinnerOpen)
        assertThat(dinner.cutoffAtEpochMillis).isEqualTo(dinnerCutoff)
        assertThat(dinner.pickupAtEpochMillis).isEqualTo(dinnerPickup)
    }

    @Test
    fun hostedAction_closeActivity_closesSpecifiedActivityThroughSharedChain() = runTest {
        val merchant = seedMerchantAndHostedSource()
        val existing = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                summary = "双拼 13.8 元",
            ),
        )
        val dismissed = mutableListOf<String>()
        val dismissalPort = object : GroupBuyDismissalPort {
            override suspend fun dismissActivity(activityId: String) {
                dismissed += activityId
            }
        }
        val l2 = FakeL2ParserClient(
            Result.success(
                """{"action":"STOP_CLOSE","targetActivityId":"${existing.id}"}""",
            ),
        )
        val svc = service(l2, dismissalPort)

        svc.ingestNotification("甜品福利群", "m1", "甜品商家A：今天停接", now)
        clock.advanceByMillis(15_000)
        scheduler.runDue("甜品福利群")

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.first().isClosed).isTrue()
        assertThat(dismissed).containsExactly(existing.id)
    }

    @Test
    fun hostedAction_skip_persistsNothing() = runTest {
        seedMerchantAndHostedSource()
        val l2 = FakeL2ParserClient(Result.success("""{"action":"SKIP"}"""))
        val svc = service(l2)

        svc.ingestNotification("甜品福利群", "m1", "甜品商家A：闲聊一句", now)
        clock.advanceByMillis(15_000)
        scheduler.runDue("甜品福利群")

        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    @Test
    fun hostedAction_mergeUpdate_keepsProtectedActivityUntouched() = runTest {
        val merchant = seedMerchantAndHostedSource()
        val existing = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                pickupAtEpochMillis = now + 90 * 60_000L,
                summary = "手工旧摘要",
                pickupPointRaw = "三饭",
                autoCaptured = false,
            ),
        )
        val l2 = FakeL2ParserClient(
            Result.success(
                """
                {
                  "action": "MERGE_UPDATE",
                  "targetActivityId": "${existing.id}",
                  "openAt": "2025-10-09 13:00",
                  "cutoffAt": "2025-10-09 14:00",
                  "summary": "AI 新摘要",
                  "pickupPointRaw": "二饭"
                }
                """.trimIndent(),
            ),
        )
        val svc = service(l2)

        svc.ingestNotification("甜品福利群", "m1", "甜品商家A：改一下菜单", now)
        clock.advanceByMillis(15_000)
        scheduler.runDue("甜品福利群")

        val saved = groupBuys.observeActivities().first().single()
        assertThat(saved.id).isEqualTo(existing.id)
        assertThat(saved.summary).isEqualTo("手工旧摘要")
        assertThat(saved.openAtEpochMillis).isEqualTo(existing.openAtEpochMillis)
        assertThat(saved.cutoffAtEpochMillis).isEqualTo(existing.cutoffAtEpochMillis)
        assertThat(saved.pickupAtEpochMillis).isEqualTo(existing.pickupAtEpochMillis)
        assertThat(saved.pickupPointRaw).isEqualTo("三饭")
        assertThat(saved.disposition).isEqualTo(GroupBuyDisposition.PENDING)
        assertThat(saved.manuallyEdited).isTrue()
    }

    @Test
    fun twoBoundSources_dueTogether_applyEachOwnSnapshot() = runTest {
        seedMerchantAndHostedSource(name = "甜品商家A", sourceName = "群A")
        seedMerchantAndHostedSource(name = "烘焙商家B", sourceName = "群B")
        val l2 = FakeL2ParserClient(Result.success("""{"action":"SKIP"}"""))
        val svc = service(l2)

        svc.ingestNotification("群A", "m1", "甜品商家A 明天 11:40 开团", now)
        svc.ingestNotification("群B", "m1", "烘焙商家B 明天 17:00 自取", now)
        clock.advanceByMillis(15_000)
        scheduler.runDue("群A")
        scheduler.runDue("群B")

        assertThat(l2.callCount).isEqualTo(2)
        val callA = l2.calls.single { it.sourceLabel == "群A" }
        assertThat(callA.text).contains("甜品商家A")
        assertThat(callA.text).contains("甜品商家A 明天 11:40 开团")
        val callB = l2.calls.single { it.sourceLabel == "群B" }
        assertThat(callB.text).contains("烘焙商家B")
        assertThat(callB.text).contains("烘焙商家B 明天 17:00 自取")
        assertThat(callB.text).doesNotContain("甜品商家A")
    }

    @Test
    fun hostedAction_rejectsUnknownTargetActivityId_fallsBackToLocal() = runTest {
        val merchant = seedMerchantAndHostedSource()
        val existing = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                summary = "既有摘要",
                autoCaptured = true,
            ),
        )
        val l2 = FakeL2ParserClient(
            Result.success("""{"action":"MERGE_UPDATE","targetActivityId":"unknown-id","summary":"瞎编目标"}"""),
        )
        val svc = service(l2)

        svc.ingestNotification("甜品福利群", "m1", "甜品商家A：明天 11:40 开团下单", now)
        clock.advanceByMillis(15_000)
        scheduler.runDue("甜品福利群")

        assertThat(l2.callCount).isEqualTo(1)
        // 上下文必须带上既有活动 id，供模型回指；未知目标 id 视为非法并回退本地兜底。
        assertThat(l2.calls.single().text).contains(existing.id)

        val savedList = groupBuys.observeActivities().first()
        val saved = savedList.first { it.id == existing.id }
        assertThat(saved.summary).doesNotContain("瞎编目标")
        assertThat(savedList.all { !it.summary.contains("瞎编目标") }).isTrue()
        val persisted = savedList + leads.observePendingLeads().first()
        assertThat(persisted).isNotEmpty()
    }

    //endregion

    //region AC3：断网 / 未配齐 / 模型报错 → 本地兜底成功落盘，通知不丢

    @Test
    fun hostedCallFailure_fallsBackToLocalRuleAndPersistsNotification() = runTest {
        seedMerchantAndHostedSource()
        val l2 = FakeL2ParserClient(Result.failure(SocketTimeoutException("read timed out")))
        val svc = service(l2)

        svc.ingestNotification("甜品福利群", "m1", "甜品商家A：明天 11:40 开团下单", now)
        clock.advanceByMillis(15_000)
        scheduler.runDue("甜品福利群")

        assertThat(l2.callCount).isEqualTo(1)
        val persisted = groupBuys.observeActivities().first() + leads.observePendingLeads().first()
        assertThat(persisted).isNotEmpty()
    }

    @Test
    fun hostedNotConfigured_fallsBackToLocalWithoutLosingNotification() = runTest {
        seedMerchantAndHostedSource()
        val auditRepo = AiEgressAuditRepository(database, clock)
        val usageRepo = AiTokenUsageRepository(database, clock)
        val delegate = FakeL2Transport()
        val transport = AuditedL2Transport(delegate, auditRepo, usageRepo, clock, redactBeforeSend = { true })
        val client = OpenAiCompatibleL2Client(
            configProvider = { ByokConfig(baseUrl = "", modelName = "", apiKey = null) },
            transport = transport,
        )
        val svc = service(client)

        svc.ingestNotification("甜品福利群", "m1", "甜品商家A：明天 11:40 开团下单", now)
        clock.advanceByMillis(15_000)
        scheduler.runDue("甜品福利群")

        // 未配齐不构造外网请求；本地兜底仍落盘。
        assertThat(delegate.callCount).isEqualTo(0)
        val persisted = groupBuys.observeActivities().first() + leads.observePendingLeads().first()
        assertThat(persisted).isNotEmpty()
    }

    //endregion

    //region AC4：未开托管、未绑定来源的链路零外发

    @Test
    fun localOnlySourceAndUnboundLink_makeZeroEgressCalls() = runTest {
        val merchant = seedMerchantAndHostedSource()
        watchSources.save(
            merchantId = merchant.merchant.id,
            sourceName = "本地规则群",
            sourceType = WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.LOCAL_ONLY,
        )
        val l2 = FakeL2ParserClient(Result.success("""{"action":"SKIP"}"""))
        val svc = service(l2)

        svc.ingestNotification("本地规则群", "m1", "甜品商家A：明天 11:40 开团下单", now)
        svc.ingestNotification("陌生群", "m2", "甜品商家A：明天 12:00 自取", now)

        assertThat(l2.callCount).isEqualTo(0)
    }

    //endregion

    //region AC5：外发载荷不出现商家私人备注

    @Test
    fun hostedPayload_omitsPrivateMerchantNotes() = runTest {
        val secret = "老板留的暗号m9x2"
        seedMerchantAndHostedSource(note = secret)
        val auditRepo = AiEgressAuditRepository(database, clock)
        val usageRepo = AiTokenUsageRepository(database, clock)
        val delegate = FakeL2Transport(
            Result.success("""{"choices":[{"message":{"content":"{}"}}],"usage":{"prompt_tokens":6,"completion_tokens":3,"total_tokens":9}}"""),
        )
        val transport = AuditedL2Transport(delegate, auditRepo, usageRepo, clock, redactBeforeSend = { true })
        val client = OpenAiCompatibleL2Client(
            configProvider = { ByokConfig("https://api.example.com", "demo-model", "sk-test-key") },
            transport = transport,
        )
        val svc = service(client)

        svc.ingestNotification("甜品福利群", "m1", "甜品商家A：明天团开啦", now)
        clock.advanceByMillis(15_000)
        scheduler.runDue("甜品福利群")

        val outbound = delegate.requests.single()
        assertThat(outbound.userText).doesNotContain(secret)
        val auditLogs = auditRepo.observeLogs().first()
        assertThat(auditLogs.single().summary).doesNotContain(secret)
    }

    //endregion

    //region AC6：每次托管调用同时写外发审计与 Token 统计

    @Test
    fun hostedCall_writesEgressAuditAndTokenUsage() = runTest {
        seedMerchantAndHostedSource()
        val auditRepo = AiEgressAuditRepository(database, clock)
        val usageRepo = AiTokenUsageRepository(database, clock)
        val delegate = FakeL2Transport(
            Result.success(
                """{"choices":[{"message":{"content":"{}"}}],"usage":{"prompt_tokens":14,"completion_tokens":9,"total_tokens":23}}""",
            ),
        )
        val transport = AuditedL2Transport(delegate, auditRepo, usageRepo, clock, redactBeforeSend = { true })
        val client = OpenAiCompatibleL2Client(
            configProvider = { ByokConfig("https://api.example.com", "demo-model", "sk-test-key") },
            transport = transport,
        )
        val svc = service(client)

        svc.ingestNotification("甜品福利群", "m1", "甜品商家A：明天团开啦", now)
        clock.advanceByMillis(15_000)
        scheduler.runDue("甜品福利群")

        val logs = auditRepo.observeLogs().first()
        assertThat(logs).hasSize(1)
        with(logs.single()) {
            assertThat(module).isEqualTo(AiModule.NOTIFY_HOSTED)
            assertThat(sourceLabel).isEqualTo("甜品福利群")
            assertThat(usage).isEqualTo(TokenUsage(14, 9, 23))
        }
        val today = usageRepo.observeTodayByModule().first()
        assertThat(today[AiModule.NOTIFY_HOSTED]).isEqualTo(TokenUsage(14, 9, 23))
    }

    //endregion

    //region AC7：防抖与超时由虚拟时钟 / 注入调度器驱动，无真实等待

    @Test
    fun debounceTimers_drivenByVirtualScheduler_noRealWait() = runTest {
        val sourceKey = "甜品福利群"
        val context = HostedSourceContext(
            watch = WatchSource(
                id = "w1",
                merchantId = "m1",
                sourceName = sourceKey,
                sourceType = WatchSourceType.GROUP_CHAT,
                enabled = true,
                createdAtEpochMillis = now,
            ),
            channelTarget = null,
            isOwnMessage = false,
        )
        coordinator.offer(sourceKey, "第一条：开团卡片", context, now)
        clock.advanceByMillis(10_000)
        coordinator.offer(sourceKey, "第二条：菜单与时间", context, now)

        // 距静默到期还差 5 秒、距强制到期还差 20 秒：不应触发。
        assertThat(coordinator.takeDue(now)).isEmpty()
        assertThat(coordinator.pendingCount()).isEqualTo(1)

        clock.advanceByMillis(15_000)
        val due = coordinator.takeDue(now)
        assertThat(due).hasSize(1)
        assertThat(due.single().messages).containsExactly("第一条：开团卡片", "第二条：菜单与时间")
        assertThat(coordinator.pendingCount()).isEqualTo(0)
    }

    //endregion
}

