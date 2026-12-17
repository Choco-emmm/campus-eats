package com.campuseats.recommend

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.L2Transport
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.ExplorationLevel
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantSchedule
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryRepository
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.RecommendationPoolPolicy
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TrackedItemDraft
import com.campuseats.storage.TrackedItemRepository
import com.campuseats.storage.TrackedItemTag
import com.campuseats.storage.TasteBudget
import com.campuseats.storage.TasteProfileRepository
import com.campuseats.storage.UserLockedProfile
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2Transport
import com.campuseats.testutil.FakeSecretStore
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DailyRecommendationServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var records: MealRecordRepository
    private lateinit var taste: TasteProfileRepository
    private lateinit var pantry: PantryRepository
    private lateinit var tracked: TrackedItemRepository
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var secretStore: FakeSecretStore
    private lateinit var transport: FakeL2Transport
    private lateinit var urgent: FakeUrgentProvider
    private lateinit var scope: TestScope
    private lateinit var svc: DailyRecommendationService

    private class FakeUrgentProvider : UrgentGroupMealProvider {
        val cutoffs = MutableStateFlow<Map<String, Long>>(emptyMap())
        override fun observeUrgentCutoffs() = cutoffs
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock()
        merchants = MerchantRepository(database, clock)
        records = MealRecordRepository(database, clock)
        taste = TasteProfileRepository(database, clock)
        pantry = PantryRepository(database, clock)
        tracked = TrackedItemRepository(database, clock)
        secretStore = FakeSecretStore()
        transport = FakeL2Transport()
        urgent = FakeUrgentProvider()
        scope = TestScope(UnconfinedTestDispatcher())
        val prefsDir = tempFolder.newFolder("prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "campus_eats.prefs.pb").toOkioPath() },
            ),
            scope = scope,
        )
        preferences = UserPreferencesRepository(dataStore)
        svc = service()
    }

    @After
    fun tearDown() {
        database.close()
        scope.cancel()
    }

    private val lastAiStore by lazy {
        LastAiRecommendationStore(preferences, merchants, clock)
    }

    private fun service(bookable: BookableActivityProvider = NoBookableMeals) = DailyRecommendationService(
        bookableProvider = bookable,
        merchantRepository = merchants,
        mealRecordRepository = records,
        urgentProvider = urgent,
        preferencesRepository = preferences,
        secretStore = secretStore,
        transport = transport,
        tasteProfileRepository = taste,
        clock = clock,
        pantryContext = pantry,
        trackedContext = tracked,
        lastAiStore = lastAiStore,
    )

    private suspend fun configureByok() {
        preferences.updateL2Config("https://api.example.com/v1", "demo-model")
        secretStore.write("sk-test-key")
    }

    private suspend fun merchant(
        name: String,
        stance: MerchantStance = MerchantStance.TO_EXPLORE,
        mode: SupplyMode = SupplyMode.DELIVERY,
        schedule: MerchantSchedule = MerchantSchedule.PERMANENT,
    ): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = mode,
            stance = stance,
            schedule = schedule,
            channels = listOf(
                ChannelEntryDraft(
                    platform = ChannelPlatform.MEITUAN,
                    label = name,
                    rawTarget = "https://dpurl.cn/$name",
                    isPreferred = true,
                ),
            ),
        ),
    )

    private fun aiResponse(vararg entries: String): Result<String> {
        val picks = entries.toList().chunked(3).map { (code, slot, reason) ->
            mapOf("code" to code, "slot" to slot, "reason" to reason)
        }
        val content = kotlinx.serialization.json.Json.encodeToString(picks)
        val body = kotlinx.serialization.json.Json.encodeToString(
            mapOf("choices" to listOf(mapOf("message" to mapOf("content" to content)))),
        )
        return Result.success(body)
    }

    @Test
    fun tomorrowBreakfastUsesRealTodayForAdmissionEvenWhenTargetIsTomorrow() = runTest {
        val shop = merchant("早餐铺", mode = SupplyMode.CAMPUS_GROUP_MEAL)
        val tomorrow = clock.today().toEpochDay() + 1
        val breakfast = BookableMealActivity(shop.merchant.id, tomorrow, com.campuseats.storage.CampusMealSlot.BREAKFAST)
        val service = service(object : BookableActivityProvider {
            override fun observeBookableMeals() = MutableStateFlow(listOf(breakfast))
        })
        preferences.updatePoolPolicy(RecommendationPoolPolicy(tomorrowBreakfast = false))
        assertThat(service.localFlip(MealSlot.BREAKFAST, tomorrow).items).isEmpty()
        preferences.updatePoolPolicy(RecommendationPoolPolicy(tomorrowBreakfast = true))
        assertThat(service.localFlip(MealSlot.BREAKFAST, tomorrow).items).hasSize(1)
    }

    @Test
    fun cachedSessionsLoseExpiredReasonBeforeLosingTheirLastEligibleMealWithoutCallingAi() = runTest {
        val shop = merchant("食堂", mode = SupplyMode.CAMPUS_GROUP_MEAL)
        val id = shop.merchant.id
        val today = clock.today().toEpochDay()
        val lunch = BookableMealActivity(id, today, com.campuseats.storage.CampusMealSlot.LUNCH)
        val dinner = lunch.copy(mealSlot = com.campuseats.storage.CampusMealSlot.DINNER)
        val meals = MutableStateFlow(listOf(lunch, dinner))
        val service = service(object : BookableActivityProvider {
            override fun observeBookableMeals() = meals
        })
        urgent.cutoffs.value = mapOf(id to clock.nowEpochMillis() + 1)
        assertThat(service.recommend(null, null).items.single().reason).contains("正在截单")
        service.recommend(null, "吃饭")
        configureByok()
        clock.advanceByMillis(1)
        meals.value = listOf(dinner)
        urgent.cutoffs.value = emptyMap()
        assertThat(service.recommend(null, null).items.single().reason).doesNotContain("截单")
        meals.value = emptyList()
        assertThat(service.recommend(null, null).items).isEmpty()
        assertThat(service.recommend(null, "吃饭").items).isEmpty()
        preferences.updatePoolPolicy(RecommendationPoolPolicy(includePermanentCampusGroupMealWithoutActivity = true))
        assertThat(service.recommend(null, null).items.single().reason).doesNotContain("截单")
        assertThat(transport.callCount).isEqualTo(0)
    }

    @Test
    fun rewritingTomorrowCacheAfterMidnightDoesNotReviveYesterdayOtherSlot() {
        val cache = RecommendationCache(clock)
        val tomorrow = clock.today().toEpochDay() + 1
        val old = DailyRecommendationResult(emptyList(), RecommendationSource.AI, null)
        val fresh = old.copy(source = RecommendationSource.LOCAL_FALLBACK)
        for (slot in listOf(MealSlot.LUNCH, MealSlot.DINNER)) {
            cache.storeRegular(slot, tomorrow, old)
            cache.storeOneShot(slot, tomorrow, old)
        }
        clock.advanceByMillis(86_400_000L)
        cache.storeRegular(MealSlot.LUNCH, tomorrow, fresh)
        cache.storeOneShot(MealSlot.DINNER, tomorrow, fresh)
        assertThat(cache.regular(MealSlot.LUNCH, tomorrow)).isEqualTo(fresh)
        assertThat(cache.oneShot(MealSlot.LUNCH, tomorrow)).isNull()
        assertThat(cache.oneShot(MealSlot.DINNER, tomorrow)).isEqualTo(fresh)
        assertThat(cache.regular(MealSlot.DINNER, tomorrow)).isNull()
    }

    @Test
    fun configuredAiRequestUsesShortCodesAndPipeTable() = runTest {
        configureByok()
        val a = merchant("麻辣香锅")
        val b = merchant("轻食沙拉")
        transport.response = aiResponse("M1", "FIT", "今天想吃点辣的")

        val result = svc.recommend(slot = null, oneShotDemand = null)

        assertThat(result.source).isEqualTo(RecommendationSource.AI)
        val request = transport.requests.single()
        assertThat(request.userText).contains("M1")
        assertThat(request.userText).contains(" | ")
        assertThat(request.userText).contains(a.merchant.name)
        assertThat(request.userText).contains(b.merchant.name)
        assertThat(result.items).hasSize(1)
        assertThat(result.items.first().profile.merchant.id).isEqualTo(a.merchant.id)
    }

    @Test
    fun aiRequestCarriesPantryStockAndTrackedItemsWithInsertionConstraints() = runTest {
        configureByok()
        preferences.updatePoolPolicy(
            RecommendationPoolPolicy.DEFAULT.copy(includePantryStock = true),
        )
        val m = merchant("泡面店")
        val today = clock.today().toEpochDay().toInt()
        pantry.upsert(
            PantryItemDraft(
                merchantId = m.merchant.id,
                itemName = "红烧泡面",
                quantity = 2,
                unit = "桶",
                storageType = PantryStorageType.ROOM_TEMP,
                expiresOnEpochDay = today + 3,
            ),
        )
        tracked.upsert(
            TrackedItemDraft(
                merchantId = m.merchant.id,
                itemName = "卤蛋",
                tag = TrackedItemTag.WANT_TO_TRY,
                targetPriceNote = "2 元以内",
            ),
        )
        transport.response = aiResponse("M1", "SAFE", "回购")

        svc.recommend(slot = null, oneShotDemand = null)

        val request = transport.requests.single()
        // 穿插约束显式写入系统提示
        assertThat(request.systemPrompt).contains("不挤占主推位")
        assertThat(request.systemPrompt).contains("临期")
        assertThat(request.systemPrompt).contains("夜宵")
        assertThat(request.systemPrompt).contains("省预算")

        val body = request.systemPrompt + "\n" + request.userText
        // 囤货现货（品名 / 商家 / 存放方式 / 临期状态）与关注单品进入请求上下文
        assertThat(body).contains("泡面店")
        assertThat(body).contains("红烧泡面")
        assertThat(body).contains("常温")
        assertThat(body).contains("临期")
        assertThat(body).contains("卤蛋")
        assertThat(body).contains("想买")
        assertThat(body).contains("2 元以内")
    }

    @Test
    fun pantryStockIsStrictlyExcludedUnderDefaultPolicyWhileTrackedItemsRemain() = runTest {
        configureByok()
        val m = merchant("泡面店")
        val today = clock.today().toEpochDay().toInt()
        pantry.upsert(
            PantryItemDraft(
                merchantId = m.merchant.id,
                itemName = "红烧泡面",
                quantity = 2,
                unit = "桶",
                storageType = PantryStorageType.ROOM_TEMP,
                expiresOnEpochDay = today + 3,
            ),
        )
        tracked.upsert(
            TrackedItemDraft(
                merchantId = m.merchant.id,
                itemName = "卤蛋",
                tag = TrackedItemTag.WANT_TO_TRY,
                targetPriceNote = "2 元以内",
            ),
        )
        transport.response = aiResponse("M1", "SAFE", "回购")

        svc.recommend(slot = null, oneShotDemand = null)

        val request = transport.requests.single()
        val body = request.systemPrompt + "\n" + request.userText
        // 默认关闭囤货现货：现货条目不进上下文；关注单品不受影响。
        assertThat(body).doesNotContain("红烧泡面")
        assertThat(body).contains("卤蛋")
    }

    @Test
    fun responseWithThinkBlockAndFenceIsParsedLeniently() = runTest {
        configureByok()
        val a = merchant("麻辣香锅")
        val b = merchant("轻食沙拉")
        transport.response = Result.success(
            """
            <think>用户偏好清淡，需要先排除重口。</think>
            ```json
            [{"code":"M2","slot":"SAFE","reason":"清淡不腻"}]
            ```
            """.trimIndent(),
        )

        val result = svc.recommend(slot = null, oneShotDemand = null)

        assertThat(result.source).isEqualTo(RecommendationSource.AI)
        assertThat(result.items.first().profile.merchant.id).isEqualTo(b.merchant.id)
        assertThat(transport.requests.single().userText).doesNotContain("<think>")
    }

    @Test
    fun unknownCodeAndAvoidedMerchantAreRejected() = runTest {
        configureByok()
        val a = merchant("麻辣香锅")
        merchant("避雷店", stance = MerchantStance.AVOID)
        transport.response = aiResponse("M99", "SAFE", "不存在的店", "M2", "SAFE", "避雷店")

        val result = svc.recommend(slot = null, oneShotDemand = null)

        assertThat(result.source).isEqualTo(RecommendationSource.LOCAL_FALLBACK)
        assertThat(result.fallbackNotice).isNotNull()
    }

    @Test
    fun transportFailureFallsBackSilentlyWithRestrainedNotice() = runTest {
        configureByok()
        merchant("麻辣香锅")
        transport.response = Result.failure(IllegalStateException("网关 500"))

        val result = svc.recommend(slot = null, oneShotDemand = null)

        assertThat(result.source).isEqualTo(RecommendationSource.LOCAL_FALLBACK)
        assertThat(result.fallbackNotice).isNotNull()
        assertThat(transport.callCount).isEqualTo(1)
    }

    @Test
    fun notConfiguredNeverCallsTransportAndFallsBackLocally() = runTest {
        merchant("麻辣香锅")

        val result = svc.recommend(slot = null, oneShotDemand = null)

        assertThat(transport.callCount).isEqualTo(0)
        assertThat(result.source).isEqualTo(RecommendationSource.LOCAL_FALLBACK)
        assertThat(result.items).isNotEmpty()
    }

    @Test
    fun coldStartInlineAllValidRecordsAndOmitsHistoryWhenEmpty() = runTest {
        configureByok()
        val a = merchant("麻辣香锅")
        records.upsert(
            MealRecordDraft(
                merchantId = a.merchant.id,
                itemNames = listOf("招牌冒菜"),
                paidPriceCents = 1680,
                sentiment = MealSentiment.GOOD,
                eatenAtEpochMillis = clock.nowEpochMillis() - 2_000_000L,
            ),
        )
        transport.response = aiResponse("M1", "SAFE", "回购")

        svc.recommend(slot = null, oneShotDemand = null)

        val userText = transport.requests.single().userText
        assertThat(userText).contains("招牌冒菜")
        assertThat(userText).contains("冷启动")
    }

    @Test
    fun slotRatiosFollowExplorationLevel() {
        assertThat(SlotContract.ratio(ExplorationLevel.CAUTIOUS)).isEqualTo(
            SlotContract.Ratio(safe = 3, explore = 0),
        )
        assertThat(SlotContract.ratio(ExplorationLevel.BALANCED)).isEqualTo(
            SlotContract.Ratio(safe = 2, explore = 1),
        )
        assertThat(SlotContract.ratio(ExplorationLevel.ADVENTUROUS)).isEqualTo(
            SlotContract.Ratio(safe = 1, explore = 2),
        )
    }

    @Test
    fun balancedLevelDowngradesOversubscribedExplorePicks() = runTest {
        configureByok()
        repeat(3) { merchant("待探店$it") }
        taste.updateUserLocked(UserLockedProfile(explorationLevel = ExplorationLevel.BALANCED))
        transport.response = aiResponse(
            "M1", "EXPLORE", "新店",
            "M2", "EXPLORE", "新店二",
            "M3", "EXPLORE", "新店三",
        )

        val result = svc.recommend(slot = null, oneShotDemand = null)

        val explore = result.items.count { it.slot == RecommendSlot.EXPLORE }
        assertThat(explore).isEqualTo(1)
    }

    @Test
    fun refreshBatchExcludesRecentPicksAndGraduallyReleases() = runTest {
        configureByok()
        val a = merchant("一号店", stance = MerchantStance.FAVORITE)
        val b = merchant("二号店", stance = MerchantStance.FAVORITE)
        val c = merchant("三号店")
        transport.response = aiResponse("M1", "SAFE", "回购", "M2", "FIT", "贴合")

        svc.recommend(slot = null, oneShotDemand = null)
        transport.response = aiResponse("M1", "EXPLORE", "尝鲜")
        val second = svc.recommend(slot = null, oneShotDemand = null, forceRefresh = true)

        assertThat(second.items.first().profile.merchant.id).isEqualTo(c.merchant.id)
        assertThat(second.items.none { it.profile.merchant.id == a.merchant.id }).isTrue()
    }

    @Test
    fun regularCacheIsReusedUntilDirtyAndOneShotDoesNotOverwrite() = runTest {
        configureByok()
        merchant("一号店")
        transport.response = aiResponse("M1", "SAFE", "回购")

        svc.recommend(slot = null, oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(1)

        // 常规缓存命中，不再发请求。
        svc.recommend(slot = null, oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(1)

        // 单次当下需求只写临时结果，不覆盖常规缓存。
        svc.recommend(slot = null, oneShotDemand = "想吃麻辣香锅")
        assertThat(transport.callCount).isEqualTo(2)

        svc.recommend(slot = null, oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(2)

        // 画像 / 记录 / 避雷变更仅本地标脏，下一次回到首页再发单次请求。
        svc.markCacheDirty()
        svc.recommend(slot = null, oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(3)
    }

    @Test
    fun oneShotFallbackDoesNotOverwriteRegularCache() = runTest {
        configureByok()
        merchant("一号店")
        transport.response = aiResponse("M1", "SAFE", "回购")
        svc.recommend(slot = null, oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(1)

        // 单次需求兜底（传输异常），只写临时槽位，不覆盖常规缓存。
        transport.response = Result.failure(IllegalStateException("网关 500"))
        val oneShot = svc.recommend(slot = null, oneShotDemand = "想吃麻辣香锅", forceRefresh = true)
        assertThat(oneShot.source).isEqualTo(RecommendationSource.LOCAL_FALLBACK)

        // 常规缓存仍是此前 AI 结果，不被兜底结果覆盖；单次需求那次失败尝试已计入调用数。
        val regular = svc.recommend(slot = null, oneShotDemand = null)
        assertThat(regular.source).isEqualTo(RecommendationSource.AI)
        assertThat(transport.callCount).isEqualTo(2)
    }

    @Test
    fun excludedBatchIsIsolatedByMealSlot() = runTest {
        configureByok()
        val a = merchant("一号店")
        merchant("二号店")
        merchant("三号店")
        transport.response = aiResponse("M1", "SAFE", "回购")

        svc.recommend(slot = MealSlot.LUNCH, oneShotDemand = null, forceRefresh = true)

        val dinner = svc.recommend(slot = MealSlot.DINNER, oneShotDemand = null, forceRefresh = true)

        assertThat(dinner.source).isEqualTo(RecommendationSource.AI)
        assertThat(dinner.items.first().profile.merchant.id).isEqualTo(a.merchant.id)
    }

    @Test
    fun balancedLevelDropsOverflowSafePicksInsteadOfRewritingToExplore() = runTest {
        configureByok()
        repeat(3) { merchant("稳妥店$it", stance = MerchantStance.FAVORITE) }
        taste.updateUserLocked(UserLockedProfile(explorationLevel = ExplorationLevel.BALANCED))
        transport.response = aiResponse(
            "M1", "SAFE", "回购",
            "M2", "SAFE", "回购二",
            "M3", "SAFE", "回购三",
        )

        val result = svc.recommend(slot = null, oneShotDemand = null)

        // 稳妥配额满后第三个收藏候选被丢弃，不被改写为待探尝鲜。
        assertThat(result.items.count { it.slot == RecommendSlot.SAFE }).isEqualTo(2)
        assertThat(result.items.count { it.slot == RecommendSlot.EXPLORE }).isEqualTo(0)
        assertThat(result.items).hasSize(2)
    }

    @Test
    fun cautiousLevelKeepsAllPicksSafe() = runTest {
        configureByok()
        repeat(3) { merchant("稳妥店$it", stance = MerchantStance.FAVORITE) }
        taste.updateUserLocked(UserLockedProfile(explorationLevel = ExplorationLevel.CAUTIOUS))
        transport.response = aiResponse(
            "M1", "SAFE", "回购",
            "M2", "SAFE", "回购二",
            "M3", "SAFE", "回购三",
        )

        val result = svc.recommend(slot = null, oneShotDemand = null)

        assertThat(result.items).hasSize(3)
        assertThat(result.items.none { it.slot == RecommendSlot.EXPLORE }).isTrue()
    }

    @Test
    fun recommendationBudgetContextOnlyCarriesEffectiveSlotValue() = runTest {
        configureByok()
        merchant("麻辣香锅")
        taste.updateUserLocked(
            UserLockedProfile(
                budget = TasteBudget(
                    globalMaxCents = 3000L,
                    slotOverrides = mapOf(MealSlot.LUNCH to 2500L, MealSlot.DINNER to 4000L),
                ),
            ),
        )
        transport.response = aiResponse("M1", "SAFE", "回购")

        svc.recommend(slot = MealSlot.LUNCH, oneShotDemand = null)

        val userText = transport.requests.single().userText
        assertThat(userText).contains("¥25.00")
        assertThat(userText).doesNotContain("¥30.00")
        assertThat(userText).doesNotContain("¥40.00")
    }

    @Test
    fun trackedItemPriceIsNotDeductedByBudget() = runTest {
        configureByok()
        val m = merchant("泡面店")
        tracked.upsert(
            TrackedItemDraft(
                merchantId = m.merchant.id,
                itemName = "卤蛋",
                tag = TrackedItemTag.WANT_TO_TRY,
                targetPriceNote = "2 元以内",
            ),
        )
        transport.response = aiResponse("M1", "SAFE", "回购")

        taste.updateUserLocked(UserLockedProfile(budget = TasteBudget(globalMaxCents = 3000L)))
        svc.recommend(slot = MealSlot.LUNCH, oneShotDemand = null, forceRefresh = true)
        val lowLines = transport.requests.last().userText.lines().filter { it.startsWith("- 关注：") }

        taste.updateUserLocked(UserLockedProfile(budget = TasteBudget(globalMaxCents = 8000L)))
        svc.recommend(slot = MealSlot.LUNCH, oneShotDemand = null, forceRefresh = true)
        val highLines = transport.requests.last().userText.lines().filter { it.startsWith("- 关注：") }

        assertThat(highLines).isEqualTo(lowLines)
        assertThat(lowLines).contains("- 关注：[泡面店] 卤蛋（想买），备注：2 元以内")
    }

    @Test
    fun manualAiSuccessIsPersistedForRecallWhileAutomaticLoadDoesNot() = runTest {
        configureByok()
        merchant("一号店")
        merchant("二号店")
        transport.response = aiResponse("M1", "SAFE", "回购")

        // 进入首页的自动加载不算手动请求，不写回看快照。
        svc.recommend(slot = null, oneShotDemand = null)
        assertThat(lastAiStore.recall()).isNull()

        // 手动请求成功后连同需求与条目落盘。
        svc.recommend(slot = null, oneShotDemand = "想吃香锅", manual = true)
        val recalled = lastAiStore.recall()
        assertThat(recalled).isNotNull()
        assertThat(recalled!!.demandSnapshot).isEqualTo("想吃香锅")
        assertThat(recalled.items).isNotEmpty()
    }

    @Test
    fun failureAndLocalFallbackDoNotOverwritePersistedSuccess() = runTest {
        configureByok()
        merchant("老店")
        merchant("陪跑店")
        transport.response = aiResponse("M1", "SAFE", "首推")
        svc.recommend(slot = null, oneShotDemand = null, manual = true)
        val first = lastAiStore.recall()!!
        assertThat(first.items).isNotEmpty()

        // 请求失败降级本地：上次成功快照保持不变。
        transport.response = Result.failure(IllegalStateException("网关 500"))
        val fallback = svc.recommend(slot = null, oneShotDemand = "换个口味", manual = true)
        assertThat(fallback.source).isEqualTo(RecommendationSource.LOCAL_FALLBACK)
        val recalledAfterFailure = lastAiStore.recall()
        assertThat(recalledAfterFailure!!.demandSnapshot).isEqualTo(first.demandSnapshot)
        assertThat(recalledAfterFailure.items.map { it.profile.merchant.id })
            .isEqualTo(first.items.map { it.profile.merchant.id })

        // 下一次手动 AI 成功才整体替换快照。
        transport.response = aiResponse("M1", "SAFE", "次推")
        val replaced = svc.recommend(
            slot = null,
            oneShotDemand = "新店需求",
            forceRefresh = true,
            manual = true,
        )
        assertThat(replaced.source).isEqualTo(RecommendationSource.AI)
        val recalledAfterSuccess = lastAiStore.recall()
        assertThat(recalledAfterSuccess!!.demandSnapshot).isEqualTo("新店需求")
        assertThat(recalledAfterSuccess.items).isNotEmpty()
    }

    @Test
    fun localFlipIsPurelyOfflineAndDoesNotWriteRecallSnapshot() = runTest {
        configureByok()
        val a = merchant("本地店")

        val flipped = svc.localFlip(slot = null)

        assertThat(transport.callCount).isEqualTo(0)
        assertThat(flipped.source).isEqualTo(RecommendationSource.LOCAL_FALLBACK)
        assertThat(flipped.items.map { it.profile.merchant.id }).contains(a.merchant.id)
        assertThat(lastAiStore.recall()).isNull()
    }

    @Test
    fun temporaryMerchantExcludedFromFallbackUntilMarkedTodayAndExpiresNextDay() = runTest {
        val temp = merchant("临时摊", schedule = MerchantSchedule.TEMPORARY)
        val permanent = merchant("常驻店", stance = MerchantStance.FAVORITE)

        // 未标记：临时出摊不进当日推荐候选，常驻店照常入选。
        var result = svc.recommend(slot = null, oneShotDemand = null)
        var ids = result.items.map { it.profile.merchant.id }
        assertThat(ids).contains(permanent.merchant.id)
        assertThat(ids).doesNotContain(temp.merchant.id)

        // 当日点「今天出摊了」：进入当天候选。
        merchants.markOpenToday(temp.merchant.id)
        result = svc.recommend(slot = null, oneShotDemand = null, forceRefresh = true)
        ids = result.items.map { it.profile.merchant.id }
        assertThat(ids).contains(temp.merchant.id)

        // 跨日：标记日早于今天，自动退出候选。
        clock.advanceByMillis(25L * 60 * 60 * 1000)
        result = svc.recommend(slot = null, oneShotDemand = null, forceRefresh = true)
        ids = result.items.map { it.profile.merchant.id }
        assertThat(ids).doesNotContain(temp.merchant.id)
    }
}
