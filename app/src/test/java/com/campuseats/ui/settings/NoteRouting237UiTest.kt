package com.campuseats.ui.settings

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.WatchSource
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.scrollAndClickTag
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.waitForTag
import com.campuseats.ui.merchant.MerchantDetailScreen
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NoteRouting237UiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun modelSettings_merchantNotesSwitch_defaultsOnAndToggles() {
        val toggles = mutableListOf<Boolean>()
        composeRule.setThemedContent {
            ModelSettingsScreen(
                initialBaseUrl = "",
                initialModelName = "",
                initialKeyConfigured = false,
                onBack = {},
                onSave = { _, _, _, _ -> },
                onClearKey = {},
                onTestConnection = { _, _, _, _ -> },
                initialAiIncludeMerchantNotes = true,
                onSetAiIncludeMerchantNotes = { toggles += it },
            )
        }

        composeRule.onNodeWithText("允许将商家备注用于 AI 推荐与采购").performScrollTo().assertExists()
        composeRule.onNodeWithTag("ai_include_merchant_notes_switch").performScrollTo().assertIsOn()
        composeRule.onNodeWithTag("ai_include_merchant_notes_switch").performClick()
        composeRule.waitForTag("ai_include_merchant_notes_switch").assertIsOff()
        assertThat(toggles).containsExactly(false)
    }

    @Test
    fun merchantDetailAndWatchSourceDialog_bothEditRuleNote() {
        val profile = TestFixtures.merchantProfile(id = "m-1", name = "幸福小院")
        val source = WatchSource(
            id = "ws-1",
            merchantId = "m-1",
            sourceName = "幸福小院群",
            sourceType = WatchSourceType.GROUP_CHAT,
            enabled = true,
            createdAtEpochMillis = 1L,
        )
        val savedRuleNotes = mutableListOf<String?>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                watchSources = listOf(source),
                onUpdateRuleNote = { savedRuleNotes += it },
            )
        }

        // 1) Merchant detail inline ruleNote edit dialog
        composeRule.scrollAndClickTag("detail_edit_rule_note_button")
        composeRule.onNodeWithTag("detail_rule_note_input").performTextReplacement("每天 11:30 截单")
        composeRule.onNodeWithTag("detail_rule_note_save").performClick()
        assertThat(savedRuleNotes).containsExactly("每天 11:30 截单")

        // 2) WatchSource edit dialog also edits ruleNote
        composeRule.scrollAndClickTag("detail_source_card_0")
        composeRule.onNodeWithTag("detail_source_edit_rule_note").performScrollTo().performTextReplacement("周三不开团")
        composeRule.onNodeWithTag("detail_source_edit_save").performClick()
        assertThat(savedRuleNotes).containsExactly("每天 11:30 截单", "周三不开团").inOrder()
    }
}
