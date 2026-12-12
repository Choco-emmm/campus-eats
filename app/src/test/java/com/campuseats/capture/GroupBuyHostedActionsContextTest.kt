package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.ParseMode
import com.campuseats.parser.ParseInput
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.ActivityStageRules
import com.campuseats.storage.BookingState
import com.campuseats.storage.CaptureAuditLogRepository
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.DurableInboxRepository
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.InboxEnqueueRequest
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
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

/**
 * ADR-0017 spec #242 / issue #244：来源级滑动上下文窗口 + `actions[]` 多动作原子执行 +
 * 幂等防重 + 低置信度直落待核实活动（不写捕获线索）。
 *
 * 消费段经持久化收件箱落库：测试注入假 L2 与假排程器，不做真实等待。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyHostedActionsContextTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var inbox: DurableInboxRepository
    private lateinit var audit: CaptureAuditLogRepository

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
        inbox = DurableInboxRepository(database, clock)
        audit = CaptureAuditLogRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun seedMerchantAndHostedSource(
        name: String = "甜品商家A",
        sourceName: String = "甜品福利群",
    ) = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
            stance = MerchantStance.TO_EXPLORE,
            channels = listOf(
                ChannelEntryDraft(
                    platform = com.campuseats.storage.ChannelPlatform.WECHAT_GROUP,
                    label = "群接龙",
                    rawTarget = "campus-eats://group/$sourceName",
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

    private fun buildConsumer(l2: FakeL2ParserClient) = DurableInboxConsumerService(
        inbox = inbox,
        sink = captureService(l2),
        scheduler = FakeInboxScheduler(),
        clock = clock,
        auditRepository = audit,
        watchSources = watchSources,
    )

    private fun captureService(l2: FakeL2ParserClient) = GroupBuyCaptureService(
        ocrEngine = FakeOcrEngine(),
        merchants = merchants,
        leadRepository = leads,
        groupBuyRepository = groupBuys,
        clock = clock,
        watchSources = watchSources,
        l2Client = l2,
        hostedCoordinator = null,
        hostedScheduler = null,
    )

    private suspend fun enqueue(sourceKey: String, id: String, text: String, at: Long) = inbox.enqueue(
        InboxEnqueueRequest(
            sourceKey = sourceKey,
            messageId = id,
            text = text,
            epochMillis = at,
        ),
    )

    //region AC1：跨分钟接力消息拼接滑动上下文，拼出完整活动

    @Test
    fun relay_messages_acrossMinutes_historyAndCurrentSections_assembleCompleteActivity() = runTest {
        val merchant = seedMerchantAndHostedSource()

        // 第一轮：菜单消息先到，模型判 SKIP，条目落库后进入滑动历史窗口。
        val skipL2 = FakeL2ParserClient(Result.success("""{"action":"SKIP"}"""))
        val firstConsumer = buildConsumer(skipL2)
        enqueue("甜品福利群", "m1", "今日菜单：栗子泥奶酪球 13.8 元，芋泥小贝 12.8 元", now)
        firstConsumer.processDue()

        // 第二轮：无正文小程序卡片 + 补取餐点；历史菜单随窗口一并注入上下文。
        val hostedL2 = FakeL2ParserClient(
            Result.success(
                """
                {"actions":[{"action":"CREATE","supplyMode":"CAMPUS_GROUP_MEAL",
                  "cutoffAt":"2025-10-10 11:30","pickupAt":"2025-10-10 11:40",
                  "pickupPointRaw":"三饭","summary":"栗子泥奶酪球合集","confidence":"HIGH"}]}
                """.trimIndent(),
            ),
        )
        val secondConsumer = buildConsumer(hostedL2)
        clock.advanceByMillis(2 * 60_000L)
        enqueue("甜品福利群", "m2", "[小程序卡片]", now)
        clock.advanceByMillis(2 * 60_000L)
        enqueue("甜品福利群", "m3", "取餐点三饭，明天 11:40 自取", now)
        secondConsumer.processDue()

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        val activity = activities.single()
        assertThat(activity.merchantId).isEqualTo(merchant.merchant.id)
        assertThat(activity.summary).contains("栗子泥奶酪球合集")
        assertThat(activity.pickupPointRaw).isEqualTo("三饭")
        assertThat(activity.pickupAtEpochMillis).isNotNull()
        assertThat(activity.cutoffAtEpochMillis).isNotNull()

        // 第二轮外发载荷：历史上下文与本次新消息分段标注，历史菜单在上下文段内。
        val outbound: ParseInput = hostedL2.calls.single()
        assertThat(outbound.text).contains("历史上下文")
        assertThat(outbound.text).contains("本次待处理新消息")
        assertThat(outbound.text).contains("栗子泥奶酪球 13.8 元")
        assertThat(outbound.text).contains("[小程序卡片]")
        assertThat(outbound.text).contains("取餐点三饭")
    }

    //endregion

    //region AC2：单条公告「截旧开新 + 午晚连开」，actions[] 顺序原子落地

    @Test
    fun single_announcement_stopOld_openLunchAndDinner_actionsAtomic() = runTest {
        val merchant = seedMerchantAndHostedSource()
        val existing = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = now - 60 * 60_000L,
                cutoffAtEpochMillis = now + 60 * 60_000L,
                pickupAtEpochMillis = now + 90 * 60_000L,
                summary = "昨日午场",
                autoCaptured = true,
            ),
        )

        val l2 = FakeL2ParserClient(
            Result.success(
                """
                {"actions":[
                  {"action":"STOP_CLOSE","targetActivityId":"${existing.id}"},
                  {"action":"CREATE","supplyMode":"CAMPUS_GROUP_MEAL",
                    "openAt":"2025-10-10 11:40","cutoffAt":"2025-10-10 11:30","pickupAt":"2025-10-10 11:40",
                    "summary":"午场 栗子泥奶酪球","confidence":"HIGH"},
                  {"action":"CREATE","supplyMode":"CAMPUS_GROUP_MEAL",
                    "openAt":"2025-10-10 17:00","cutoffAt":"2025-10-10 16:30","pickupAt":"2025-10-10 17:00",
                    "summary":"晚场 甜品合集","confidence":"HIGH"}
                ]}
                """.trimIndent(),
            ),
        )
        val consumer = buildConsumer(l2)
        enqueue("甜品福利群", "m1", "明天午晚两场开团，旧场截止", now)
        consumer.processDue()

        val activities = groupBuys.observeActivities().first()
        val closed = activities.filter { it.isClosed }
        assertThat(closed.map { it.id }).contains(existing.id)

        val opened = activities.filter { !it.isClosed }
        assertThat(opened).hasSize(2)
        assertThat(opened.map { it.mealSlot.toString() })
            .containsExactly("LUNCH", "DINNER")
        assertThat(opened.any { it.summary == "午场 栗子泥奶酪球" }).isTrue()
        assertThat(opened.any { it.summary == "晚场 甜品合集" }).isTrue()

        // 多动作落地不产生捕获线索。
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    //endregion

    //region AC3：幂等防重 —— 重复消费 / 重试只落一次开团活动

    @Test
    fun repeated_consumption_sameScope_doesNotDuplicateActivity() = runTest {
        seedMerchantAndHostedSource()
        val l2 = FakeL2ParserClient(
            Result.success(
                """
                {"actions":[{"action":"CREATE","supplyMode":"CAMPUS_GROUP_MEAL",
                  "cutoffAt":"2025-10-10 11:30","pickupAt":"2025-10-10 11:40",
                  "summary":"栗子泥奶酪球合集","confidence":"HIGH"}]}
                """.trimIndent(),
            ),
        )
        val consumer = buildConsumer(l2)

        enqueue("甜品福利群", "m1", "栗子泥奶酪球合集，明天 11:40 自取", now)
        consumer.processDue()

        // 模拟重试：同归场键消息再次入队并消费一次。
        enqueue("甜品福利群", "m1-retry", "栗子泥奶酪球合集，明天 11:40 自取", now)
        consumer.processDue()

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.first().summary).contains("栗子泥奶酪球合集")
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    //endregion

    //region AC4：低置信度 / 缺关键时间直落待核实活动，线索表无新增

    @Test
    fun low_confidence_create_landsVerificationActivity_withoutLead() = runTest {
        seedMerchantAndHostedSource()
        val l2 = FakeL2ParserClient(
            Result.success(
                """
                {"actions":[{"action":"CREATE","supplyMode":"CAMPUS_GROUP_MEAL",
                  "summary":"好像有甜品团","confidence":"LOW"}]}
                """.trimIndent(),
            ),
        )
        val consumer = buildConsumer(l2)
        enqueue("甜品福利群", "m1", "群里说好像有个甜品团，时间待定", now)
        consumer.processDue()

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        val activity = activities.single()
        assertThat(activity.bookingState).isEqualTo(BookingState.UNKNOWN)
        assertThat(activity.mealDateEpochDay).isNull()
        assertThat(activity.mealSlot).isNull()
        assertThat(activity.summary).startsWith("AI 推测·待核实：")
        assertThat(ActivityStageRules.derive(activity, now).toString()).isEqualTo("PENDING_VERIFICATION")

        // 直落待核实活动，不写捕获线索。
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    @Test
    fun create_missingKeyTime_landsVerificationActivity_withoutLead() = runTest {
        seedMerchantAndHostedSource()
        val l2 = FakeL2ParserClient(
            Result.success(
                """
                {"actions":[{"action":"CREATE","summary":"栗子泥奶酪球合集","confidence":"HIGH"}]}
                """.trimIndent(),
            ),
        )
        val consumer = buildConsumer(l2)
        enqueue("甜品福利群", "m1", "栗子泥奶酪球合集开团", now)
        consumer.processDue()

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        val activity = activities.single()
        assertThat(ActivityStageRules.derive(activity, now).toString()).isEqualTo("PENDING_VERIFICATION")
        assertThat(activity.summary).startsWith("AI 推测·待核实：")
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    //endregion
}
