package com.campuseats.ui.merchant

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.storage.SuspectedRule
import com.campuseats.storage.SuspectedRuleCategory
import com.campuseats.storage.SuspectedRuleStatus
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setThemedContent
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantDetailOperatingProfileUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun suspectedRule(
        id: String,
        category: SuspectedRuleCategory,
        text: String,
    ) = SuspectedRule(
        id = id,
        merchantId = "m-1",
        category = category,
        text = text,
        status = SuspectedRuleStatus.ACTIVE,
        watermarkEpochMillis = null,
        createdAtEpochMillis = 1_760_000_000_000L,
        updatedAtEpochMillis = 1_760_000_000_000L,
    )

    @Test
    fun dualZone_rendersLockedRulesAboveSuspectedWithPromoteAndIgnoreActions() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆")
        val profile = base.copy(
            merchant = base.merchant.copy(ruleNote = "每天中午 12 点开团"),
        )
        val suspected = listOf(
            suspectedRule("r-1", SuspectedRuleCategory.OPEN_CUTOFF_PACE, "傍晚 6 点截单"),
            suspectedRule("r-2", SuspectedRuleCategory.WEEKDAY, "周三不出摊"),
        )
        val promoted = mutableListOf<String>()
        val ignored = mutableListOf<String>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindowRules = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                suspectedRules = suspected,
                onPromoteSuspectedRule = { promoted += it },
                onIgnoreSuspectedRule = { ignored += it },
            )
        }

        // 锁定规则区在上：发团规律说明只读展示。
        composeRule.onNodeWithTag("detail_locked_rules_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("发团规律说明").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("每天中午 12 点开团").performScrollTo().assertIsDisplayed()

        // AI 推测规律区在下：类别标签 + 文本 + 两个动作入口。
        composeRule.onNodeWithTag("detail_suspected_rules_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("开截团节奏").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("傍晚 6 点截单").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("周三不出摊").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("detail_suspected_promote_r-1").performScrollTo().performClick()
        assertThat(promoted).containsExactly("r-1")

        composeRule.onNodeWithTag("detail_suspected_ignore_r-2").performScrollTo().performClick()
        assertThat(ignored).containsExactly("r-2")
    }

    @Test
    fun emptySuspectedZone_showsConciseEmptyState() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆")
        val profile = base.copy(
            merchant = base.merchant.copy(ruleNote = "常驻出摊"),
        )

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindowRules = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                suspectedRules = emptyList(),
                onPromoteSuspectedRule = {},
                onIgnoreSuspectedRule = {},
            )
        }

        composeRule.onNodeWithTag("detail_suspected_rules_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("暂无 AI 推测规律；提炼结果出现后会先放在这里，确认无误再锁定。")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
