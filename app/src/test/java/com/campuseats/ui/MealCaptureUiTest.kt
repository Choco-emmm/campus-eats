package com.campuseats.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.campuseats.capture.MealCaptureCandidate
import com.campuseats.capture.MealCaptureResult
import com.campuseats.capture.ParsedBillOrder
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.capture.EatQuickCaptureBar
import com.campuseats.ui.capture.MealCaptureScreen
import com.campuseats.ui.capture.MealCaptureUiState
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MealCaptureUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val now = 1_760_000_000_000L

    private fun profile(id: String, name: String): MerchantProfile = MerchantProfile(
        merchant = Merchant(
            id = id,
            name = name,
            aliases = emptyList(),
            supplyMode = SupplyMode.DELIVERY,
            stance = MerchantStance.TO_EXPLORE,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        ),
        channels = listOf(
            ChannelEntry(
                id = "c-$id",
                merchantId = id,
                platform = ChannelPlatform.MEITUAN,
                label = "美团店",
                rawTarget = "https://dpurl.cn/$id",
                isPreferred = true,
                createdAtEpochMillis = now,
            )
        ),
        groups = emptyList(),
    )

    private fun order(
        merchantName: String,
        paidCents: Long? = 1280,
        items: List<String> = listOf("招牌菜A"),
        cancelled: Boolean = false,
        nonFood: Boolean = false,
    ) = ParsedBillOrder(
        merchantName = merchantName,
        paidPriceCents = paidCents,
        couponNote = "总优惠2.5",
        itemNames = items,
        cancelled = cancelled,
        nonFood = nonFood,
    )

    private fun render(
        state: MealCaptureUiState,
        merchants: List<MerchantProfile> = emptyList(),
        onRetry: () -> Unit = {},
        onUse: (ParsedBillOrder, String, Boolean) -> Unit = { _, _, _ -> },
        onCreate: (ParsedBillOrder, String, Boolean) -> Unit = { _, _, _ -> },
    ) {
        composeRule.setContent {
            MealCaptureScreen(
                state = state,
                merchants = merchants,
                onBack = {},
                onRetry = onRetry,
                onUseOrder = onUse,
                onCreateMerchant = onCreate,
            )
        }
    }

    @Test
    fun loadingAndFailureStatesOfferRetry() {
        var retried = 0
        render(MealCaptureUiState.Failed("OCR 崩了"), onRetry = { retried += 1 })

        composeRule.onNodeWithText("识别失败").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_error").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_retry").performScrollTo().performClick()
        assertThat(retried).isEqualTo(1)
    }

    @Test
    fun singleMatchedOrder_requiresExplicitTapAndDefaultsRememberAlias() {
        val merchant = profile("m-a", "甜品商家A")
        var used: Triple<ParsedBillOrder, String, Boolean>? = null
        val result = MealCaptureResult(
            rawText = "raw",
            candidates = listOf(
                MealCaptureCandidate(
                    order = order("甜品商家A(分店A)"),
                    matchedMerchant = merchant,
                )
            ),
            warnings = emptyList(),
        )

        render(MealCaptureUiState.Ready(result), merchants = listOf(merchant), onUse = { o, id, remember ->
            used = Triple(o, id, remember)
        })

        composeRule.onNodeWithText("匹配到已有商家「甜品商家A」").assertIsDisplayed()
        composeRule.onNodeWithText("记住「甜品商家A(分店A)」为别名").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("capture_use_matched").performScrollTo().performClick()

        assertThat(used?.second).isEqualTo("m-a")
        assertThat(used?.third).isTrue()
        assertThat(used?.first?.paidPriceCents).isEqualTo(1280)
    }

    @Test
    fun multiOrderScreenshot_doesNotBlindlyPickFirstOrder() {
        val merchant = profile("m-a", "甜品商家A")
        var used: Pair<ParsedBillOrder, String>? = null
        val result = MealCaptureResult(
            rawText = "raw",
            candidates = listOf(
                MealCaptureCandidate(order("甜品商家A"), matchedMerchant = merchant),
                MealCaptureCandidate(order("陌生商家C", paidCents = 990), matchedMerchant = null),
            ),
            warnings = emptyList(),
        )

        render(MealCaptureUiState.Ready(result), merchants = listOf(merchant), onUse = { o, id, _ ->
            used = o to id
        })

        composeRule.onNodeWithText("识别到 2 张有效订单，选一张").assertIsDisplayed()
        // 没选之前不许直接记
        composeRule.onNodeWithText("先选一张订单，再决定记到哪家商家。").performScrollTo().assertIsDisplayed()
        assertThat(used).isNull()

        // 选第二张（未匹配商家）→ 出现绑定与新建入口
        composeRule.onNodeWithTag("capture_order_1").performScrollTo().performClick()
        composeRule.onNodeWithTag("capture_bind_m-a").performScrollTo().performClick()
        assertThat(used?.first?.merchantName).isEqualTo("陌生商家C")
        assertThat(used?.second).isEqualTo("m-a")
    }

    @Test
    fun unmatchedOrder_createsMerchantWithEditedName() {
        var created: Triple<ParsedBillOrder, String, Boolean>? = null
        val result = MealCaptureResult(
            rawText = "raw",
            candidates = listOf(
                MealCaptureCandidate(order("陌生商家C"), matchedMerchant = null),
            ),
            warnings = listOf("有订单没识别到金额，请在表单里补全"),
        )

        render(MealCaptureUiState.Ready(result), onCreate = { o, name, remember ->
            created = Triple(o, name, remember)
        })

        composeRule.onNodeWithText("· 有订单没识别到金额，请在表单里补全").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_new_name").performTextClearance()
        composeRule.onNodeWithTag("capture_new_name").performTextInput("商家Z")
        composeRule.onNodeWithTag("capture_create_merchant").performScrollTo().performClick()

        assertThat(created?.second).isEqualTo("商家Z")
        assertThat(created?.third).isTrue()
    }

    @Test
    fun screenshotWithoutSelectableOrders_showsExplanation() {
        val result = MealCaptureResult(
            rawText = "raw",
            candidates = listOf(
                MealCaptureCandidate(order("商家Y", cancelled = true), matchedMerchant = null),
                MealCaptureCandidate(order("商家X", nonFood = true), matchedMerchant = null),
            ),
            warnings = listOf("这张截屏里没有可用的餐饮订单"),
        )

        render(MealCaptureUiState.Ready(result))

        composeRule.onNodeWithTag("capture_no_orders").assertIsDisplayed()
    }

    @Test
    fun quickCaptureBar_firesPickerCallback() {
        var picked = 0
        composeRule.setContent {
            Column {
                EatQuickCaptureBar(onPickImage = { picked += 1 })
            }
        }

        composeRule.onNodeWithText("截屏记一餐").assertIsDisplayed()
        composeRule.onNodeWithTag("eat_quick_capture_pick").performClick()
        assertThat(picked).isEqualTo(1)
    }
}
