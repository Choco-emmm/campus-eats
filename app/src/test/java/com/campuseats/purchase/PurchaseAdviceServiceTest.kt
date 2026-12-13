package com.campuseats.purchase

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.ActivityCardState
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.ExplorationLevel
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrderRepository
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryRepository
import com.campuseats.storage.PantrySpaceInflightService
import com.campuseats.storage.PantrySpaceStatus
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.ReplenishmentListProvider
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TasteBudget
import com.campuseats.storage.TasteProfileRepository
import com.campuseats.storage.TrackedItemDraft
import com.campuseats.storage.TrackedItemRepository
import com.campuseats.storage.TrackedItemTag
import com.campuseats.storage.UserLockedProfile
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2Transport
import com.campuseats.testutil.FakeSecretStore
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PurchaseAdviceServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var tracked: TrackedItemRepository
    private lateinit var activities: GroupBuyRepository
    private lateinit var pantry: PantryRepository
    private lateinit var orders: GroupBuyOrderRepository
    private lateinit var records: MealRecordRepository
    private lateinit var taste: TasteProfileRepository
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var secretStore: FakeSecretStore
    private lateinit var transport: FakeL2Transport
    private lateinit var scope: TestScope
    private lateinit var svc: PurchaseAdviceService

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock()
        merchants = MerchantRepository(database, clock)
        tracked = TrackedItemRepository(database, clock)
        activities = GroupBuyRepository(database, clock)
        pantry = PantryRepository(database, clock)
        orders = GroupBuyOrderRepository(database, clock)
        records = MealRecordRepository(database, clock)
        taste = TasteProfileRepository(database, clock)
        secretStore = FakeSecretStore()
        transport = FakeL2Transport()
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

    private fun service() = PurchaseAdviceService(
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

    private suspend fun configureByok() {
        preferences.updateL2Config("https://api.example.com/v1", "demo-model")
        secretStore.write("sk-test-key")
    }

    private suspend fun retailMerchant(name: String, stance: MerchantStance = MerchantStance.TO_EXPLORE) =
        merchants.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = SupplyMode.RETAIL_BRAND,
                stance = stance,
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

    private suspend fun onlineMerchant(name: String) = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = SupplyMode.ONLINE_BAKERY,
            channels = listOf(
                ChannelEntryDraft(
                    platform = ChannelPlatform.WECHAT_GROUP,
                    label = name,
                    rawTarget = "群 $name",
                    isPreferred = true,
                ),
            ),
        ),
    )

    /** 把内部结构化 JSON 包成 OpenAI 聊天补全响应；content 字符串由 JsonPrimitive 转义。 */
    private fun openAiBody(inner: String): Result<String> {
        val content = JsonPrimitive(inner).toString()
        return Result.success("""{"choices":[{"message":{"content":$content}}]}""")
    }

    private val emptyInner = """
        {"summary":"总览","groupBuyDecisions":[],"purchaseSuggestions":[],"openInspirations":[]}
    """.trimIndent()

    /** 含一条建议采购与一条库外灵感的非空 AI 响应，用于断言持久化结果可完整还原。 */
    private fun aiInner(merchantId: String) = """
        {"summary":"优先补常回购的干货。",
        "groupBuyDecisions":[],
        "purchaseSuggestions":[{"merchantId":"$merchantId","reason":"坚果快吃完了","targetPriceNote":"30 元以内"}],
        "openInspirations":[{"label":"干货","reason":"补点常备"}]}
    """.trimIndent()

    @Test
    fun configuredContextCarriesEligibleMerchantsTrackedActivitiesSpaceAndPrivatePantry() = runTest {
        configureByok()
        val retail = retailMerchant("坚果铺")
        val online = onlineMerchant("面包房")
        merchants.createMerchant(
            MerchantDraft(
                name = "避雷零售店",
                supplyMode = SupplyMode.RETAIL_BRAND,
                stance = MerchantStance.AVOID,
                channels = emptyList(),
            ),
        )
        merchants.createMerchant(
            MerchantDraft(
                name = "常驻外卖店",
                supplyMode = SupplyMode.DELIVERY,
                channels = emptyList(),
            ),
        )
        merchants.createMerchant(
            MerchantDraft(
                name = "校园团餐店",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )

        tracked.upsert(
            TrackedItemDraft(
                merchantId = retail.merchant.id,
                itemName = "每日坚果",
                tag = TrackedItemTag.WANT_TO_TRY,
                targetPriceNote = "30 元以内",
            ),
        )
        tracked.upsert(
            TrackedItemDraft(
                merchantId = online.merchant.id,
                itemName = "燕麦片",
                tag = TrackedItemTag.STAPLE,
            ),
        )
        tracked.upsert(
            TrackedItemDraft(
                merchantId = online.merchant.id,
                itemName = "避雷零食",
                tag = TrackedItemTag.AVOID,
            ),
        )

        val onlineActivity = activities.upsert(
            GroupBuyActivityDraft(
                merchantId = online.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                summary = "本周面包团购",
                disposition = GroupBuyDisposition.PENDING,
            ),
        )
        activities.upsert(
            GroupBuyActivityDraft(
                merchantId = online.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                summary = "今天团餐",
                disposition = GroupBuyDisposition.PENDING,
            ),
        )

        pantry.upsert(
            PantryItemDraft(
                merchantId = null,
                itemName = "家里寄的木耳",
                quantity = 1,
                unit = "份",
                storageType = PantryStorageType.ROOM_TEMP,
                sourceLabel = "家人寄的",
            ),
        )

        taste.updateUserLocked(
            UserLockedProfile(
                hardTaboos = listOf("辣"),
                explorationLevel = ExplorationLevel.ADVENTUROUS,
                budget = TasteBudget(globalMaxCents = 3800L),
            ),
        )

        val inner = """
            {"summary":"近期空间尚可，优先补常回购的干货。",
            "groupBuyDecisions":[{"activityId":"${onlineActivity.id}","verdict":"RECOMMEND","reason":"本周团购划算","suggestedItems":["全麦面包"]}],
            "purchaseSuggestions":[{"merchantId":"${retail.merchant.id}","trackedItemId":"","reason":"坚果快吃完了","targetPriceNote":"30 元以内"}],
            "openInspirations":[{"label":"干货","reason":"补点常备"}]}
        """.trimIndent()
        transport.response = openAiBody(inner)

        val result = svc.advise(oneShotDemand = "想补点干货")

        assertThat(result.source).isEqualTo(AdviceSource.AI)
        val request = transport.requests.single()
        val body = request.systemPrompt + "\n" + request.userText

        // 候选商家印象、关注单品、待处理活动、空间在途、私人囤货、画像与探索欲进入上下文。
        assertThat(body).contains("坚果铺")
        assertThat(body).contains("面包房")
        assertThat(body).contains("每日坚果")
        assertThat(body).contains("燕麦片")
        assertThat(body).contains("本周面包团购")
        assertThat(body).contains("家里寄的木耳")
        assertThat(body).contains("辣")
        assertThat(body).contains("爱尝鲜")

        // 常驻外卖与校园团餐严格排除；单餐参考预算不进入采购上下文。
        assertThat(body).doesNotContain("常驻外卖店")
        assertThat(body).doesNotContain("校园团餐店")
        assertThat(body).doesNotContain("3800")
        // 单品避雷不纳入关注单品上下文。
        assertThat(body).contains("想补点干货")
        assertThat(body).doesNotContain("避雷零食")

        assertThat(result.decisions).hasSize(1)
        assertThat(result.decisions.first().activityId).isEqualTo(onlineActivity.id)
        assertThat(result.suggestions).hasSize(1)
    }

    @Test
    fun archivedRetailMerchant_dropsOutOfPurchaseCandidateContext() = runTest {
        configureByok()
        val kept = retailMerchant("在营坚果铺")
        val archived = retailMerchant("误建零食店")
        tracked.upsert(
            TrackedItemDraft(
                merchantId = kept.merchant.id,
                itemName = "每日坚果",
                tag = TrackedItemTag.WANT_TO_TRY,
            ),
        )
        tracked.upsert(
            TrackedItemDraft(
                merchantId = archived.merchant.id,
                itemName = "误建薯片",
                tag = TrackedItemTag.WANT_TO_TRY,
            ),
        )

        merchants.setArchived(archived.merchant.id, archived = true)
        transport.response = openAiBody(emptyInner)

        svc.advise(oneShotDemand = null)

        val body = transport.requests.single().let { it.systemPrompt + "\n" + it.userText }
        assertThat(body).contains("在营坚果铺")
        assertThat(body).doesNotContain("误建零食店")
        assertThat(body).doesNotContain("误建薯片")
    }

    @Test
    fun upcomingPreviewEntersContextAndKeepsGenerationStateSnapshot() = runTest {
        configureByok()
        val online = onlineMerchant("面包房")
        val preview = activities.upsert(
            GroupBuyActivityDraft(
                merchantId = online.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                openAtEpochMillis = clock.nowEpochMillis() + 24 * 60 * 60_000L,
                summary = "明天贝果预告 12 元",
                disposition = GroupBuyDisposition.PENDING,
            ),
        )

        transport.response = openAiBody(
            """
            {"summary":"预告可先对比。",
            "groupBuyDecisions":[{"activityId":"${preview.id}","verdict":"WATCH","reason":"预告价划算","suggestedItems":["贝果"]}],
            "purchaseSuggestions":[],"openInspirations":[]}
            """.trimIndent(),
        )

        val result = svc.advise(oneShotDemand = null)

        assertThat(result.source).isEqualTo(AdviceSource.AI)
        val request = transport.requests.single()
        val body = request.systemPrompt + "\n" + request.userText

        // 已确认预告进入上下文：选品 / 价格线索、开订时刻、渠道与待开团状态都在正文中。
        assertThat(body).contains("明天贝果预告 12 元")
        assertThat(body).contains("面包房")
        assertThat(body).contains("待开团预告")

        // 决策卡片冻结生成时刻的活动状态快照；生成时间随结果保留。
        val decision = result.decisions.single()
        assertThat(decision.activityId).isEqualTo(preview.id)
        assertThat(decision.cardState).isEqualTo(ActivityCardState.UPCOMING_PREVIEW)
        assertThat(result.generatedAtEpochMillis).isGreaterThan(0L)
    }

    @Test
    fun unavailableZoneExcludesAffiliatedCandidatesAndRecordsReason() = runTest {
        configureByok()
        val fridgeMerchant = retailMerchant("冷藏面包店")
        val roomMerchant = retailMerchant("干货铺")

        pantry.upsert(
            PantryItemDraft(
                merchantId = fridgeMerchant.merchant.id,
                itemName = "冷藏鲜奶",
                quantity = 1,
                unit = "份",
                storageType = PantryStorageType.FRIDGE,
            ),
        )
        pantry.upsert(
            PantryItemDraft(
                merchantId = roomMerchant.merchant.id,
                itemName = "干木耳",
                quantity = 1,
                unit = "份",
                storageType = PantryStorageType.ROOM_TEMP,
            ),
        )
        preferences.setPantrySpaceStatus(PantryStorageType.FRIDGE, PantrySpaceStatus.UNAVAILABLE)
        transport.response = openAiBody(
            """{"summary":"干货优先补常备。","groupBuyDecisions":[],
            "purchaseSuggestions":[{"merchantId":"${roomMerchant.merchant.id}","reason":"干货快吃完了","targetPriceNote":null}],
            "openInspirations":[]}""".trimIndent(),
        )

        val result = svc.advise(oneShotDemand = null)

        assertThat(result.source).isEqualTo(AdviceSource.AI)
        val request = transport.requests.single()
        val body = request.systemPrompt + "\n" + request.userText

        // 冷藏温区已标记无此空间：有冷藏囤货证据的商家被确定性剔除并记录理由，常温商家保留。
        assertThat(body).contains("干货铺")
        assertThat(body).contains("已因无对应空间剔除的候选")
        assertThat(body).contains("冷藏面包店：现有囤货归属已标记无此空间的温区")
        // 系统提示明确要求避开需要冷藏 / 冷冻保存的商品。
        assertThat(request.systemPrompt).contains("无此空间")
    }

    @Test
    fun localFallback_doesNotBreakPersistedDecisionCardState() = runTest {
        configureByok()
        val online = onlineMerchant("面包房")
        val preview = activities.upsert(
            GroupBuyActivityDraft(
                merchantId = online.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                openAtEpochMillis = clock.nowEpochMillis() + 24 * 60 * 60_000L,
                summary = "明天贝果预告 12 元",
                disposition = GroupBuyDisposition.PENDING,
            ),
        )
        transport.response = openAiBody(
            """
            {"summary":"预告可先对比。",
            "groupBuyDecisions":[{"activityId":"${preview.id}","verdict":"WATCH","reason":"预告价划算","suggestedItems":["贝果"]}],
            "purchaseSuggestions":[],"openInspirations":[]}
            """.trimIndent(),
        )
        val first = svc.advise(oneShotDemand = null)
        assertThat(first.source).isEqualTo(AdviceSource.AI)
        assertThat(first.decisions.single().cardState).isEqualTo(ActivityCardState.UPCOMING_PREVIEW)

        // AI 不可用：走既有本地降级路径，不覆盖持久化的历史建议卡片状态。
        transport.response = Result.failure(IllegalStateException("网关 500"))
        val fallback = svc.advise(oneShotDemand = null, forceRefresh = true)
        assertThat(fallback.source).isEqualTo(AdviceSource.LOCAL_FALLBACK)

        val restarted = service()
        val cached = restarted.advise(oneShotDemand = null)
        assertThat(cached.source).isEqualTo(AdviceSource.AI)
        val cachedDecision = cached.decisions.single()
        assertThat(cachedDecision.activityId).isEqualTo(preview.id)
        assertThat(cachedDecision.cardState).isEqualTo(ActivityCardState.UPCOMING_PREVIEW)
        assertThat(cached.generatedAtEpochMillis).isEqualTo(first.generatedAtEpochMillis)
    }

    @Test
    fun notConfiguredNeverCallsTransportAndReturnsLocalPanel() = runTest {
        val result = svc.advise(oneShotDemand = null)

        assertThat(transport.callCount).isEqualTo(0)
        assertThat(result.source).isEqualTo(AdviceSource.LOCAL_FALLBACK)
        assertThat(result.fallbackNotice).isNotNull()
        assertThat(result.localPanel).isNotNull()
        assertThat(result.decisions).isEmpty()
        assertThat(result.suggestions).isEmpty()
    }

    @Test
    fun transportFailureFallsBackSilentlyWithoutException() = runTest {
        configureByok()
        retailMerchant("坚果铺")
        transport.response = Result.failure(IllegalStateException("网关 500"))

        val result = svc.advise(oneShotDemand = null)

        assertThat(result.source).isEqualTo(AdviceSource.LOCAL_FALLBACK)
        assertThat(transport.callCount).isEqualTo(1)
    }

    @Test
    fun unparseableResponseFallsBackLocally() = runTest {
        configureByok()
        retailMerchant("坚果铺")
        transport.response = Result.success("```\n不是 JSON\n```")

        val result = svc.advise(oneShotDemand = null)

        assertThat(result.source).isEqualTo(AdviceSource.LOCAL_FALLBACK)
    }

    @Test
    fun cacheHitReusesResultAndCrossDayExpires() = runTest {
        configureByok()
        retailMerchant("坚果铺")
        transport.response = openAiBody(emptyInner)

        svc.advise(oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(1)

        // 当日缓存命中，不再发请求。
        svc.advise(oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(1)

        // 跨自然日缓存失效，重新请求。
        clock.advanceByMillis(25 * 60 * 60 * 1000L)
        svc.advise(oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(2)
    }

    @Test
    fun differentDemandDoesNotReuseCache() = runTest {
        configureByok()
        retailMerchant("坚果铺")
        transport.response = openAiBody(emptyInner)

        svc.advise(oneShotDemand = "想买坚果")
        assertThat(transport.callCount).isEqualTo(1)

        svc.advise(oneShotDemand = "想买燕麦")
        assertThat(transport.callCount).isEqualTo(2)

        // 回到最初需求，需求快照不匹配，仍视为新请求。
        svc.advise(oneShotDemand = "想买坚果")
        assertThat(transport.callCount).isEqualTo(3)
    }

    @Test
    fun markCacheDirtyForcesNextRequest() = runTest {
        configureByok()
        retailMerchant("坚果铺")
        transport.response = openAiBody(emptyInner)

        svc.advise(oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(1)

        svc.markCacheDirty()
        svc.advise(oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(2)
    }

    @Test
    fun persistedCacheHitsOnColdStartWithZeroTransportCalls() = runTest {
        configureByok()
        val retail = retailMerchant("坚果铺")
        transport.response = openAiBody(aiInner(retail.merchant.id))

        val first = svc.advise(oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(1)

        // 模拟进程重启：复用同一 DataStore 仓库构造全新服务实例。
        val restarted = service()
        val second = restarted.advise(oneShotDemand = null)

        // 冷启动命中持久化结果：不新增模型调用，生成时间与四段建议保持不变。
        assertThat(transport.callCount).isEqualTo(1)
        assertThat(second.generatedAtEpochMillis).isEqualTo(first.generatedAtEpochMillis)
        assertThat(second.summary).isEqualTo(first.summary)
        assertThat(second.decisions).isEqualTo(first.decisions)
        assertThat(second.suggestions).isEqualTo(first.suggestions)
        assertThat(second.inspirations).isEqualTo(first.inspirations)
    }

    @Test
    fun persistedSameDaySecondOpenReusesResultWithoutCalls() = runTest {
        configureByok()
        val retail = retailMerchant("坚果铺")
        transport.response = openAiBody(aiInner(retail.merchant.id))

        svc.advise(oneShotDemand = "想买坚果")
        assertThat(transport.callCount).isEqualTo(1)

        val restarted = service()
        restarted.advise(oneShotDemand = "想买坚果")
        assertThat(transport.callCount).isEqualTo(1)
    }

    @Test
    fun persistedCacheMissesOnDemandChangeAndDirtyMark() = runTest {
        configureByok()
        val retail = retailMerchant("坚果铺")
        transport.response = openAiBody(aiInner(retail.merchant.id))

        svc.advise(oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(1)

        // 空需求 → 有需求：需求快照变化，重新请求。
        service().advise(oneShotDemand = "想买燕麦")
        assertThat(transport.callCount).isEqualTo(2)

        // 需求文本变化：快照不匹配，重新请求。
        service().advise(oneShotDemand = "想买坚果")
        assertThat(transport.callCount).isEqualTo(3)

        // dirty 标记随持久化留存：新进程实例仍视为失效。
        svc.markCacheDirty()
        service().advise(oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(4)
    }

    @Test
    fun forceRefreshOverwritesPersistedContent() = runTest {
        configureByok()
        val retail = retailMerchant("坚果铺")
        transport.response = openAiBody(
            """{"summary":"旧总览","groupBuyDecisions":[],
            "purchaseSuggestions":[{"merchantId":"${retail.merchant.id}","reason":"坚果快吃完了","targetPriceNote":null}],
            "openInspirations":[]}""".trimIndent(),
        )
        val first = svc.advise(oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(1)

        clock.advanceByMillis(60_000L)
        transport.response = openAiBody(
            """{"summary":"新总览","groupBuyDecisions":[],
            "purchaseSuggestions":[{"merchantId":"${retail.merchant.id}","reason":"坚果快吃完了","targetPriceNote":null}],
            "openInspirations":[]}""".trimIndent(),
        )
        svc.advise(oneShotDemand = null, forceRefresh = true)
        assertThat(transport.callCount).isEqualTo(2)

        // 新进程实例读到的是被覆盖后的最新持久化内容。
        val cached = service().advise(oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(2)
        assertThat(cached.summary).isEqualTo("新总览")
        assertThat(cached.generatedAtEpochMillis).isNotEqualTo(first.generatedAtEpochMillis)
    }

    @Test
    fun persistedCacheExpiresAcrossNaturalDay() = runTest {
        configureByok()
        val retail = retailMerchant("坚果铺")
        transport.response = openAiBody(aiInner(retail.merchant.id))

        svc.advise(oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(1)

        // 时钟推进到次日：持久化缓存不命中，当天首开重新请求一次。
        clock.advanceByMillis(25 * 60 * 60 * 1000L)
        service().advise(oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(2)
    }

    @Test
    fun corruptPersistedCacheFallsBackToMissWithoutCrash() = runTest {
        configureByok()
        val retail = retailMerchant("坚果铺")
        // 直接写入损坏 JSON，模拟旧版本残留或写入损坏；解析失败按无缓存处理。
        preferences.writeAdviceCacheJson("{not-json", dirty = false)
        transport.response = openAiBody(aiInner(retail.merchant.id))

        val result = svc.advise(oneShotDemand = null)
        assertThat(result.source).isEqualTo(AdviceSource.AI)
        assertThat(transport.callCount).isEqualTo(1)
    }

    @Test
    fun persistedCacheWithMissingFieldsIsTreatedAsMiss() = runTest {
        configureByok()
        retailMerchant("坚果铺")
        // 缺关键字段的快照记录：容错回退到无缓存，不抛异常。
        preferences.writeAdviceCacheJson("""{"epochDay":0}""", dirty = false)
        transport.response = openAiBody(emptyInner)

        svc.advise(oneShotDemand = null)
        assertThat(transport.callCount).isEqualTo(1)
    }

    @Test
    fun merchantPrivateNote_neverReachesPurchaseRequestBody() = runTest {
        configureByok()
        val secret = "老板留的暗号m9x2"
        merchants.createMerchant(
            MerchantDraft(
                name = "坚果铺",
                supplyMode = SupplyMode.RETAIL_BRAND,
                stance = MerchantStance.FAVORITE,
                notes = secret,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        label = "坚果铺",
                        rawTarget = "https://dpurl.cn/坚果铺",
                        isPreferred = true,
                    ),
                ),
            ),
        )
        transport.response = openAiBody(emptyInner)

        // #237 修订 ADR-0012：关闭「允许将商家备注用于 AI 推荐与采购」后彻底不进入采购请求体。
        preferences.setAiIncludeMerchantNotes(false)
        svc.advise(oneShotDemand = "想补点干货")

        val body = transport.requests.single().let { it.systemPrompt + "\n" + it.userText }
        assertThat(body).doesNotContain(secret)
    }
}
