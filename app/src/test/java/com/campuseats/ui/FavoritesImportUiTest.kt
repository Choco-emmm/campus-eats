package com.campuseats.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.campuseats.capture.FavoritesImportDecision
import com.campuseats.capture.FavoritesImportPreviewItem
import com.campuseats.capture.FavoritesPlatform
import com.campuseats.testutil.setThemedContent
import com.campuseats.ui.merchant.FavoritesImportScreen
import com.campuseats.ui.merchant.FavoritesImportUiState
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FavoritesImportUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val items = listOf(
        FavoritesImportPreviewItem(
            key = "k1",
            name = "甜品商家A",
            platform = FavoritesPlatform.MEITUAN,
            existingMerchantId = "m-a",
            existingMerchantName = "甜品商家A",
        ),
        FavoritesImportPreviewItem(
            key = "k2",
            name = "半糖烘焙",
            platform = FavoritesPlatform.TAOBAO_SHANGOU,
        ),
    )

    @Test
    fun preview_allowsRenameUncheckAndMergeToggle_thenSavesDecisions() {
        var saved: List<FavoritesImportDecision>? = null
        composeRule.setThemedContent {
            FavoritesImportScreen(
                state = FavoritesImportUiState.Ready(items = items, warnings = listOf("第 2 张截图识别失败")),
                onBack = {},
                onRetry = {},
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("favorites_summary").assertIsDisplayed()
        composeRule.onNodeWithTag("favorites_name_0").performScrollTo().performTextReplacement("甜品商家A（新店）")
        composeRule.onNodeWithTag("favorites_check_1").performScrollTo().performClick()
        // 默认按同名合并；关掉开关应改为新建。
        composeRule.onNodeWithTag("favorites_merge_0").performScrollTo().performClick()
        composeRule.onNodeWithTag("favorites_save").performScrollTo().performClick()
        composeRule.waitForIdle()

        val decisions = requireNotNull(saved)
        assertThat(decisions[0].name).isEqualTo("甜品商家A（新店）")
        assertThat(decisions[0].mergeIntoMerchantId).isNull()
        assertThat(decisions[1].selected).isFalse()
    }

    @Test
    fun deleteRemovesRowFromPreview() {
        composeRule.setThemedContent {
            FavoritesImportScreen(
                state = FavoritesImportUiState.Ready(items = items),
                onBack = {},
                onRetry = {},
                onSave = {},
            )
        }

        composeRule.onNodeWithTag("favorites_delete_0").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("favorites_name_0").assertTextContains("半糖烘焙")
    }
}
