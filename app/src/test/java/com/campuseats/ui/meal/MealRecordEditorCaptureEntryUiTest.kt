package com.campuseats.ui.meal

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.capture.MealCaptureService
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledReason
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeOcrEngine
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MealRecordEditorCaptureEntryUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val clock = FakeClock()

    private lateinit var db: com.campuseats.storage.db.CampusEatsDatabase
    private lateinit var merchants: MerchantRepository
    private lateinit var ocr: FakeOcrEngine
    private lateinit var service: MealCaptureService

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = TestFixtures.newInMemoryDb(context)
        merchants = MerchantRepository(db, clock)
        ocr = FakeOcrEngine()
        service = MealCaptureService(ocr, merchants, clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedMerchant(name: String, aliases: List<String> = emptyList()): MerchantProfile {
        val created = merchants.createMerchant(
            MerchantDraft(
                name = name,
                aliases = aliases,
                supplyMode = SupplyMode.DELIVERY,
                stance = MerchantStance.TO_EXPLORE,
                channels = emptyList(),
            )
        )
        return TestFixtures.merchantProfile(
            id = created.merchant.id,
            name = name,
            aliases = aliases,
        )
    }

    private fun mount(
        service: MealCaptureService?,
        visionDecision: VisionDecision? = null,
        initialCaptureUri: String? = null,
        availableMerchants: List<MerchantProfile> = emptyList(),
        prefill: MealRecordDraft? = null,
        onOpenSettings: () -> Unit = {},
        onSave: (MealRecordDraft) -> Unit = {},
    ) {
        composeRule.setContent {
            MealRecordEditorScreen(
                merchant = null,
                existing = null,
                nowEpochMillis = TestFixtures.DEFAULT_NOW_EPOCH_MILLIS,
                zoneId = zone,
                availableMerchants = availableMerchants,
                prefill = prefill,
                mealCaptureService = service,
                visionDecision = visionDecision,
                initialCaptureUri = initialCaptureUri,
                onBack = {},
                onSave = onSave,
                onOpenByokSettings = onOpenSettings,
            )
        }
    }

    @Test
    fun captureEntry_isVisible_whenServiceWired() = runTest {
        mount(service)

        composeRule.onNodeWithTag("meal_capture_entry").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun captureEntry_disabledShowsHintAndSettingsGuide_doesNotHide() = runTest {
        var opened = false
        mount(
            service,
            visionDecision = VisionDecision.EntryDisabled(VisionEntryDisabledReason.NOT_CONFIGURED),
            onOpenSettings = { opened = true },
        )

        // 禁用档按钮仍在，但置灰；同时给出「去配置」引导，而不是静默隐藏入口。
        composeRule.onNodeWithTag("meal_capture_entry").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("meal_capture_entry").assertIsNotEnabled()
        composeRule.onNodeWithTag("meal_capture_open_settings").performScrollTo().assertIsDisplayed().performClick()
        assertThat(opened).isTrue()
    }

    @Test
    fun capturedOrder_fillsBlankDraftFields() = runTest {
        val profile = seedMerchant("甜品商家A", aliases = listOf("甜品商家A(分店A)"))
        ocr.text = """
            订单已送达
            闪购 甜品商家A(分店A)(分店A) >
            总优惠 ¥2.5
            实付 ¥8.5
            招牌菜A
        """.trimIndent()

        var saved: MealRecordDraft? = null
        mount(
            service,
            initialCaptureUri = "content://shot/1",
            availableMerchants = listOf(profile),
            onSave = { saved = it },
        )

        composeRule.onNodeWithTag("capture_use_matched").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()
        val draft = requireNotNull(saved)
        assertThat(draft.merchantId).isEqualTo(profile.merchant.id)
        assertThat(draft.paidPriceCents).isEqualTo(850)
        assertThat(draft.itemNames).containsExactly("招牌菜A")
        assertThat(draft.couponNote).contains("总优惠")
    }

    @Test
    fun capturedOrder_preservesManualFields() = runTest {
        val profile = seedMerchant("甜品商家A", aliases = listOf("甜品商家A(分店A)"))
        ocr.text = """
            订单已送达
            闪购 甜品商家A(分店A)(分店A) >
            总优惠 ¥2.5
            实付 ¥8.5
            招牌菜A
        """.trimIndent()
        val prefill = MealRecordDraft(
            paidPriceCents = 2000,
            reviewNote = "我的备注",
            itemNames = listOf("手填可乐"),
        )

        var saved: MealRecordDraft? = null
        mount(
            service,
            initialCaptureUri = "content://shot/1",
            availableMerchants = listOf(profile),
            prefill = prefill,
            onSave = { saved = it },
        )

        composeRule.onNodeWithTag("capture_use_matched").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()
        val draft = requireNotNull(saved)
        // 人工已填的价格 / 短评不被识别结果覆盖；识别品名并入已有标签。
        assertThat(draft.paidPriceCents).isEqualTo(2000)
        assertThat(draft.reviewNote).isEqualTo("我的备注")
        assertThat(draft.itemNames).containsExactly("手填可乐", "招牌菜A")
    }

    @Test
    fun cancelCapture_leavesDraftUntouched() = runTest {
        ocr.text = """
            订单已送达
            闪购 甜品商家A(分店A)(分店A) >
            实付 ¥8.5
            招牌菜A
        """.trimIndent()
        val prefill = MealRecordDraft(
            paidPriceCents = 2000,
            reviewNote = "我的备注",
            itemNames = listOf("手填可乐"),
        )

        var saved: MealRecordDraft? = null
        mount(
            service,
            initialCaptureUri = "content://shot/1",
            prefill = prefill,
            onSave = { saved = it },
        )

        // 识别页返回即取消：草稿保持原样，识别品名不并入。
        composeRule.onNodeWithTag("capture_back").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()
        val draft = requireNotNull(saved)
        assertThat(draft.paidPriceCents).isEqualTo(2000)
        assertThat(draft.reviewNote).isEqualTo("我的备注")
        assertThat(draft.itemNames).containsExactly("手填可乐")
    }
}
