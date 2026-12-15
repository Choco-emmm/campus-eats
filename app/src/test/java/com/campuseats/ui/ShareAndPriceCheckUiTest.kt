package com.campuseats.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.campuseats.capture.SharedChannelCandidate
import com.campuseats.capture.ShareTextParser
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.PriceCheckPlan
import com.campuseats.storage.PriceCheckPlanDraft
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.waitForText
import com.campuseats.ui.pricecheck.PriceCheckPlanEditorScreen
import com.campuseats.ui.pricecheck.PriceCheckSection
import com.campuseats.ui.share.ShareImportScreen
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShareAndPriceCheckUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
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

    private fun plan(
        id: String,
        name: String = "午饭前比价",
        minuteOfDay: Int = 11 * 60,
        enabled: Boolean = true,
        couponUrl: String? = null,
    ) = PriceCheckPlan(
        id = id,
        name = name,
        triggerMinuteOfDay = minuteOfDay,
        repeatDays = emptySet(),
        groupId = null,
        merchantIds = emptyList(),
        silentWhenLogged = true,
        enabled = enabled,
        couponUrl = couponUrl,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    @Test
    fun shareImport_attachesToPickedMerchant() {
        val shared = "甜品商家A\nhttps://dpurl.cn/AbCdEf 复制打开美团"
        val candidates = ShareTextParser.parse(shared)
        val merchant = profile("m-a", "甜品商家A")
        var attached: Pair<SharedChannelCandidate, String>? = null
        var created: Pair<SharedChannelCandidate, String>? = null

        composeRule.setContent {
            ShareImportScreen(
                sharedText = shared,
                candidates = candidates,
                merchants = listOf(merchant),
                onBack = {},
                onAttachToMerchant = { candidate, id -> attached = candidate to id },
                onCreateMerchant = { candidate, name -> created = candidate to name },
            )
        }

        val key = "https://dpurl.cn/AbCdEf".hashCode()
        composeRule.onNodeWithText("美团").assertIsDisplayed()
        composeRule.onNodeWithText("https://dpurl.cn/AbCdEf").assertIsDisplayed()
        composeRule.onNodeWithTag("share_list").performScrollToNode(hasTestTag("share_attach_${key}_m-a"))
        composeRule.onNodeWithTag("share_attach_${key}_m-a").performClick()

        assertThat(attached?.first?.platform).isEqualTo(ChannelPlatform.MEITUAN)
        assertThat(attached?.second).isEqualTo("m-a")
        assertThat(created).isNull()
    }

    @Test
    fun shareImport_createsMerchantFromEditedName() {
        val shared = "商家X 淘宝闪购 https://m.tb.cn/h.abc123"
        val candidates = ShareTextParser.parse(shared)
        var created: Pair<SharedChannelCandidate, String>? = null

        composeRule.setContent {
            ShareImportScreen(
                sharedText = shared,
                candidates = candidates,
                merchants = emptyList(),
                onBack = {},
                onAttachToMerchant = { _, _ -> },
                onCreateMerchant = { candidate, name -> created = candidate to name },
            )
        }

        val key = shared.hashCode()
        composeRule.onNodeWithTag("share_list").performScrollToNode(hasTestTag("share_new_name_$key"))
        composeRule.onNodeWithTag("share_new_name_$key").performTextClearance()
        composeRule.onNodeWithTag("share_new_name_$key").performTextInput("商家Z")
        composeRule.onNodeWithTag("share_create_$key").performClick()

        assertThat(created?.first?.platform).isEqualTo(ChannelPlatform.TAOBAO_SHANGOU)
        assertThat(created?.first?.rawTarget).isEqualTo(shared)
        assertThat(created?.second).isEqualTo("商家Z")
    }

    @Test
    fun shareImport_labelsWechatMiniProgramTokenAndCreatesMerchant() {
        val shared = "面包店C\n#小程序://面包店/demoC 复制后打开微信"
        val candidates = ShareTextParser.parse(shared)
        var created: Pair<SharedChannelCandidate, String>? = null

        composeRule.setContent {
            ShareImportScreen(
                sharedText = shared,
                candidates = candidates,
                merchants = emptyList(),
                onBack = {},
                onAttachToMerchant = { _, _ -> },
                onCreateMerchant = { candidate, name -> created = candidate to name },
            )
        }

        composeRule.onNodeWithText("小程序").assertIsDisplayed()
        composeRule.onNodeWithText("#小程序://面包店/demoC").assertIsDisplayed()
        val key = "#小程序://面包店/demoC".hashCode()
        composeRule.onNodeWithTag("share_list").performScrollToNode(hasTestTag("share_create_$key"))
        composeRule.onNodeWithTag("share_create_$key").performClick()

        assertThat(created?.first?.platform).isEqualTo(ChannelPlatform.MINI_PROGRAM)
        assertThat(created?.second).isEqualTo("面包店C")
    }

    @Test
    fun shareImport_withoutCandidatesKeepsRawTextVisible() {
        val shared = "今天中午吃什么？大家投票一下"

        composeRule.setContent {
            ShareImportScreen(
                sharedText = shared,
                candidates = ShareTextParser.parse(shared),
                merchants = emptyList(),
                onBack = {},
                onAttachToMerchant = { _, _ -> },
                onCreateMerchant = { _, _ -> },
            )
        }

        composeRule.onNodeWithText("没有识别到可导入的渠道入口").assertIsDisplayed()
        composeRule.onNodeWithTag("share_raw_text").assertIsDisplayed()
    }

    @Test
    fun priceCheckSection_showsTodaysEnabledPlanAndFiresCallbacks() {
        // 当前时刻是 16:53，用今天稍晚的计划才落在「今日」里
        val enabled = plan("p-1", name = "晚饭前比价", minuteOfDay = 18 * 60, couponUrl = "https://example.com/coupon")
        val disabled = plan("p-2", name = "夜宵比价", minuteOfDay = 21 * 60, enabled = false)
        var launched: PriceCheckPlan? = null
        var coupon: PriceCheckPlan? = null

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                PriceCheckSection(
                    plans = listOf(enabled, disabled),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onLaunchPlan = { launched = it },
                    onOpenCoupon = { coupon = it },
                )
            }
        }

        composeRule.onNodeWithTag("price_check_section").assertIsDisplayed()
        composeRule.onNodeWithText("晚饭前比价").assertIsDisplayed()
        // 停用的计划不进首页精简卡
        composeRule.onNodeWithText("夜宵比价").assertDoesNotExist()
        composeRule.onNodeWithTag("price_check_launch_p-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("price_check_coupon_p-1").performScrollTo().performClick()

        assertThat(launched?.id).isEqualTo("p-1")
        assertThat(coupon?.id).isEqualTo("p-1")
    }

    @Test
    fun priceCheckSection_hidesWhenNoEnabledPlanPendingToday() {
        var launched = false
        var couponOpened = false
        // 触发时刻已过：下一次排到明天，今天不展示
        val alreadyPassed = plan("p-3", name = "早午饭比价", minuteOfDay = 8 * 60)

        composeRule.setContent {
            Column {
                PriceCheckSection(
                    plans = listOf(alreadyPassed),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onLaunchPlan = { launched = true },
                    onOpenCoupon = { couponOpened = true },
                )
            }
        }

        composeRule.onNodeWithTag("price_check_section").assertDoesNotExist()
        assertThat(launched).isFalse()
        assertThat(couponOpened).isFalse()
    }

    @Test
    fun priceCheckSection_emptyPlanListRendersNoCard() {
        composeRule.setContent {
            Column {
                PriceCheckSection(
                    plans = emptyList(),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onLaunchPlan = {},
                    onOpenCoupon = {},
                )
            }
        }

        composeRule.onNodeWithTag("price_check_section").assertDoesNotExist()
    }

    @Test
    fun planEditor_savesParsedTimeDaysScopeAndSwitches() {
        val merchant = profile("m-a", "甜品商家A")
        var saved: PriceCheckPlanDraft? = null

        composeRule.setContent {
            PriceCheckPlanEditorScreen(
                plan = null,
                groups = emptyList(),
                merchants = listOf(merchant),
                onBack = {},
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("plan_name").performTextInput("午饭前比价")
        composeRule.onNodeWithTag("plan_time").performTextClearance()
        composeRule.onNodeWithTag("plan_time").performTextInput("11：45")
        composeRule.onNodeWithTag("plan_day_1").performClick()
        composeRule.onNodeWithTag("plan_day_3").performClick()
        composeRule.onNodeWithTag("plan_merchant_m-a").performScrollTo().performClick()
        composeRule.onNodeWithTag("plan_enabled_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("save_plan_button").performScrollTo().performClick()

        val draft = requireNotNull(saved)
        assertThat(draft.name).isEqualTo("午饭前比价")
        // 全角冒号也要能解析
        assertThat(draft.triggerMinuteOfDay).isEqualTo(11 * 60 + 45)
        assertThat(draft.repeatDays).containsExactly(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)
        assertThat(draft.merchantIds).containsExactly("m-a")
        assertThat(draft.silentWhenLogged).isTrue()
        assertThat(draft.enabled).isFalse()
    }

    @Test
    fun planEditor_rejectsMalformedTimeWithoutSaving() {
        var saved: PriceCheckPlanDraft? = null
        composeRule.setContent {
            PriceCheckPlanEditorScreen(
                plan = plan("p-1"),
                groups = emptyList(),
                merchants = emptyList(),
                onBack = {},
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("plan_time").performTextClearance()
        composeRule.onNodeWithTag("plan_time").performTextInput("25:99")
        composeRule.onNodeWithTag("save_plan_button").performScrollTo().performClick()

        composeRule.waitForText("请按 HH:mm 填写，如 11:30").performScrollTo().assertIsDisplayed()
        assertThat(saved).isNull()
    }
}
