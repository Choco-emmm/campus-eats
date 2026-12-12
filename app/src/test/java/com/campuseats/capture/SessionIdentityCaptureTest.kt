package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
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

/**
 * 场次身份与归并口径（#194）：
 * - 同一预订标识（接龙 / 团链接 / 小程序 token）归同一场；仅同日同商家不足以证明是同一团；
 * - 明确不同标识同日分别成场；前晚预告与用餐日催单、多个取餐点并入原场，既有关联保留；
 * - 线上团购（不固定开团面包店）样本覆盖「重复发布」与「独立团」两种情形。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SessionIdentityCaptureTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leadRepository: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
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
        service = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leadRepository,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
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

    private suspend fun saveSignalSource(merchantId: String, name: String, type: WatchSourceType) =
        watchSources.save(
            merchantId = merchantId,
            sourceName = name,
            sourceType = type,
            signalCreatesActivity = true,
        )

    // AC4：线上团购重复发布同一条团链接 → 归并到同一场，标识随场保留。
    @Test
    fun onlineBakery_sameLinkRepublished_mergesIntoOneActivity() = runTest {
        val target = merchant("线上吐司", supplyMode = SupplyMode.ONLINE_BAKERY)
        saveSignalSource(target.merchant.id, "线上吐司客服", WatchSourceType.MERCHANT_DM)

        service.ingestNotification(
            groupKey = "线上吐司客服", messageId = "m1",
            text = "线上吐司：明天 12:00 接龙 #小程序://群接龙/demoToken 贝果", epochMillis = now,
        )
        service.ingestNotification(
            groupKey = "线上吐司客服", messageId = "m2",
            text = "线上吐司：明天 12:00 接龙 #小程序://群接龙/demoToken 追加奶油卷", epochMillis = now,
        )

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.single().bookingKey)
            .isEqualTo("MINI_PROGRAM:#小程序://群接龙/demotoken")
    }

    // AC4：同一商家同日两条明确不同的团链接 / 接龙标识 → 分别成场；仅同日不足以证明是同一团。
    @Test
    fun onlineBakery_distinctLinksSameDay_staySeparateActivities() = runTest {
        val target = merchant("线上吐司", supplyMode = SupplyMode.ONLINE_BAKERY)
        saveSignalSource(target.merchant.id, "线上吐司客服", WatchSourceType.MERCHANT_DM)

        // 两条消息落在 90 秒聚合窗口之外，避免被合并成单一载荷。
        val later = now + 120_000L
        service.ingestNotification(
            groupKey = "线上吐司客服", messageId = "m1",
            text = "线上吐司：明天 12:00 接龙 #小程序://群接龙/tokenA 贝果", epochMillis = now,
        )
        service.ingestNotification(
            groupKey = "线上吐司客服", messageId = "m2",
            text = "线上吐司：明天 12:00 接龙 #小程序://群接龙/tokenB 奶油卷", epochMillis = later,
        )

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(2)
        val keys = activities.map { it.bookingKey }.toSet()
        assertThat(keys).containsExactly(
            "MINI_PROGRAM:#小程序://群接龙/tokena",
            "MINI_PROGRAM:#小程序://群接龙/tokenb",
        )
    }

    // AC1：同一商家、用餐日、餐段两条明确独立接龙 → 分别保存并能辨认两场。
    @Test
    fun campusMeal_distinctJieLongSameSlot_staySeparateActivities() = runTest {
        val target = merchant("二饭团")
        saveSignalSource(target.merchant.id, "二饭团群", WatchSourceType.GROUP_CHAT)

        val later = now + 120_000L
        service.ingestNotification(
            groupKey = "二饭团群", messageId = "m1",
            text = "二饭团：明天午餐 11:10 取餐 #小程序://群接龙/tokenA", epochMillis = now,
        )
        service.ingestNotification(
            groupKey = "二饭团群", messageId = "m2",
            text = "二饭团：明天午餐 11:10 取餐 #小程序://群接龙/tokenB", epochMillis = later,
        )

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(2)
        activities.forEach { activity ->
            assertThat(activity.mealDateEpochDay).isEqualTo(
                Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).toEpochDay(),
            )
            assertThat(activity.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
        }
        val keys = activities.map { it.bookingKey }.toSet()
        assertThat(keys).containsExactly(
            "MINI_PROGRAM:#小程序://群接龙/tokena",
            "MINI_PROGRAM:#小程序://群接龙/tokenb",
        )
    }

    // AC2：同一预订前晚预告、用餐日催单并入原场，不重复报名；标识随场保留。
    @Test
    fun campusMeal_sameBookingEveningAnnouncementThenReminder_mergesIntoSameActivity() = runTest {
        val target = merchant("二饭团")
        watchSources.save(
            merchantId = target.merchant.id,
            sourceName = "二饭团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            signalCreatesActivity = true,
        )

        // 前晚（10-09）预告次日午餐；同一接龙标识。
        service.ingestNotification(
            groupKey = "二饭团群", messageId = "evening",
            text = "二饭团：明天午餐 11:10 取餐 #小程序://群接龙/demoToken", epochMillis = now,
        )
        // 用餐日（10-10）上午催单，不重复报名。
        clock.advanceByMillis(17 * 60 * 60_000L)
        val later = now
        service.ingestNotification(
            groupKey = "二饭团群", messageId = "reminder",
            text = "二饭团：午餐 11:10 取餐，别错过 #小程序://群接龙/demoToken", epochMillis = later,
        )

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        val merged = activities.single()
        assertThat(merged.bookingKey).isEqualTo("MINI_PROGRAM:#小程序://群接龙/demotoken")
    }

    // AC1（活动编辑入口）：手动补建的第二场不与既有场次互相覆盖；保存后两场并存。
    @Test
    fun manualEditor_twoIndependentBookings_coexistAfterSave() = runTest {
        val target = merchant("二饭团")
        val mealDay = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).toEpochDay()

        val first = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = target.merchant.id,
                mealDateEpochDay = mealDay,
                mealSlot = CampusMealSlot.LUNCH,
                bookingKey = "MINI_PROGRAM:#小程序://群接龙/tokena",
                summary = "第一场接龙",
            )
        )
        val second = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = target.merchant.id,
                mealDateEpochDay = mealDay,
                mealSlot = CampusMealSlot.LUNCH,
                bookingKey = "MINI_PROGRAM:#小程序://群接龙/tokenb",
                summary = "第二场接龙",
            )
        )

        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(2)
        assertThat(activities.map { it.id }).containsExactly(first.id, second.id)
    }
}
