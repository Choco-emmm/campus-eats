package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionSupport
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
class MealCaptureServiceTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var ocr: FakeOcrEngine
    private lateinit var service: MealCaptureService

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock()
        merchants = MerchantRepository(database, clock)
        ocr = FakeOcrEngine()
        service = MealCaptureService(ocr, merchants, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun merchant(name: String, aliases: List<String> = emptyList()) =
        merchants.createMerchant(
            MerchantDraft(
                name = name,
                aliases = aliases,
                supplyMode = SupplyMode.DELIVERY,
                stance = MerchantStance.TO_EXPLORE,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        label = "美团店",
                        rawTarget = "https://dpurl.cn/$name",
                        isPreferred = true,
                    )
                ),
            )
        )

    @Test
    fun analyze_matchesMerchantByAliasAndBuildsDraft() = runTest {
        val merchant = merchant("甜品商家A", aliases = listOf("甜品商家A(分店A)"))
        ocr.text = """
            订单已送达
            闪购 甜品商家A(分店A)(分店A) >
            总优惠 ¥2.5
            实付 ¥8.5
            招牌菜A
        """.trimIndent()

        val result = service.analyze("content://shot/1").getOrThrow()

        assertThat(ocr.requestedUris).containsExactly("content://shot/1")
        assertThat(result.needsSelection).isFalse()
        val candidate = result.selectable.single()
        assertThat(candidate.matchedMerchant?.merchant?.id).isEqualTo(merchant.merchant.id)

        val draft = service.toDraft(candidate.order, merchant.merchant.id)
        assertThat(draft.merchantId).isEqualTo(merchant.merchant.id)
        assertThat(draft.paidPriceCents).isEqualTo(850)
        assertThat(draft.itemNames).contains("招牌菜A")
        assertThat(draft.couponNote).contains("总优惠")
        assertThat(draft.eatenAtEpochMillis).isEqualTo(clock.nowEpochMillis())
    }

    @Test
    fun analyze_multiOrderScreenshotNeedsSelectionAndFlagsUnmatched() = runTest {
        merchant("甜品商家A")
        ocr.text = """
            全部订单
            甜品商家A >
            已完成
            招牌菜A
            ¥12.8
            陌生商家C >
            已完成
            招牌菜B
            ¥9.9
        """.trimIndent()

        val result = service.analyze("content://shot/2").getOrThrow()

        assertThat(result.needsSelection).isTrue()
        assertThat(result.selectable).hasSize(2)
        assertThat(result.needsMerchantBinding).isFalse()
        assertThat(result.selectable[0].matchedMerchant).isNotNull()
        assertThat(result.selectable[1].matchedMerchant).isNull()
    }

    @Test
    fun analyze_propagatesOcrFailure() = runTest {
        ocr.failWith = IllegalStateException("OCR 崩了")

        val result = service.analyze("content://shot/3")

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()?.message).isEqualTo("OCR 崩了")
    }

    @Test
    fun rememberAlias_addsOnceAndSkipsDuplicates() = runTest {
        val merchant = merchant("甜品商家A")

        service.rememberAlias(merchant.merchant.id, "甜品商家A(分店A)")
        service.rememberAlias(merchant.merchant.id, "甜品商家A(分店A)")
        service.rememberAlias(merchant.merchant.id, "甜品商家A")

        val reloaded = merchants.observeMerchant(merchant.merchant.id).first()
        assertThat(reloaded?.merchant?.aliases).containsExactly("甜品商家A(分店A)")
    }

    @Test
    fun toDraft_carriesSourceScreenshotUriForLaterAttachedPreview() = runTest {
        val merchant = merchant("甜品商家A")
        ocr.text = """
            订单已送达
            甜品商家A >
            招牌菜A
            ¥8.5
        """.trimIndent()
        val order = service.analyze("content://shot/1").getOrThrow().selectable.single().order

        val draft = service.toDraft(order, merchant.merchant.id, sourcePhotoUri = "content://shot/1")

        assertThat(draft.sourcePhotoUri).isEqualTo("content://shot/1")
        assertThat(draft.photoPaths).isEmpty()
    }

    @Test
    fun matchMerchant_prefersExactThenBaseName() = runTest {
        val withBranch = merchant("商家X(分店A)")
        val all = merchants.observeMerchants().first()

        assertThat(service.matchMerchant("商家X(分店A)(分店A)", all)?.merchant?.id)
            .isEqualTo(withBranch.merchant.id)
        assertThat(service.matchMerchant("商家X", all)?.merchant?.id).isEqualTo(withBranch.merchant.id)
        assertThat(service.matchMerchant("陌生商家D", all)).isNull()
    }

    // ---------- 三档识图策略 ----------

    private fun visionEnv(
        mode: VisionMode,
        configured: Boolean = true,
        support: VisionSupport = VisionSupport.SUPPORTED,
        online: Boolean = true,
    ) = VisionEnvironment(mode, configured, support, online)

    private fun visionService(env: VisionEnvironment, l2: FakeL2ParserClient, ocr: FakeOcrEngine = this.ocr) =
        MealCaptureService(
            ocrEngine = ocr,
            merchants = merchants,
            clock = clock,
            resolveVision = { env },
            l2Client = l2,
            imageDataUrlProvider = { "data:image/jpeg;base64,TEST" },
        )

    private val aiBillText = """
        甜品商家A
        总优惠 ¥2.5
        实付 ¥8.5
        招牌菜A
    """.trimIndent()

    @Test
    fun autoSupportedOnline_directUploadSkipsOcr() = runTest {
        merchant("甜品商家A")
        val l2 = FakeL2ParserClient(Result.success(aiBillText))
        val subject = visionService(visionEnv(VisionMode.AUTO), l2)

        val result = subject.analyze("content://shot/vision").getOrThrow()

        assertThat(ocr.requestedUris).isEmpty()
        assertThat(l2.callCount).isEqualTo(1)
        assertThat(result.selectable).isNotEmpty()
        assertThat(result.fallbackHint).isNull()
    }

    @Test
    fun autoOffline_fallsBackToOcrWithoutAiCall() = runTest {
        merchant("甜品商家A")
        ocr.text = aiBillText
        val l2 = FakeL2ParserClient(Result.success(aiBillText))
        val subject = visionService(visionEnv(VisionMode.AUTO, online = false), l2)

        val result = subject.analyze("content://shot/offline").getOrThrow()

        assertThat(l2.callCount).isEqualTo(0)
        assertThat(ocr.requestedUris).containsExactly("content://shot/offline")
        assertThat(result.selectable).isNotEmpty()
    }

    @Test
    fun autoAiFailure_fallsBackToOcrWithVisibleHint() = runTest {
        merchant("甜品商家A")
        ocr.text = aiBillText
        val l2 = FakeL2ParserClient(Result.failure(java.net.SocketTimeoutException("read timed out")))
        val subject = visionService(visionEnv(VisionMode.AUTO), l2)

        val result = subject.analyze("content://shot/fallback").getOrThrow()

        assertThat(l2.callCount).isEqualTo(1)
        assertThat(ocr.requestedUris).containsExactly("content://shot/fallback")
        assertThat(result.selectable).isNotEmpty()
        assertThat(result.fallbackHint).isEqualTo("AI 不可用，已回退离线识别")
    }

    @Test
    fun aiOnlyNotConfigured_disablesEntryWithoutOcr() = runTest {
        val l2 = FakeL2ParserClient(Result.success(aiBillText))
        val subject = visionService(
            visionEnv(VisionMode.AI_ONLY, configured = false),
            l2,
        )

        val result = subject.analyze("content://shot/disabled")

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(VisionEntryDisabledException::class.java)
        assertThat(ocr.requestedUris).isEmpty()
        assertThat(l2.callCount).isEqualTo(0)
    }
}
