package com.campuseats.ui.merchant

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setThemedContent
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 面板内极简新建后：可当场撤回（归档）误建商家，也可选择保留。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantQuickCreateRetractionUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun retractingFreshlyCreatedMerchant_archivesItAndClosesPrompt() {
        val state = MerchantQuickCreateRetractionState()
        val retracted = mutableListOf<String>()
        state.onCreated(TestFixtures.merchantProfile(id = "m-new", name = "填错的奶茶店"))

        composeRule.setThemedContent {
            MerchantQuickCreateRetractionHost(state = state, onRetract = { retracted += it })
        }

        composeRule.onNodeWithTag("quick_create_retract_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_create_retract_confirm").performClick()

        assertThat(retracted).containsExactly("m-new")
        assertThat(state.pending).isNull()
        assertThat(
            composeRule.onAllNodesWithTag("quick_create_retract_dialog").fetchSemanticsNodes()
        ).isEmpty()
    }

    @Test
    fun keepingFreshlyCreatedMerchant_leavesItUntouched() {
        val state = MerchantQuickCreateRetractionState()
        val retracted = mutableListOf<String>()
        state.onCreated(TestFixtures.merchantProfile(id = "m-new", name = "新建的面馆"))

        composeRule.setThemedContent {
            MerchantQuickCreateRetractionHost(state = state, onRetract = { retracted += it })
        }

        composeRule.onNodeWithTag("quick_create_retract_keep").performClick()

        assertThat(retracted).isEmpty()
        assertThat(state.pending).isNull()
        assertThat(
            composeRule.onAllNodesWithTag("quick_create_retract_dialog").fetchSemanticsNodes()
        ).isEmpty()
    }
}
