package com.campuseats.purchase

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryRepository
import com.campuseats.storage.PantrySpaceInflightService
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.ReplenishmentListProvider
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TasteProfileRepository
import com.campuseats.storage.TrackedItemDraft
import com.campuseats.storage.TrackedItemRepository
import com.campuseats.storage.TrackedItemTag
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2Transport
import com.campuseats.testutil.FakeNotificationGateway
import com.campuseats.testutil.FakeSecretStore
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScheduledAdviceServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var tracked: TrackedItemRepository
    private lateinit var activities: com.campuseats.storage.GroupBuyRepository
    private lateinit var pantry: PantryRepository
    private lateinit var orders: com.campuseats.storage.GroupBuyOrderRepository
    private lateinit var records: MealRecordRepository
    private lateinit var taste: TasteProfileRepository
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var secretStore: FakeSecretStore
    private lateinit var transport: FakeL2Transport
    private lateinit var gateway: FakeNotificationGateway
    private lateinit var scope: TestScope
    private lateinit var scheduled: ScheduledAdviceService

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(
            LocalDate.of(2025, 10, 9).atTime(20, 0).atZone(zone).toInstant().toEpochMilli(),
            zone,
        )
        merchants = MerchantRepository(database, clock)
        tracked = TrackedItemRepository(database, clock)
        activities = com.campuseats.storage.GroupBuyRepository(database, clock)
        pantry = PantryRepository(database, clock)
        orders = com.campuseats.storage.GroupBuyOrderRepository(database, clock)
        records = MealRecordRepository(database, clock)
        taste = TasteProfileRepository(database, clock)
        secretStore = FakeSecretStore()
        transport = FakeL2Transport()
        gateway = FakeNotificationGateway()
        scope = TestScope(UnconfinedTestDispatcher())
        val dataStore = TestFixtures.newTestDataStore(tempFolder.newFolder("prefs"), scope)
        preferences = UserPreferencesRepository(dataStore)

        val adviceService = PurchaseAdviceService(
            merchantRepository = merchants,
            trackedItemRepository = tracked,
            groupBuyRepository = activities,
            pantryRepository = pantry,
            mealRecordRepository = records,
            tasteProfileRepository = taste,
            preferencesRepository = preferences,
            secretStore = secretStore,
            transport = transport,
            snapshotProvider = PantrySpaceInflightService(pantry, orders, activities, merchants, preferences),
            replenishmentProvider = ReplenishmentListProvider(tracked, pantry, merchants),
            clock = clock,
        )
        val detector = AdviceChangeDetector(
            groupBuyRepository = activities,
            pantryRepository = pantry,
            trackedItemRepository = tracked,
        )
        scheduled = ScheduledAdviceService(
            adviceService = adviceService,
            preferences = preferences,
            detector = detector,
            notificationGateway = gateway,
            secretStore = secretStore,
            clock = clock,
        )
    }

    @After
    fun tearDown() {
        database.close()
        scope.cancel()
    }

    private suspend fun configureByok() {
        preferences.updateL2Config("https://api.example.com/v1", "demo-model")
        secretStore.write("sk-test-key")
    }

    private suspend fun retailMerchant() = merchants.createMerchant(
        MerchantDraft(
            name = "坚果铺",
            // #213：开团活动只服务校园团餐 / 线上团购；零售品牌不再承载线上团购活动。
            supplyMode = SupplyMode.ONLINE_BAKERY,
            stance = MerchantStance.TO_EXPLORE,
            channels = listOf(
                ChannelEntryDraft(
                    platform = ChannelPlatform.MEITUAN,
                    label = "坚果铺",
                    rawTarget = "https://dpurl.cn/nuts",
                    isPreferred = true,
                ),
            ),
        ),
    )

    private suspend fun seedWantToTry() {
        val merchant = retailMerchant()
        tracked.upsert(
            TrackedItemDraft(
                merchantId = merchant.merchant.id,
                itemName = "每日坚果",
                tag = TrackedItemTag.WANT_TO_TRY,
            ),
        )
    }

    private suspend fun seedOnlineActivity(
        summary: String,
        openAtEpochMillis: Long? = null,
    ) = activities.upsert(
        GroupBuyActivityDraft(
            merchantId = retailMerchant().merchant.id,
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            openAtEpochMillis = openAtEpochMillis,
            summary = summary,
            disposition = GroupBuyDisposition.PENDING,
        ),
    )

    private fun nextDayMillis(): Long = clock.nowEpochMillis() + 24 * 60 * 60_000L

    private fun openAiBody(inner: String): Result<String> {
        val content = JsonPrimitive(inner).toString()
        return Result.success("""{"choices":[{"message":{"content":$content}}]}""")
    }

    private val innerWithInspiration = """
        {"summary":"近期优先补常回购干货。","groupBuyDecisions":[],"purchaseSuggestions":[],"openInspirations":[{"label":"干货","reason":"补点常备"}]}
    """.trimIndent()

    @Test
    fun disabled_zeroTransportCallsAndNoNotification() = runTest {
        val result = scheduled.onDailyAlarm()

        assertThat(result).isEqualTo(ScheduledAdviceService.Result.Disabled)
        assertThat(transport.callCount).isEqualTo(0)
        assertThat(gateway.posted).isEmpty()
    }

    @Test
    fun enabledWithNoChange_zeroTransportCallsAndNoNotification() = runTest {
        preferences.setAdviceAutoGenerateEnabled(true)
        configureByok()

        val result = scheduled.onDailyAlarm()

        assertThat(result).isEqualTo(ScheduledAdviceService.Result.NoChange)
        assertThat(transport.callCount).isEqualTo(0)
        assertThat(gateway.posted).isEmpty()
    }

    @Test
    fun enabledWithChange_generatesOnceAndPostsOneNotification() = runTest {
        preferences.setAdviceAutoGenerateEnabled(true)
        configureByok()
        seedWantToTry()
        transport.response = openAiBody(innerWithInspiration)

        val result = scheduled.onDailyAlarm()

        assertThat(result).isEqualTo(ScheduledAdviceService.Result.GeneratedNotified)
        assertThat(transport.callCount).isEqualTo(1)
        assertThat(gateway.posted).hasSize(1)
        assertThat(gateway.posted.single().openPurchaseAdvice).isTrue()
    }

    @Test
    fun repeatSameDay_doesNotCallTransportAgain() = runTest {
        preferences.setAdviceAutoGenerateEnabled(true)
        configureByok()
        seedWantToTry()
        transport.response = openAiBody(innerWithInspiration)

        val first = scheduled.onDailyAlarm()
        assertThat(first).isEqualTo(ScheduledAdviceService.Result.GeneratedNotified)

        val second = scheduled.onDailyAlarm()
        assertThat(second).isEqualTo(ScheduledAdviceService.Result.AlreadyGeneratedToday)
        assertThat(transport.callCount).isEqualTo(1)
        assertThat(gateway.posted).hasSize(1)
    }

    @Test
    fun notifyDisabled_generatesButPostsNoNotification() = runTest {
        preferences.setAdviceAutoGenerateEnabled(true)
        preferences.setAdviceNotifyEnabled(false)
        configureByok()
        seedWantToTry()
        transport.response = openAiBody(innerWithInspiration)

        val result = scheduled.onDailyAlarm()

        assertThat(result).isEqualTo(ScheduledAdviceService.Result.GeneratedSilently)
        assertThat(transport.callCount).isEqualTo(1)
        assertThat(gateway.posted).isEmpty()
    }

    @Test
    fun notConfigured_skipsSafelyWithoutTransportOrHalfBakedCache() = runTest {
        preferences.setAdviceAutoGenerateEnabled(true)
        seedWantToTry()
        // 故意不配置大模型端点与密钥。

        val result = scheduled.onDailyAlarm()

        assertThat(result).isEqualTo(ScheduledAdviceService.Result.SkippedNotConfigured)
        assertThat(transport.callCount).isEqualTo(0)
        assertThat(gateway.posted).isEmpty()
    }

    @Test
    fun previewPromotionAlone_doesNotCallAiAndKeepsCachedAdvice() = runTest {
        preferences.setAdviceAutoGenerateEnabled(true)
        configureByok()
        val openAt = clock.nowEpochMillis() + 30 * 60_000L
        seedOnlineActivity("明天贝果预告 12 元", openAt)
        transport.response = openAiBody(innerWithInspiration)

        val first = scheduled.onDailyAlarm()
        assertThat(first).isEqualTo(ScheduledAdviceService.Result.GeneratedNotified)
        assertThat(transport.callCount).isEqualTo(1)
        val baselineCache = preferences.readAdviceCacheJson()

        // 到点转正：预告按原排期转为可订，活动身份与选品摘要不变。
        clock.setMillis(openAt + 1_000L)
        activities.promoteDuePreviews(clock.nowEpochMillis())
        // 跨自然日再次到点：仅状态转正不属于实质变化，指纹与基线一致，不调用 AI。
        clock.setMillis(nextDayMillis())
        val second = scheduled.onDailyAlarm()

        assertThat(second).isEqualTo(ScheduledAdviceService.Result.NoChange)
        assertThat(transport.callCount).isEqualTo(1)
        // 上次建议缓存原样保留，未被转正流程覆盖。
        assertThat(preferences.readAdviceCacheJson()).isEqualTo(baselineCache)
    }

    @Test
    fun newFormalOnlineActivity_triggersAiCall() = runTest {
        preferences.setAdviceAutoGenerateEnabled(true)
        configureByok()

        // 空快照：无实质变化，不调用大模型。
        assertThat(scheduled.onDailyAlarm()).isEqualTo(ScheduledAdviceService.Result.NoChange)
        assertThat(transport.callCount).isEqualTo(0)

        seedOnlineActivity("本周坚果团购")
        clock.setMillis(nextDayMillis())
        transport.response = openAiBody(innerWithInspiration)

        val result = scheduled.onDailyAlarm()
        assertThat(result).isEqualTo(ScheduledAdviceService.Result.GeneratedNotified)
        assertThat(transport.callCount).isEqualTo(1)
    }

    @Test
    fun depletedStaple_triggersAiCall() = runTest {
        preferences.setAdviceAutoGenerateEnabled(true)
        configureByok()
        val merchant = retailMerchant()
        tracked.upsert(
            TrackedItemDraft(
                merchantId = merchant.merchant.id,
                itemName = "每日坚果",
                tag = TrackedItemTag.STAPLE,
            ),
        )
        pantry.upsert(
            PantryItemDraft(
                merchantId = merchant.merchant.id,
                itemName = "每日坚果",
                quantity = 0,
                unit = "份",
                storageType = PantryStorageType.ROOM_TEMP,
            ),
        )
        transport.response = openAiBody(innerWithInspiration)

        val result = scheduled.onDailyAlarm()
        assertThat(result).isEqualTo(ScheduledAdviceService.Result.GeneratedNotified)
        assertThat(transport.callCount).isEqualTo(1)
    }

    @Test
    fun confirmedSelectionPriceChange_triggersAiCall() = runTest {
        preferences.setAdviceAutoGenerateEnabled(true)
        configureByok()
        val activity = seedOnlineActivity("贝果 12 元")
        transport.response = openAiBody(innerWithInspiration)
        assertThat(scheduled.onDailyAlarm()).isEqualTo(ScheduledAdviceService.Result.GeneratedNotified)

        // 确认后的选品 / 价格变更：活动摘要文本变化，指纹随之改变。
        clock.setMillis(nextDayMillis())
        activities.upsert(
            GroupBuyActivityDraft(
                id = activity.id,
                merchantId = activity.merchantId,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                summary = "贝果 15 元",
                disposition = GroupBuyDisposition.PENDING,
            ),
        )
        transport.response = openAiBody(innerWithInspiration)

        val result = scheduled.onDailyAlarm()
        assertThat(result).isEqualTo(ScheduledAdviceService.Result.GeneratedNotified)
        assertThat(transport.callCount).isEqualTo(2)
    }
}
