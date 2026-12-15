package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionSupport
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TimeSource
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyActiveImportServiceTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leadRepository: CaptureLeadRepository
    private lateinit var ocrEngine: FakeOcrEngine
    private val recordedActiveImports = mutableListOf<String>()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        groupBuys = GroupBuyRepository(database, clock)
        leadRepository = CaptureLeadRepository(database, clock, groupBuys)
        ocrEngine = FakeOcrEngine()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun visionEnv(
        mode: VisionMode,
        configured: Boolean = true,
        support: VisionSupport = VisionSupport.SUPPORTED,
        online: Boolean = true,
    ) = VisionEnvironment(mode, configured, support, online)

    private fun service(
        env: VisionEnvironment,
        l2: FakeL2ParserClient,
        ocr: FakeOcrEngine = ocrEngine,
    ) = GroupBuyActiveImportService(
        ocrEngine = ocr,
        merchants = merchants,
        groupBuys = groupBuys,
        clock = clock,
        resolveVision = { env },
        l2Client = l2,
        imageDataUrlProvider = { "data:image/jpeg;base64,TEST" },
        activeImportRecorder = { recordedActiveImports += it },
    )

    private suspend fun seedMerchant(
        name: String,
        aliases: List<String> = emptyList(),
        supplyMode: SupplyMode = SupplyMode.ONLINE_BAKERY,
    ) = merchants.createMerchant(
        MerchantDraft(
            name = name,
            aliases = aliases,
            supplyMode = supplyMode,
            stance = MerchantStance.TO_EXPLORE,
            channels = listOf(
                ChannelEntryDraft(
                    platform = com.campuseats.storage.ChannelPlatform.WECHAT_GROUP,
                    label = "群接龙",
                    rawTarget = "campus-eats://group/$name",
                    isPreferred = true,
                ),
            ),
        ),
    )

    private val aiJson = """
        {
          "merchantName": "酷奇KUQI",
          "supplyMode": "ONLINE_BAKERY",
          "cutoffAt": "2025-12-14 20:00",
          "items": ["栗子泥奶酪球"],
          "summary": "栗子泥奶酪球 特价 9.9",
          "priceYuan": "9.9"
        }
    """.trimIndent()

    // 验收 3：仅 AI 档视觉能力未知时仍直传图片，不静默回退本地规则。
    @Test
    fun aiOnlyUnknown_analyzeImageAndTextBothDirectUploadWithoutOcr() = runTest {
        val l2 = FakeL2ParserClient(Result.success(aiJson))
        val subject = service(visionEnv(VisionMode.AI_ONLY, support = VisionSupport.UNKNOWN), l2)

        val imageOutcome = subject.analyzeImage("/images/group.jpg").getOrThrow()
        val textOutcome = subject.analyzeText("老板发的团购文案").getOrThrow()

        assertThat(l2.callCount).isEqualTo(2)
        assertThat(ocrEngine.requestedUris).isEmpty()
        assertThat(imageOutcome.origin.label).isEqualTo("AI 解析")
        assertThat(textOutcome.origin.label).isEqualTo("AI 解析")
    }

    // 验收 4：熟店命中 → 直接落活动，时间来源为 AI 识别，不新增捕获线索。
    @Test
    fun familiarMerchant_aiOutcomeLandsActivityWithAiTimeSourceAndNoLead() = runTest {
        val seeded = seedMerchant("酷奇KUQI")
        val l2 = FakeL2ParserClient(Result.success(aiJson))
        val subject = service(visionEnv(VisionMode.AUTO), l2)

        val outcome = subject.analyzeImage("/images/group.jpg").getOrThrow()

        assertThat(outcome).isInstanceOf(GroupBuyActiveOutcome.ActivityLanded::class.java)
        val landed = outcome as GroupBuyActiveOutcome.ActivityLanded
        assertThat(landed.activity.merchantId).isEqualTo(seeded.merchant.id)
        assertThat(landed.activity.timeSource).isEqualTo(TimeSource.AI)
        assertThat(recordedActiveImports).containsExactly(landed.activity.id)
        assertThat(landed.origin.label).isEqualTo("AI 解析")
        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(leadRepository.observePendingLeads().first()).isEmpty()
    }

    // 验收 5：未收录商家 → 预填确认卡；一键建店并落活动，捕获线索不新增。
    @Test
    fun unmatchedMerchant_pendingConfirmCreatesMerchantAndActivityWithoutLead() = runTest {
        val l2 = FakeL2ParserClient(Result.success(aiJson))
        val subject = service(visionEnv(VisionMode.AUTO), l2)

        val outcome = subject.analyzeText("老板发的团购文案").getOrThrow()

        assertThat(outcome).isInstanceOf(GroupBuyActiveOutcome.NewMerchantPending::class.java)
        val pending = outcome as GroupBuyActiveOutcome.NewMerchantPending
        assertThat(pending.draft.merchantName).isEqualTo("酷奇KUQI")
        assertThat(pending.draft.supplyMode).isEqualTo(SupplyMode.ONLINE_BAKERY)
        assertThat(pending.draft.cutoffAtEpochMillis).isNotNull()

        val activity = subject.confirmPending(pending, existingMerchantId = null)

        val allMerchants = merchants.observeMerchants().first()
        assertThat(allMerchants).hasSize(1)
        assertThat(allMerchants.single().merchant.name).isEqualTo("酷奇KUQI")
        assertThat(activity.merchantId).isEqualTo(allMerchants.single().merchant.id)
        assertThat(activity.timeSource).isEqualTo(TimeSource.AI)
        assertThat(leadRepository.observeAllLeads().first()).isEmpty()
    }

    // 验收 6：三档设置在识图与文本导入两条入口行为一致。
    @Test
    fun threeTier_behavesIdenticallyAcrossImageAndTextEntries() = runTest {
        // 仅本地：两条入口都不发起 AI 请求，只走本地规则。
        val offlineL2 = FakeL2ParserClient(Result.success(aiJson))
        val offlineSubject = service(visionEnv(VisionMode.OFFLINE_ONLY), offlineL2)
        val offlineImage = offlineSubject.analyzeImage("/images/group.jpg").getOrThrow()
        val offlineText = offlineSubject.analyzeText("团购文案").getOrThrow()
        assertThat(offlineL2.callCount).isEqualTo(0)
        assertThat(offlineImage.origin.label).isEqualTo("本地规则")
        assertThat(offlineText.origin.label).isEqualTo("本地规则")

        // 自动 + 联网 + 支持：两条入口都直传 AI。
        val autoL2 = FakeL2ParserClient(Result.success(aiJson))
        val autoSubject = service(visionEnv(VisionMode.AUTO), autoL2)
        val autoImage = autoSubject.analyzeImage("/images/group.jpg").getOrThrow()
        val autoText = autoSubject.analyzeText("团购文案").getOrThrow()
        assertThat(autoL2.callCount).isEqualTo(2)
        assertThat(autoImage.origin.label).isEqualTo("AI 解析")
        assertThat(autoText.origin.label).isEqualTo("AI 解析")

        // 仅 AI：两条入口都直传 AI。
        val aiL2 = FakeL2ParserClient(Result.success(aiJson))
        val aiSubject = service(visionEnv(VisionMode.AI_ONLY), aiL2)
        val aiImage = aiSubject.analyzeImage("/images/group.jpg").getOrThrow()
        val aiText = aiSubject.analyzeText("团购文案").getOrThrow()
        assertThat(aiL2.callCount).isEqualTo(2)
        assertThat(aiImage.origin.label).isEqualTo("AI 解析")
        assertThat(aiText.origin.label).isEqualTo("AI 解析")
    }

    // 验收 2：自动档 AI 失败回退本地规则，结果卡片标注降级原因，不允许静默降级。
    @Test
    fun autoAiFailure_fallsBackToLocalRuleWithDegradationReason() = runTest {
        val l2 = FakeL2ParserClient(Result.failure(IllegalStateException("read timed out")))
        val subject = service(visionEnv(VisionMode.AUTO), l2)

        val outcome = subject.analyzeText("甜品商家A：明天 12:00 开团下单").getOrThrow()

        assertThat(outcome).isInstanceOf(GroupBuyActiveOutcome.LocalRule::class.java)
        val local = outcome as GroupBuyActiveOutcome.LocalRule
        assertThat(local.origin.kind).isEqualTo(ParseOriginKind.LOCAL_RULE)
        assertThat(local.origin.label).isEqualTo(
            "本地规则（降级原因：AI 不可用，已回退本地规则识别）",
        )
        assertThat(local.origin.degradedReason).isEqualTo(GroupBuyActiveImportService.AI_FALLBACK_REASON)
    }

    @Test
    fun aiOnlyNotConfigured_disablesEntryWithoutOcrOrAi() = runTest {
        val l2 = FakeL2ParserClient(Result.success(aiJson))
        val subject = service(visionEnv(VisionMode.AI_ONLY, configured = false), l2)

        val image = subject.analyzeImage("/images/group.jpg")
        val text = subject.analyzeText("团购文案")

        assertThat(image.isFailure).isTrue()
        assertThat(text.isFailure).isTrue()
        assertThat(image.exceptionOrNull()).isInstanceOf(VisionEntryDisabledException::class.java)
        assertThat(ocrEngine.requestedUris).isEmpty()
        assertThat(l2.callCount).isEqualTo(0)
    }
}
