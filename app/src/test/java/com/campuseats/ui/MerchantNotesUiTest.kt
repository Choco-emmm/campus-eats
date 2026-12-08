package com.campuseats.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.merchant.MerchantEditorScreen
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantNotesUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun editorSavesMultiLineMerchantNotesWithRenamedLinkLabel() {
        var saved: MerchantDraft? = null

        composeRule.setContent {
            MerchantEditorScreen(
                existingProfile = null,
                initialSupplyMode = SupplyMode.ONLINE_BAKERY,
                groups = emptyList(),
                onBack = {},
                onCreateGroupInline = { _, _ -> },
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("merchant_name_input").performTextInput("吐司店")
        composeRule.onNodeWithText("攻略 / 菜单链接（选填）").assertExists()
        composeRule.onNodeWithTag("merchant_notes").performTextInput("微辣就很辣\n周五不上新")
        composeRule.onNodeWithTag("channel_0_target_input").performTextInput("https://weidian.com/?userid=toast")
        composeRule.onNodeWithTag("save_merchant_button").performClick()

        assertThat(saved?.notes).isEqualTo("微辣就很辣\n周五不上新")
        assertThat(saved?.noteUrl).isNull()
    }
}
