package com.campuseats.capture

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionSupport
import com.campuseats.parser.L2NotConfiguredException
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.FakeOcrEngine
import com.campuseats.testutil.FakeSecretStore
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FavoritesImportServiceTest {

    @get:org.junit.Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: CampusEatsDatabase
    private lateinit var repository: MerchantRepository
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var dataStoreScope: TestScope
    private lateinit var ocrEngine: FakeOcrEngine
    private lateinit var l2Client: FakeL2ParserClient
    private lateinit var secretStore: FakeSecretStore
    private lateinit var service: FavoritesImportService
    private lateinit var existingMerchantId: String

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = FakeClock(1_760_000_000_000L)
        repository = MerchantRepository(database, clock)
        val existing = repository.createMerchant(
            MerchantDraft(
                name = "甜品商家A",
                supplyMode = SupplyMode.DELIVERY,
                stance = MerchantStance.FAVORITE,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        label = "美团店",
                        rawTarget = "https://dpurl.cn/demo-a",
                        isPreferred = true,
                    )
                ),
            )
        )
        existingMerchantId = existing.merchant.id

        dataStoreScope = TestScope(UnconfinedTestDispatcher())
        val dataStore: DataStore<Preferences> = TestFixtures.newTestDataStore(
            directory = tempFolder.newFolder("prefs"),
            scope = dataStoreScope,
        )
        preferences = UserPreferencesRepository(dataStore)
        ocrEngine = FakeOcrEngine()
        l2Client = FakeL2ParserClient()
        secretStore = FakeSecretStore()
        service = FavoritesImportService(
            ocrEngine = ocrEngine,
            merchants = repository,
            preferences = preferences,
            secretStore = secretStore,
            l2Client = l2Client,
        )
    }

    @After
    fun tearDown() {
        dataStoreScope.cancel()
        database.close()
    }

    @Test
    fun multiScreenshotImport_mergesSameNameAndCreatesOthersWithDeliveryToExploreDefaults() = runTest {
        ocrEngine.texts["uri-1"] = "美团 我的收藏\n甜品商家A\n4.8分 月售1200\n半糖烘焙"
        ocrEngine.texts["uri-2"] = "淘宝 闪购收藏\n山野面包房"

        val analysis = service.analyze(listOf("uri-1", "uri-2")).getOrThrow()
        val preview = service.buildPreview(analysis)

        assertThat(preview.map { it.name })
            .containsExactly("甜品商家A", "半糖烘焙", "山野面包房")
        assertThat(preview.first { it.name == "甜品商家A" }.existingMerchantId)
            .isEqualTo(existingMerchantId)
        assertThat(preview.first { it.name == "山野面包房" }.platform)
            .isEqualTo(FavoritesPlatform.TAOBAO_SHANGOU)

        val summary = service.save(
            preview.map { item ->
                FavoritesImportDecision(
                    item = item,
                    selected = true,
                    name = item.name,
                    mergeIntoMerchantId = item.existingMerchantId,
                )
            }
        )

        assertThat(summary.created).isEqualTo(2)
        assertThat(summary.merged).isEqualTo(1)

        val existing = repository.observeMerchant(existingMerchantId).first()!!
        assertThat(existing.channels.map { it.platform })
            .containsExactly(ChannelPlatform.MEITUAN, ChannelPlatform.MEITUAN)
        assertThat(existing.channels.last().rawTarget).isEqualTo("甜品商家A")
        // 库内同名商家保留原印象，导入不覆盖。
        assertThat(existing.merchant.stance).isEqualTo(MerchantStance.FAVORITE)

        val created = repository.observeMerchants().first().single { it.merchant.name == "半糖烘焙" }
        assertThat(created.merchant.supplyMode).isEqualTo(SupplyMode.DELIVERY)
        assertThat(created.merchant.stance).isEqualTo(MerchantStance.TO_EXPLORE)
        assertThat(created.channels.single().platform).isEqualTo(ChannelPlatform.MEITUAN)
        assertThat(created.channels.single().rawTarget).isEqualTo("半糖烘焙")

        val taobao = repository.observeMerchants().first().single { it.merchant.name == "山野面包房" }
        assertThat(taobao.channels.single().platform).isEqualTo(ChannelPlatform.TAOBAO_SHANGOU)
    }

    @Test
    fun existingMerchant_keepsOriginalStance_evenWhenPreviewChoseOtherStance() = runTest {
        val avoided = repository.createMerchant(
            MerchantDraft(
                name = "避雷老店",
                supplyMode = SupplyMode.DELIVERY,
                stance = MerchantStance.AVOID,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        label = "美团店",
                        rawTarget = "https://dpurl.cn/demo-avoid",
                        isPreferred = true,
                    )
                ),
            )
        )

        val previewItem = FavoritesImportPreviewItem(
            key = "meituan|避雷老店|1",
            name = "避雷老店",
            platform = FavoritesPlatform.MEITUAN,
            existingMerchantId = avoided.merchant.id,
            existingMerchantName = avoided.merchant.name,
            existingStance = MerchantStance.AVOID,
        )
        // 预览里即便选了「收藏」，合并入库也必须保留库内原印象「避雷」。
        val summary = service.save(
            listOf(
                FavoritesImportDecision(
                    item = previewItem,
                    selected = true,
                    name = previewItem.name,
                    mergeIntoMerchantId = avoided.merchant.id,
                    stance = MerchantStance.FAVORITE,
                )
            )
        )

        assertThat(summary.merged).isEqualTo(1)
        val after = repository.observeMerchant(avoided.merchant.id).first()!!
        assertThat(after.merchant.stance).isEqualTo(MerchantStance.AVOID)
        assertThat(after.channels.map { it.rawTarget }).contains("避雷老店")
    }

    @Test
    fun newMerchant_importsStanceChosenInPreview() = runTest {
        val previewItem = FavoritesImportPreviewItem(
            key = "meituan|城市咖啡|1",
            name = "城市咖啡",
            platform = FavoritesPlatform.MEITUAN,
        )

        service.save(
            listOf(
                FavoritesImportDecision(
                    item = previewItem,
                    selected = true,
                    name = previewItem.name,
                    mergeIntoMerchantId = null,
                    stance = MerchantStance.NEUTRAL,
                )
            )
        )

        val created = repository.observeMerchants().first().single { it.merchant.name == "城市咖啡" }
        assertThat(created.merchant.stance).isEqualTo(MerchantStance.NEUTRAL)
    }

    @Test
    fun unselectedAndBlankNames_areSkipped() = runTest {
        ocrEngine.text = "美团收藏\n甜品商家A\n半糖烘焙"
        val preview = service.buildPreview(service.analyze(listOf("uri-1")).getOrThrow())

        val summary = service.save(
            listOf(
                FavoritesImportDecision(preview[0], selected = false, name = preview[0].name, mergeIntoMerchantId = null),
                FavoritesImportDecision(preview[1], selected = true, name = "  ", mergeIntoMerchantId = null),
            )
        )

        assertThat(summary.total).isEqualTo(0)
        assertThat(summary.skipped).isEqualTo(2)
    }

    @Test
    fun partialOcrFailure_stillReturnsCandidatesWithWarning() = runTest {
        ocrEngine.texts["good"] = "美团收藏\n半糖烘焙"
        ocrEngine.failUris += "bad"

        val analysis = service.analyze(listOf("good", "bad")).getOrThrow()

        assertThat(analysis.candidates.map { it.name }).containsExactly("半糖烘焙")
        assertThat(analysis.warnings).isNotEmpty()
    }

    @Test
    fun ocrThrowsInsteadOfReturningFailure_isDegradedPerScreenshot() = runTest {
        val throwingEngine = object : OcrEngine {
            override suspend fun recognizeText(imageUri: String): Result<String> =
                if (imageUri == "denied") throw SecurityException("no access to $imageUri")
                else Result.success("美团收藏\n半糖烘焙")
        }
        val throwingService = FavoritesImportService(
            ocrEngine = throwingEngine,
            merchants = repository,
            preferences = preferences,
            secretStore = secretStore,
            l2Client = l2Client,
        )

        val analysis = throwingService.analyze(listOf("ok", "denied")).getOrThrow()

        assertThat(analysis.candidates.map { it.name }).containsExactly("半糖烘焙")
        assertThat(analysis.warnings).isNotEmpty()
    }

    @Test
    fun assistWithAi_withoutConfig_failsBeforeAnyRequest() = runTest {
        val result = service.assistWithAi("美团收藏\n半糖烘焙", null)

        assertThat(result.exceptionOrNull()).isInstanceOf(L2NotConfiguredException::class.java)
        assertThat(l2Client.callCount).isEqualTo(0)
    }

    @Test
    fun assistWithAi_configured_parsesStoreNamesAndRedactsFirst() = runTest {
        preferences.updateL2Config("https://api.example.com/v1", "demo-model")
        secretStore.write("sk-demo")
        l2Client.response = Result.success("平台：淘宝闪购\n山野面包房\n城市咖啡")

        val candidates = service.assistWithAi("淘宝宝贝收藏 13800001111\n山野面包房", null).getOrThrow()

        assertThat(candidates.map { it.name }).containsExactly("山野面包房", "城市咖啡")
        assertThat(candidates.map { it.platform }.toSet())
            .containsExactly(FavoritesPlatform.TAOBAO_SHANGOU)
        assertThat(l2Client.calls.single().text).doesNotContain("13800001111")
        assertThat(l2Client.calls.single().systemPrompt).contains("店铺名称")
    }

    // ---------- 三档识图策略 ----------

    private fun visionEnv(
        mode: VisionMode,
        configured: Boolean = true,
        support: VisionSupport = VisionSupport.SUPPORTED,
        online: Boolean = true,
    ) = VisionEnvironment(mode, configured, support, online)

    private fun visionService(env: VisionEnvironment, l2: FakeL2ParserClient) =
        FavoritesImportService(
            ocrEngine = ocrEngine,
            merchants = repository,
            preferences = preferences,
            secretStore = secretStore,
            l2Client = l2,
            resolveVision = { env },
            imageDataUrlProvider = { "data:image/jpeg;base64,TEST" },
        )

    private val aiFavoritesText = """
        美团 我的收藏
        甜品商家A
        4.8分 月售1200
        半糖烘焙
    """.trimIndent()

    @Test
    fun autoSupportedOnline_favoritesDirectUploadSkipsOcr() = runTest {
        val l2 = FakeL2ParserClient(Result.success(aiFavoritesText))
        val subject = visionService(visionEnv(VisionMode.AUTO), l2)

        val analysis = subject.analyze(listOf("uri-fav-1")).getOrThrow()

        assertThat(ocrEngine.requestedUris).isEmpty()
        assertThat(l2.callCount).isEqualTo(1)
        assertThat(analysis.candidates.map { it.name }).containsAtLeast("甜品商家A", "半糖烘焙")
        assertThat(analysis.fallbackHint).isNull()
    }

    @Test
    fun autoOffline_favoritesFallsBackToOcrWithoutAiCall() = runTest {
        ocrEngine.texts["uri-fav-2"] = aiFavoritesText
        val l2 = FakeL2ParserClient(Result.success(aiFavoritesText))
        val subject = visionService(visionEnv(VisionMode.AUTO, online = false), l2)

        val analysis = subject.analyze(listOf("uri-fav-2")).getOrThrow()

        assertThat(l2.callCount).isEqualTo(0)
        assertThat(ocrEngine.requestedUris).containsExactly("uri-fav-2")
        assertThat(analysis.candidates).isNotEmpty()
    }

    @Test
    fun autoAiFailure_favoritesFallsBackToOcrWithVisibleHint() = runTest {
        ocrEngine.texts["uri-fav-3"] = aiFavoritesText
        val l2 = FakeL2ParserClient(Result.failure(java.net.SocketTimeoutException("read timed out")))
        val subject = visionService(visionEnv(VisionMode.AUTO), l2)

        val analysis = subject.analyze(listOf("uri-fav-3")).getOrThrow()

        assertThat(l2.callCount).isEqualTo(1)
        assertThat(ocrEngine.requestedUris).containsExactly("uri-fav-3")
        assertThat(analysis.candidates).isNotEmpty()
        assertThat(analysis.fallbackHint).isEqualTo("AI 不可用，已回退离线识别")
    }

    @Test
    fun aiOnlyNotConfigured_favoritesDisablesEntryWithoutOcr() = runTest {
        val l2 = FakeL2ParserClient(Result.success(aiFavoritesText))
        val subject = visionService(visionEnv(VisionMode.AI_ONLY, configured = false), l2)

        val result = subject.analyze(listOf("uri-fav-4"))

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(VisionEntryDisabledException::class.java)
        assertThat(ocrEngine.requestedUris).isEmpty()
        assertThat(l2.callCount).isEqualTo(0)
    }
}
