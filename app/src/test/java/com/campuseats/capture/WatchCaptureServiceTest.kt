package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.PickupPointDraft
import com.campuseats.storage.PickupPointRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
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
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WatchCaptureServiceTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leadRepository: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var pickupPoints: PickupPointRepository
    private lateinit var alerts: FakeCaptureAlertPort
    private lateinit var service: GroupBuyCaptureService

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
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
        watchSources = WatchSourceRepository(database, clock)
        pickupPoints = PickupPointRepository(database, clock)
        alerts = FakeCaptureAlertPort()
        service = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leadRepository,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
            alerts = alerts,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun merchant(
        name: String,
        supplyMode: SupplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
    ): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = supplyMode,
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

    /** 第二层「信号即开团」来源：打开开关后任何通知都成场；默认来源 [watchSources.save] 不开开关。 */
    private suspend fun saveSignalSource(
        merchantId: String,
        name: String,
        type: WatchSourceType,
    ) = watchSources.save(
        merchantId = merchantId,
        sourceName = name,
        sourceType = type,
        signalCreatesActivity = true,
    )

    private fun todayMillis(minuteOfDay: Int): Long =
        java.time.LocalDate.ofInstant(Instant.ofEpochMilli(now), zone)
            .atTime(minuteOfDay / 60, minuteOfDay % 60)
            .atZone(zone).toInstant().toEpochMilli()

    private fun yesterdayMillis(minuteOfDay: Int): Long =
        java.time.LocalDate.ofInstant(Instant.ofEpochMilli(now), zone).minusDays(1)
            .atTime(minuteOfDay / 60, minuteOfDay % 60)
            .atZone(zone).toInstant().toEpochMilli()

    @Test
    fun watchGroupAtAllBypassesOpenKeywordAndCreatesTodayActivity() = runTest {
        val target = merchant("甜品商家A")
        saveSignalSource(target.merchant.id, "甜品商家A团购群", WatchSourceType.GROUP_CHAT)

        val outcome = service.ingestNotification(
            groupKey = "甜品商家A团购群",
            messageId = "m1",
            text = "甜品商家A：@所有人 今晚 20:00 取餐，先到先得",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.merchantId).isEqualTo(target.merchant.id)
        assertThat(activity.pickupAtEpochMillis).isEqualTo(todayMillis(20 * 60))
        assertThat(activity.openAtEpochMillis).isEqualTo(now)
        assertThat(alerts.shown).hasSize(1)
        assertThat(alerts.shown.single().activityId).isEqualTo(activity.id)
    }

    @Test
    fun ordinaryGroupWithoutOpenKeyword_landsLeadButNoActivityOrAlert() = runTest {
        merchant("甜品商家A")

        val outcome = service.ingestNotification(
            groupKey = "随便一个宿舍群",
            messageId = "m1",
            text = "甜品商家A：@所有人 今晚 20:00 取餐，先到先得",
            epochMillis = now,
        )

        // 未绑定来源的 @所有人 有召集意图：只落线索供人工处理（#210 入口闸门口径），
        // 不自动建活动、不推送提醒；纯闲聊（无特征、无 @所有人）仍被静默丢弃。
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(alerts.shown).isEmpty()
    }

    @Test
    fun ordinaryGroupChatterWithoutFeatureStaysIgnored() = runTest {
        merchant("甜品商家A")

        val outcome = service.ingestNotification(
            groupKey = "随便一个宿舍群",
            messageId = "m1",
            text = "甜品商家A：今天好热啊，你们吃了吗",
            epochMillis = now,
        )

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(alerts.shown).isEmpty()
    }

    @Test
    fun watchDmMiniProgramCreatesActivityWithoutPickupTime() = runTest {
        val target = merchant("甜品商家A", supplyMode = SupplyMode.ONLINE_BAKERY)
        saveSignalSource(target.merchant.id, "甜品商家A客服", WatchSourceType.MERCHANT_DM)

        val outcome = service.ingestNotification(
            groupKey = "甜品商家A客服",
            messageId = "m1",
            text = "甜品商家A [小程序] 今天有新品上架，欢迎看看",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.pickupAtEpochMillis).isNull()
        assertThat(activity.cutoffAtEpochMillis).isNull()
        assertThat(activity.summary).doesNotContain("待补截单")
    }

    @Test
    fun watchDmSmallTalkWithoutAttachmentIsIgnored() = runTest {
        val target = merchant("甜品商家A")
        watchSources.save(
            target.merchant.id, "甜品商家A客服", WatchSourceType.MERCHANT_DM,
            triggerMode = TriggerMode.CONDITIONAL,
            triggerKeywords = listOf("开团", "下单", "接龙"),
        )

        val outcome = service.ingestNotification(
            groupKey = "甜品商家A客服",
            messageId = "m1",
            text = "可以的，好的亲",
            epochMillis = now,
        )

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun watchCampusMealReusesSameSessionLastActivityTimesAndMarksIt() = runTest {
        val target = merchant("甜品商家A")
        saveSignalSource(target.merchant.id, "甜品商家A团购群", WatchSourceType.GROUP_CHAT)
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = target.merchant.id,
                openAtEpochMillis = todayMillis(11 * 60) - 24 * 3_600_000L,
                cutoffAtEpochMillis = todayMillis(11 * 60 + 30) - 24 * 3_600_000L,
                pickupAtEpochMillis = todayMillis(12 * 60) - 24 * 3_600_000L,
                summary = "昨天的团",
            )
        )

        clock.setMillis(todayMillis(10 * 60))
        service.ingestNotification(
            groupKey = "甜品商家A团购群",
            messageId = "m1",
            text = "甜品商家A：@所有人 今天继续团，详情看群",
            epochMillis = now,
        )

        val activity = groupBuys.observeActivities().first().single { it.summary != "昨天的团" }
        // #259：收到已开团通知且原文无未来开订时刻时，openAt 取通知到达当下（10:00），仅沿用历史截单与取餐时刻。
        assertThat(activity.openAtEpochMillis).isEqualTo(todayMillis(10 * 60))
        assertThat(activity.cutoffAtEpochMillis).isEqualTo(todayMillis(11 * 60 + 30))
        assertThat(activity.pickupAtEpochMillis).isEqualTo(todayMillis(12 * 60))
        assertThat(activity.summary).contains("参考上次")
    }

    @Test
    fun sameDaySecondCaptureMergesInsteadOfDuplicating() = runTest {
        val target = merchant("甜品商家A", supplyMode = SupplyMode.ONLINE_BAKERY)
        saveSignalSource(target.merchant.id, "甜品商家A客服", WatchSourceType.MERCHANT_DM)

        service.ingestNotification(
            groupKey = "甜品商家A客服",
            messageId = "m1",
            text = "甜品商家A [链接] 限量吐司",
            epochMillis = now,
        )
        clock.advanceByMillis(60_000L)
        service.ingestNotification(
            groupKey = "甜品商家A客服",
            messageId = "m2",
            text = "甜品商家A [链接] 追加了贝果",
            epochMillis = now,
        )

        assertThat(groupBuys.observeActivities().first()).hasSize(1)
    }

    @Test
    fun foldedConversationReposts_sameSbnKey_produceSingleSession() = runTest {
        // 真机形态：微信把同会话折叠成「[33条]」，每来一条新消息都用同一个 sbn.key 重发整段，
        // 且正文逐步变长。无论落在 90 秒聚合窗口内还是窗口外，都只能产出 1 场。
        val target = merchant("吃吃吃", supplyMode = SupplyMode.CAMPUS_GROUP_MEAL)
        saveSignalSource(target.merchant.id, "吃吃吃 接龙群", WatchSourceType.GROUP_CHAT)
        val sbnKey = "0|com.tencent.mm|33|null|10086"
        val body = "吃吃吃：12.20 周日午餐｜吃吃吃 接龙 11:00-11:30 取餐 10份起送"

        service.ingestNotification("吃吃吃 接龙群", sbnKey, "[33条] $body", epochMillis = now)
        clock.advanceByMillis(30_000L)
        service.ingestNotification("吃吃吃 接龙群", sbnKey, "[33条] $body\n已拼 6 份", epochMillis = now)
        // 越过 90 秒聚合窗口：聚合器另起载荷，归场仍须靠场次身份收敛到同一场。
        clock.advanceByMillis(120_000L)
        service.ingestNotification("吃吃吃 接龙群", sbnKey, "[33条] $body\n已拼 9 份", epochMillis = now)

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.single().merchantId).isEqualTo(target.merchant.id)
        assertThat(activities.single().mealSlot).isEqualTo(CampusMealSlot.LUNCH)
    }

    @Test
    fun alertCoalescesWithinThirtySecondsPerSource() = runTest {
        val target = merchant("甜品商家A", supplyMode = SupplyMode.ONLINE_BAKERY)
        saveSignalSource(target.merchant.id, "甜品商家A客服", WatchSourceType.MERCHANT_DM)

        service.ingestNotification(
            groupKey = "甜品商家A客服",
            messageId = "m1",
            text = "甜品商家A [链接] 限量吐司",
            epochMillis = now,
        )
        clock.advanceByMillis(10_000L)
        service.ingestNotification(
            groupKey = "甜品商家A客服",
            messageId = "m2",
            text = "甜品商家A [小程序] 又补货了",
            epochMillis = now,
        )
        assertThat(alerts.shown).hasSize(1)

        clock.advanceByMillis(31_000L)
        service.ingestNotification(
            groupKey = "甜品商家A客服",
            messageId = "m3",
            text = "甜品商家A [小程序] 晚上再上一批",
            epochMillis = now,
        )
        assertThat(alerts.shown).hasSize(2)
    }

    @Test
    fun disabledAlertsStillWriteActivity() = runTest {
        val target = merchant("甜品商家A", supplyMode = SupplyMode.ONLINE_BAKERY)
        saveSignalSource(target.merchant.id, "甜品商家A客服", WatchSourceType.MERCHANT_DM)
        service = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = CaptureLeadRepository(database, clock, groupBuys),
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
            alerts = alerts,
            alertsEnabled = { false },
        )

        service.ingestNotification(
            groupKey = "甜品商家A客服",
            messageId = "m1",
            text = "甜品商家A [链接] 限量吐司",
            epochMillis = now,
        )

        assertThat(groupBuys.observeActivities().first()).hasSize(1)
        assertThat(alerts.shown).isEmpty()
    }

    @Test
    fun campusMealMorningReusesMorningHistoryAndAfternoonReusesEveningHistory() = runTest {
        val target = merchant("校园小馆")
        saveSignalSource(target.merchant.id, "校园小馆团购群", WatchSourceType.GROUP_CHAT)
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = target.merchant.id,
                openAtEpochMillis = yesterdayMillis(11 * 60),
                cutoffAtEpochMillis = yesterdayMillis(11 * 60 + 30),
                pickupAtEpochMillis = yesterdayMillis(12 * 60),
                summary = "昨天午团",
            )
        )
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = target.merchant.id,
                openAtEpochMillis = yesterdayMillis(17 * 60),
                cutoffAtEpochMillis = yesterdayMillis(17 * 60 + 30),
                pickupAtEpochMillis = yesterdayMillis(18 * 60),
                summary = "昨天晚团",
            )
        )

        clock.setMillis(todayMillis(10 * 60))
        service.ingestNotification("校园小馆团购群", "m1", "校园小馆：@所有人 今天继续团", now)
        val morning = groupBuys.observeActivities().first()
            .single { it.pickupAtEpochMillis == todayMillis(12 * 60) }
        assertThat(morning.openAtEpochMillis).isEqualTo(todayMillis(10 * 60))
        assertThat(morning.cutoffAtEpochMillis).isEqualTo(todayMillis(11 * 60 + 30))

        clock.setMillis(todayMillis(14 * 60 + 30))
        service.ingestNotification("校园小馆团购群", "m2", "校园小馆：@所有人 今晚继续团", now)
        val evening = groupBuys.observeActivities().first()
            .single { it.pickupAtEpochMillis == todayMillis(18 * 60) }
        assertThat(evening.openAtEpochMillis).isEqualTo(todayMillis(14 * 60 + 30))
        assertThat(evening.cutoffAtEpochMillis).isEqualTo(todayMillis(17 * 60 + 30))

        assertThat(groupBuys.observeActivities().first()).hasSize(4)
    }

    @Test
    fun campusMealAfternoonWithoutSameSessionHistoryDoesNotReuseMorningTimes() = runTest {
        val target = merchant("校园小馆")
        saveSignalSource(target.merchant.id, "校园小馆团购群", WatchSourceType.GROUP_CHAT)
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = target.merchant.id,
                openAtEpochMillis = yesterdayMillis(11 * 60),
                cutoffAtEpochMillis = yesterdayMillis(11 * 60 + 30),
                pickupAtEpochMillis = yesterdayMillis(12 * 60),
                summary = "昨天午团",
            )
        )

        clock.setMillis(todayMillis(14 * 60 + 30))
        val outcome = service.ingestNotification("校园小馆团购群", "m1", "校园小馆：@所有人 今天继续团", now)

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single { it.summary != "昨天午团" }
        assertThat(activity.pickupAtEpochMillis).isNull()
        assertThat(activity.cutoffAtEpochMillis).isNull()
        assertThat(activity.openAtEpochMillis).isEqualTo(now)
        assertThat(activity.summary).doesNotContain("待补截单")
        assertThat(activity.summary).doesNotContain("参考上次")
    }

    @Test
    fun campusMealInvertedHistory_isNotReused_andDoesNotEstimateCutoff() = runTest {
        val target = merchant("校园小馆")
        saveSignalSource(target.merchant.id, "校园小馆团购群", WatchSourceType.GROUP_CHAT)
        // 昨日午场历史：取餐 16:20 对午餐属于倒挂异常时刻，不得沿用其截单 / 取餐。
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = target.merchant.id,
                mealSlot = CampusMealSlot.LUNCH,
                openAtEpochMillis = yesterdayMillis(10 * 60 + 30),
                cutoffAtEpochMillis = yesterdayMillis(11 * 60 + 30),
                pickupAtEpochMillis = yesterdayMillis(16 * 60 + 20),
                summary = "昨日倒挂午团",
            )
        )

        clock.setMillis(todayMillis(10 * 60))
        val outcome = service.ingestNotification("校园小馆团购群", "m1", "校园小馆：@所有人 今天继续团", now)

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single { it.summary != "昨日倒挂午团" }
        assertThat(activity.pickupAtEpochMillis).isNull()
        assertThat(activity.cutoffAtEpochMillis).isNull()
        assertThat(activity.openAtEpochMillis).isEqualTo(now)
        assertThat(activity.summary).doesNotContain("参考上次")
    }

    @Test
    fun campusMealProtectedMorningActivityDoesNotBlockEveningCapture() = runTest {
        val cases = listOf(
            "已跟团" to GroupBuyDisposition.JOINED,
            "已跳过" to GroupBuyDisposition.SKIPPED,
            "手动编辑" to null,
        )
        cases.forEach { (label, disposition) ->
            val target = merchant("校园小馆-$label")
            saveSignalSource(target.merchant.id, "群-$label", WatchSourceType.GROUP_CHAT)
            val morning = groupBuys.upsert(
                GroupBuyActivityDraft(
                    merchantId = target.merchant.id,
                    openAtEpochMillis = todayMillis(11 * 60),
                    cutoffAtEpochMillis = todayMillis(11 * 60 + 30),
                    pickupAtEpochMillis = todayMillis(12 * 60),
                    summary = "上午午团-$label",
                )
            )
            if (disposition != null) groupBuys.setDisposition(morning.id, disposition)

            clock.setMillis(todayMillis(14 * 60 + 30))
            val outcome = service.ingestNotification(
                "群-$label", "m1", "校园小馆：@所有人 今晚继续团", now,
                channelTarget = "campus-eats://group/校园小馆-$label",
            )

            assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
            val activities = groupBuys.observeActivities().first()
                .filter { it.merchantId == target.merchant.id }
            assertThat(activities).hasSize(2)
            assertThat(activities.first { it.id == morning.id }.summary).isEqualTo("上午午团-$label")
            val evening = activities.first { it.id != morning.id }
            assertThat(evening.pickupAtEpochMillis).isNull()
            assertThat(evening.cutoffAtEpochMillis).isNull()
        }
    }

    @Test
    fun campusMealRepeatedCaptureWithinSameSessionMergesIntoOneActivity() = runTest {
        val target = merchant("校园小馆")
        saveSignalSource(target.merchant.id, "校园小馆团购群", WatchSourceType.GROUP_CHAT)

        clock.setMillis(todayMillis(10 * 60))
        service.ingestNotification("校园小馆团购群", "m1", "校园小馆：@所有人 今天继续团", now)
        val first = groupBuys.observeActivities().first().single()

        clock.setMillis(todayMillis(11 * 30))
        service.ingestNotification("校园小馆团购群", "m2", "校园小馆：@所有人 追加菜单", now)

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.first().id).isEqualTo(first.id)
    }

    @Test
    fun campusMealManualEditWithinSameSessionIsNeverOverwritten() = runTest {
        val target = merchant("校园小馆")
        saveSignalSource(target.merchant.id, "校园小馆团购群", WatchSourceType.GROUP_CHAT)
        val manual = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = target.merchant.id,
                openAtEpochMillis = todayMillis(11 * 60),
                cutoffAtEpochMillis = todayMillis(11 * 60 + 30),
                pickupAtEpochMillis = todayMillis(12 * 60),
                summary = "人工调整过的午团",
            )
        )

        clock.setMillis(todayMillis(11 * 30))
        service.ingestNotification("校园小馆团购群", "m1", "校园小馆：@所有人 补菜单", now)

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.first().id).isEqualTo(manual.id)
        assertThat(activities.first().summary).isEqualTo("人工调整过的午团")
    }

    @Test
    fun boundSourceRepeatedMessage_keepsSingleActivityAndNoNewLead() = runTest {
        val target = merchant("线上吐司", supplyMode = SupplyMode.ONLINE_BAKERY)
        watchSources.save(target.merchant.id, "线上吐司客服", WatchSourceType.MERCHANT_DM)

        service.ingestNotification("线上吐司客服", "m1", "线上吐司 开团 限量吐司", now)
        clock.advanceByMillis(60_000L)
        service.ingestNotification("线上吐司客服", "m2", "线上吐司 下单 追加贝果", now)

        assertThat(groupBuys.observeActivities().first()).hasSize(1)
        assertThat(leadRepository.observePendingLeads().first()).isEmpty()
    }

    @Test
    fun twoGroupsSameMerchantSameSession_mergeIntoSingleActivity() = runTest {
        val target = merchant("线上吐司", supplyMode = SupplyMode.ONLINE_BAKERY)
        watchSources.save(target.merchant.id, "吐司群A", WatchSourceType.MERCHANT_DM)
        watchSources.save(target.merchant.id, "吐司群B", WatchSourceType.MERCHANT_DM)

        service.ingestNotification("吐司群A", "m1", "吐司群A 开团 限量吐司", now)
        service.ingestNotification("吐司群B", "m2", "吐司群B 下单 追加贝果", now)

        assertThat(groupBuys.observeActivities().first()).hasSize(1)
    }

    @Test
    fun unboundSource_staysLeadAndDoesNotMergeIntoActivity() = runTest {
        merchant("甜品商家A")

        service.ingestNotification("随便一个宿舍群", "m1", "甜品商家A：明天中午菜单 开团", now)
        service.ingestNotification("随便一个宿舍群", "m2", "甜品商家A：明天中午菜单 开团", now)

        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(leadRepository.observePendingLeads().first()).isNotEmpty()
    }

    @Test
    fun ambiguousRegistration_landsLeadWithoutAutoCreatingActivity() = runTest {
        val first = merchant("甜品商家A")
        val second = merchant("甜品商家B")
        watchSources.save(first.merchant.id, "午团群", WatchSourceType.GROUP_CHAT)
        watchSources.save(second.merchant.id, "午团 群", WatchSourceType.GROUP_CHAT)

        val outcome = service.ingestNotification(
            groupKey = "午团群",
            messageId = "m1",
            text = "甜品商家A：明天 11:40 开团下单",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(leadRepository.observePendingLeads().first()).isNotEmpty()
    }

    @Test
    fun disabledSource_doesNotAutoIntake_andKeepsExistingActivity() = runTest {
        val target = merchant("线上吐司", supplyMode = SupplyMode.ONLINE_BAKERY)
        val source = watchSources.save(target.merchant.id, "线上吐司客服", WatchSourceType.MERCHANT_DM)
        watchSources.setEnabled(source.id, false)
        val existing = groupBuys.upsert(
            GroupBuyActivityDraft(merchantId = target.merchant.id, summary = "既有场次")
        )

        service.ingestNotification("线上吐司客服", "m1", "线上吐司 [链接] 限量吐司", now)

        val activities = groupBuys.observeActivities().first()
        assertThat(activities.map { it.id }).containsExactly(existing.id)
    }

    @Test
    fun onlineGroupBuyMergesAcrossMorningAfternoonAndEveningIntoOneActivity() = runTest {
        val target = merchant("线上吐司", supplyMode = SupplyMode.ONLINE_BAKERY)
        saveSignalSource(target.merchant.id, "线上吐司客服", WatchSourceType.MERCHANT_DM)

        clock.setMillis(todayMillis(9 * 60))
        service.ingestNotification("线上吐司客服", "m1", "线上吐司 [链接] 限量吐司", now)
        clock.setMillis(todayMillis(14 * 60))
        service.ingestNotification("线上吐司客服", "m2", "线上吐司 [链接] 追加贝果", now)
        clock.setMillis(todayMillis(20 * 60))
        service.ingestNotification("线上吐司客服", "m3", "线上吐司 [小程序] 晚上再上一批", now)

        assertThat(groupBuys.observeActivities().first()).hasSize(1)
    }

    @Test
    fun genericPhraseWithSwitchOff_doesNotAutoCreateActivity() = runTest {
        val target = merchant("甜品商家A")
        watchSources.save(
            target.merchant.id, "甜品商家A团购群", WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.CONDITIONAL,
            triggerKeywords = listOf("开团", "下单", "接龙"),
        )

        service.ingestNotification(
            groupKey = "甜品商家A团购群",
            messageId = "m1",
            text = "甜品商家A：今天有活动，详情看图",
            epochMillis = now,
        )

        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun unboundSource_repeatedMessagesKeepSeparateLeads() = runTest {
        merchant("甜品商家A")
        // 未绑定来源：不经过绑定两条自动路径；正文缺日期 / 时刻，达不到既有的完整场次自动晋升门槛，
        // 三条消息各自落线索、不合并。
        listOf("甜品商家A", "冒菜小铺", "奶茶站点").forEachIndexed { index, name ->
            service.ingestNotification(
                groupKey = "随便一个宿舍群-$index",
                messageId = "m$index",
                text = "$name：开团接龙，详情看群公告",
                epochMillis = now,
            )
        }

        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(leadRepository.observePendingLeads().first()).hasSize(3)
    }

    @Test
    fun boundGroupPromotionConsumesResolvedKeywordList_notBuiltInConstants() = runTest {
        val target = merchant("线上吐司", supplyMode = SupplyMode.ONLINE_BAKERY)
        // 群词表只留一个不含「开团」的词：判定必须按群词表走，不能退回内置常量。
        watchSources.save(
            target.merchant.id,
            "线上吐司客服",
            WatchSourceType.MERCHANT_DM,
            keywordList = StoredKeywordList(open = listOf("补单")),
            triggerMode = TriggerMode.CONDITIONAL,
        )
        val serviceWithEmptyLexicon = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leadRepository,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
            globalKeywordsProvider = { StoredKeywordList() },
        )

        serviceWithEmptyLexicon.ingestNotification("线上吐司客服", "m1", "线上吐司 开团 限量吐司", now)

        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun signalFallback_threeChitChatMessages_keepSingleFallbackActivity() = runTest {
        val target = merchant("吐司团", supplyMode = SupplyMode.ONLINE_BAKERY)
        saveSignalSource(target.merchant.id, "吐司团群", WatchSourceType.GROUP_CHAT)

        listOf("今天随便聊两句", "再补一句闲聊", "随口说的补充").forEachIndexed { index, text ->
            service.ingestNotification(
                groupKey = "吐司团群",
                messageId = "fb$index",
                text = text,
                epochMillis = now,
            )
        }

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        val fallback = activities.single()
        assertThat(fallback.merchantId).isEqualTo(target.merchant.id)
        // 线上团购不落用餐日 / 餐段：闲聊兜底场同样保持双空，不从时刻修饰词派生归属。
        assertThat(fallback.mealDateEpochDay).isNull()
        assertThat(fallback.mealSlot).isNull()
        assertThat(fallback.pickupAtEpochMillis).isNull()
    }

    @Test
    fun onlineGroupBuy_twoSameSessionMessages_mergeSingleActivity_pickupAndSlotEmpty() = runTest {
        val target = merchant("线上吐司", supplyMode = SupplyMode.ONLINE_BAKERY)
        saveSignalSource(target.merchant.id, "线上吐司客服", WatchSourceType.MERCHANT_DM)

        service.ingestNotification(
            groupKey = "线上吐司客服", messageId = "m1",
            text = "线上吐司：明天 12:00 接龙，限量贝果", epochMillis = now,
        )
        service.ingestNotification(
            groupKey = "线上吐司客服", messageId = "m2",
            text = "线上吐司：明天 12:00 接龙，追加奶油卷", epochMillis = now,
        )

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        val activity = activities.single()
        assertThat(activity.pickupAtEpochMillis).isNull()
        assertThat(activity.mealSlot).isNull()
    }

    @Test
    fun multiSlotMessage_createsOneActivityPerMealSlot() = runTest {
        val target = merchant("二饭团")
        saveSignalSource(target.merchant.id, "二饭团群", WatchSourceType.GROUP_CHAT)

        service.ingestNotification(
            groupKey = "二饭团群",
            messageId = "m1",
            text = "二饭团：今天午餐 11:10-11:50 取餐，晚餐 18:10-18:50 取餐",
            epochMillis = now,
        )

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(2)
        assertThat(activities.map { it.mealSlot }.toSet())
            .containsExactly(CampusMealSlot.LUNCH, CampusMealSlot.DINNER)
        activities.forEach { activity ->
            assertThat(activity.merchantId).isEqualTo(target.merchant.id)
        }
    }

    @Test
    fun sameSlotCandidates_mergeIntoSingleActivity_earliestCutoff() = runTest {
        val target = merchant("二饭团")
        saveSignalSource(target.merchant.id, "二饭团群", WatchSourceType.GROUP_CHAT)

        service.ingestNotification(
            groupKey = "二饭团群",
            messageId = "m1",
            text = "二饭团：今天午餐 11:10-11:50 取餐，12:00 截止",
            epochMillis = now,
        )
        service.ingestNotification(
            groupKey = "二饭团群",
            messageId = "m2",
            text = "二饭团：今天午餐 11:10-11:50 取餐，11:30 截止",
            epochMillis = now,
        )

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        val merged = activities.single()
        assertThat(merged.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(merged.cutoffAtEpochMillis).isEqualTo(todayMillis(11 * 60 + 30))
    }

    @Test
    fun multiplePickupPoints_doNotCreateExtraActivities() = runTest {
        val target = merchant("二饭团")
        val east = pickupPoints.upsert(PickupPointDraft(id = "point-east", name = "东饭堂"))
        val west = pickupPoints.upsert(PickupPointDraft(id = "point-west", name = "西饭堂"))
        watchSources.save(
            merchantId = target.merchant.id,
            sourceName = "二饭团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            signalCreatesActivity = true,
            pickupPointIds = listOf(east.id, west.id),
        )

        service.ingestNotification(
            groupKey = "二饭团群",
            messageId = "m1",
            text = "二饭团：今天午餐 11:10-11:50 取餐",
            epochMillis = now,
        )

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
    }

    @Test
    fun onlineGroupBuy_sameDayDifferentOpenTimesWithoutBookingKey_mergesByOpenDate() = runTest {
        // 既有口径：线上团购去重键 = 商家 + 开团日；无 bookingKey 时同日两条不同开团时刻合并为一条。
        val target = merchant("线上吐司", supplyMode = SupplyMode.ONLINE_BAKERY)
        saveSignalSource(target.merchant.id, "线上吐司客服", WatchSourceType.MERCHANT_DM)

        service.ingestNotification(
            groupKey = "线上吐司客服", messageId = "m1",
            text = "线上吐司：今天 11:00 接龙，第一批", epochMillis = now,
        )
        service.ingestNotification(
            groupKey = "线上吐司客服", messageId = "m2",
            text = "线上吐司：今天 15:00 接龙，第二批", epochMillis = now,
        )

        assertThat(groupBuys.observeActivities().first()).hasSize(1)
    }

    @Test
    fun deliveryMerchant_signalOn_doesNotPromote_onlyLead() = runTest {
        val target = merchant("常驻外卖店", supplyMode = SupplyMode.DELIVERY)
        saveSignalSource(target.merchant.id, "外卖店群", WatchSourceType.GROUP_CHAT)

        val outcome = service.ingestNotification(
            groupKey = "外卖店群",
            messageId = "m1",
            text = "外卖店：今天上新，随便看看",
            epochMillis = now,
        )

        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
    }

    @Test
    fun retailBrandMerchant_keywordMatch_doesNotPromote_onlyLead() = runTest {
        val target = merchant("零售品牌店", supplyMode = SupplyMode.RETAIL_BRAND)
        watchSources.save(target.merchant.id, "零售品牌群", WatchSourceType.GROUP_CHAT)

        val outcome = service.ingestNotification(
            groupKey = "零售品牌群",
            messageId = "m1",
            text = "零售品牌店 开团 上新周边",
            epochMillis = now,
        )

        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
    }

    @Test
    fun ownMessage_isIgnored_withoutActivityOrLead() = runTest {
        val target = merchant("吐司团", supplyMode = SupplyMode.ONLINE_BAKERY)
        saveSignalSource(target.merchant.id, "吐司团群", WatchSourceType.GROUP_CHAT)

        val outcome = service.ingestNotification(
            groupKey = "吐司团群",
            messageId = "m1",
            text = "吐司团：我自己发的接龙消息",
            epochMillis = now,
            isOwnMessage = true,
        )

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(leadRepository.observePendingLeads().first()).isEmpty()
    }

    @Test
    fun sourceIgnoredKeyword_signalOn_isIgnored() = runTest {
        val target = merchant("吐司团", supplyMode = SupplyMode.ONLINE_BAKERY)
        watchSources.save(
            merchantId = target.merchant.id,
            sourceName = "吐司团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(block = listOf("招募代理")),
            signalCreatesActivity = true,
        )

        val outcome = service.ingestNotification(
            groupKey = "吐司团群",
            messageId = "m1",
            text = "吐司团：招募代理，兼职看群公告",
            epochMillis = now,
        )

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun pureEmoji_signalOn_isIgnored() = runTest {
        val target = merchant("吐司团", supplyMode = SupplyMode.ONLINE_BAKERY)
        saveSignalSource(target.merchant.id, "吐司团群", WatchSourceType.GROUP_CHAT)

        val outcome = service.ingestNotification(
            groupKey = "吐司团群",
            messageId = "m1",
            text = "🎉👍",
            epochMillis = now,
        )

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

}

class FakeCaptureAlertPort : CaptureAlertPort {
    val shown = mutableListOf<CaptureAlert>()
    override fun show(alert: CaptureAlert) {
        shown += alert
    }
}

