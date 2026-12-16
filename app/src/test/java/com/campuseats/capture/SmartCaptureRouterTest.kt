package com.campuseats.capture

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionSupport
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.FakeOcrEngine
import com.campuseats.testutil.FakeSecretStore
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 智能捕获路由编排测试：四类意图判别、Tab 先验传递、跨类型自动纠偏与一键切回、离线降级。
 * 结构化解析复用既有服务，这里只断言路由决策与载荷分桶。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmartCaptureRouterTest {

    @get:org.junit.Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: CampusEatsDatabase
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leadRepository: CaptureLeadRepository
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var ocrEngine: FakeOcrEngine
    private lateinit var secretStore: FakeSecretStore
    private lateinit var classifyL2: FakeL2ParserClient
    private lateinit var dataStoreScope: CoroutineScope
    private var env: VisionEnvironment = offlineEnv()

    private val router: SmartCaptureRouter by lazy {
        val groupBuyService = GroupBuyActiveImportService(
            ocrEngine = ocrEngine,
            merchants = merchants,
            groupBuys = groupBuys,
            clock = FakeClock(1_760_000_000_000L),
            resolveVision = { env },
            l2Client = classifyL2,
            imageDataUrlProvider = { "data:image/jpeg;base64,TEST" },
        )
        val mealService = MealCaptureService(
            ocrEngine = ocrEngine,
            merchants = merchants,
            clock = FakeClock(1_760_000_000_000L),
            resolveVision = { env },
            l2Client = classifyL2,
        )
        val orderService = com.campuseats.order.OrderRecognitionService(
            ocrEngine = ocrEngine,
            l2Client = classifyL2,
            clock = FakeClock(1_760_000_000_000L),
            resolveVision = { env },
            imageDataUrlProvider = { "data:image/jpeg;base64,TEST" },
        )
        val favoritesService = FavoritesImportService(
            ocrEngine = ocrEngine,
            merchants = merchants,
            preferences = preferences,
            secretStore = secretStore,
            l2Client = classifyL2,
            resolveVision = { env },
        )
        SmartCaptureRouter(
            groupBuyService = groupBuyService,
            mealService = mealService,
            orderService = orderService,
            favoritesService = favoritesService,
            l2Client = classifyL2,
            resolveVision = { env },
        )
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        groupBuys = GroupBuyRepository(database, clock)
        leadRepository = CaptureLeadRepository(database, clock, groupBuys)
        dataStoreScope = TestScope(UnconfinedTestDispatcher())
        val dataStore: DataStore<Preferences> = TestFixtures.newTestDataStore(
            directory = tempFolder.newFolder("prefs"),
            scope = dataStoreScope,
        )
        preferences = UserPreferencesRepository(dataStore)
        ocrEngine = FakeOcrEngine(
            text = """
                美团 我的收藏
                甜品商家A
                半糖烘焙
                吐司 x2 ¥13.80
                实付 ¥27.60
                张三 13800138000
                收货地址：杭州西湖
                【吐司团】周五20:00截单 https://weidian.com/?userid=toast
            """.trimIndent(),
        )
        secretStore = FakeSecretStore("test-key")
        classifyL2 = FakeL2ParserClient()
    }

    @After
    fun tearDown() {
        dataStoreScope.cancel()
        database.close()
    }

    private fun aiEnv() = VisionEnvironment(
        mode = VisionMode.AUTO,
        configured = true,
        support = VisionSupport.SUPPORTED,
        isOnline = true,
    )

    private fun offlineEnv() = VisionEnvironment(
        mode = VisionMode.OFFLINE_ONLY,
        configured = false,
        support = VisionSupport.UNKNOWN,
        isOnline = false,
    )

    private fun respondClassifier(intent: String, confidence: Double = 0.9) {
        classifyL2.response = Result.success("""{"intent":"$intent","confidence":$confidence}""")
    }

    @Test
    fun aiAllowed_routesEachClassifiedKindToMatchingDraft() = runTest {
        env = aiEnv()
        val cases = listOf(
            CaptureKind.GROUP_BUY to "GROUP_BUY",
            CaptureKind.ORDER to "ORDER",
            CaptureKind.MEAL to "MEAL",
            CaptureKind.FAVORITES to "FAVORITES",
        )
        cases.forEach { (expected, intent) ->
            respondClassifier(intent)
            val result = router.routeImage("uri-$expected", ContextHint.NONE)
            assertThat(result).isInstanceOf(SmartCaptureResult.Routed::class.java)
            val routed = result as SmartCaptureResult.Routed
            assertThat(routed.kind).isEqualTo(expected)
            assertThat(routed.redirected).isFalse()
            assertThat(routed.originalHint).isEqualTo(ContextHint.NONE)
        }
    }

    @Test
    fun offlineUsesTabHintAndNoPrioritReturnsNeedsKindSelection() = runTest {
        env = offlineEnv()

        val groupResult = router.routeImage("uri-group", ContextHint.GROUP_BUY)
        assertThat(groupResult).isInstanceOf(SmartCaptureResult.Routed::class.java)
        assertThat((groupResult as SmartCaptureResult.Routed).kind).isEqualTo(CaptureKind.GROUP_BUY)

        val mealResult = router.routeImage("uri-meal", ContextHint.MEAL)
        assertThat((mealResult as SmartCaptureResult.Routed).kind).isEqualTo(CaptureKind.MEAL)

        val favoritesResult = router.routeImages(listOf("uri-fav"), ContextHint.FAVORITES)
        assertThat((favoritesResult as SmartCaptureResult.Routed).kind).isEqualTo(CaptureKind.FAVORITES)

        val noHint = router.routeImage("uri-none", ContextHint.NONE)
        assertThat(noHint).isInstanceOf(SmartCaptureResult.NeedsKindSelection::class.java)
        assertThat((noHint as SmartCaptureResult.NeedsKindSelection).hint).isEqualTo(ContextHint.NONE)
    }

    @Test
    fun aiHighConfidenceCrossTypeRedirectsAndRecordsOriginalHint() = runTest {
        env = aiEnv()
        // 开团 Tab 先验是 GROUP_BUY，但高置信判别为 ORDER：自动纠偏到订单草稿并记录切回目标。
        respondClassifier("ORDER", confidence = 0.92)

        val result = router.routeImage("uri-order", ContextHint.GROUP_BUY)
        assertThat(result).isInstanceOf(SmartCaptureResult.Routed::class.java)
        val routed = result as SmartCaptureResult.Routed
        assertThat(routed.kind).isEqualTo(CaptureKind.ORDER)
        assertThat(routed.redirected).isTrue()
        assertThat(routed.originalHint).isEqualTo(ContextHint.GROUP_BUY)
    }

    @Test
    fun aiLowConfidenceKeepsTabHint() = runTest {
        env = aiEnv()
        respondClassifier("ORDER", confidence = 0.3)

        val result = router.routeImage("uri-group", ContextHint.GROUP_BUY)
        assertThat(result).isInstanceOf(SmartCaptureResult.Routed::class.java)
        val routed = result as SmartCaptureResult.Routed
        assertThat(routed.kind).isEqualTo(CaptureKind.GROUP_BUY)
        assertThat(routed.redirected).isFalse()
    }

    @Test
    fun classifierMissingConfidence_keepsTabHintWithoutRedirect() = runTest {
        env = aiEnv()
        // 分类结果缺 confidence 字段：不得误纠偏，保持 GROUP_BUY 先验，不弹纠偏条。
        classifyL2.response = Result.success("""{"intent":"ORDER"}""")

        val result = router.routeImage("uri-group", ContextHint.GROUP_BUY)
        assertThat(result).isInstanceOf(SmartCaptureResult.Routed::class.java)
        val routed = result as SmartCaptureResult.Routed
        assertThat(routed.kind).isEqualTo(CaptureKind.GROUP_BUY)
        assertThat(routed.redirected).isFalse()
    }

    @Test
    fun classifierUnparseableConfidence_keepsTabHintWithoutRedirect() = runTest {
        env = aiEnv()
        // confidence 不可解析（非数值）：同样按缺省处理，保持先验、不纠偏。
        classifyL2.response = Result.success("""{"intent":"ORDER","confidence":"很高"}""")

        val result = router.routeText("吐司 x2 ¥13.80 实付 ¥27.60", ContextHint.GROUP_BUY)
        assertThat(result).isInstanceOf(SmartCaptureResult.Routed::class.java)
        val routed = result as SmartCaptureResult.Routed
        assertThat(routed.kind).isEqualTo(CaptureKind.GROUP_BUY)
        assertThat(routed.redirected).isFalse()
    }

    @Test
    fun classifierFailureFallsBackToOfflineHintChain() = runTest {
        env = aiEnv()
        classifyL2.response = Result.failure(IllegalStateException("未配置 AI 端点"))

        val result = router.routeText("吐司团 周五20:00截单 https://weidian.com/?userid=toast", ContextHint.GROUP_BUY)
        assertThat(result).isInstanceOf(SmartCaptureResult.Routed::class.java)
        val routed = result as SmartCaptureResult.Routed
        assertThat(routed.kind).isEqualTo(CaptureKind.GROUP_BUY)
        assertThat(routed.redirected).isFalse()
    }

    @Test
    fun textRouteResolvesKindAndProducesTargetPayload() = runTest {
        env = offlineEnv()

        val orderResult = router.routeText(
            "吐司 x2 ¥13.80 实付 ¥27.60 张三 13800138000",
            ContextHint.ORDER,
        )
        val routed = orderResult as SmartCaptureResult.Routed
        assertThat(routed.kind).isEqualTo(CaptureKind.ORDER)
        assertThat(routed.payload?.order).isNotNull()

        val mealResult = router.routeText(
            "吐司 x2 ¥13.80 实付 ¥27.60 商家：半糖烘焙",
            ContextHint.MEAL,
        )
        val mealRouted = mealResult as SmartCaptureResult.Routed
        assertThat(mealRouted.kind).isEqualTo(CaptureKind.MEAL)
        assertThat(mealRouted.payload?.meal?.fromAi).isTrue()
    }
}
