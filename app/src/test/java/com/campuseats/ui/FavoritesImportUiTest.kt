package com.campuseats.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.campuseats.capture.FavoritesImportDecision
import com.campuseats.capture.FavoritesImportPreviewItem
import com.campuseats.capture.FavoritesPlatform
import com.campuseats.storage.MerchantStance
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.waitForTag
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

    private val twoItems = listOf(
        FavoritesImportPreviewItem(
            key = "k1",
            name = "甜品商家A",
            platform = FavoritesPlatform.MEITUAN,
            existingMerchantId = "m-a",
            existingMerchantName = "甜品商家A",
            existingStance = MerchantStance.AVOID,
        ),
        FavoritesImportPreviewItem(
            key = "k2",
            name = "半糖烘焙",
            platform = FavoritesPlatform.TAOBAO_SHANGOU,
        ),
    )

    private val threeItems = listOf(
        FavoritesImportPreviewItem(
            key = "k1",
            name = "甜品商家A",
            platform = FavoritesPlatform.MEITUAN,
            existingMerchantId = "m-a",
            existingMerchantName = "甜品商家A",
            existingStance = MerchantStance.AVOID,
        ),
        FavoritesImportPreviewItem(
            key = "k2",
            name = "半糖烘焙",
            platform = FavoritesPlatform.TAOBAO_SHANGOU,
        ),
        FavoritesImportPreviewItem(
            key = "k3",
            name = "山野面包房",
            platform = FavoritesPlatform.MEITUAN,
        ),
    )

    @Test
    fun preview_allowsRenameUncheckAndMergeToggle_thenSavesDecisions() {
        var saved: List<FavoritesImportDecision>? = null
        composeRule.setThemedContent {
            FavoritesImportScreen(
                state = FavoritesImportUiState.Ready(items = twoItems, warnings = listOf("第 2 张截图识别失败")),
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
                state = FavoritesImportUiState.Ready(items = twoItems),
                onBack = {},
                onRetry = {},
                onSave = {},
            )
        }

        composeRule.onNodeWithTag("favorites_delete_0").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.waitForTag("favorites_name_0").assertTextContains("半糖烘焙")
    }

    @Test
    fun summarySaysDefaultToExplore() {
        composeRule.setThemedContent {
            FavoritesImportScreen(
                state = FavoritesImportUiState.Ready(items = twoItems),
                onBack = {},
                onRetry = {},
                onSave = {},
            )
        }

        composeRule.onNodeWithTag("favorites_summary").assertIsDisplayed()
        composeRule.onNodeWithText("识别到 2 家候选商家，默认按待探入库。").assertExists()
        composeRule.onAllNodesWithText("常驻外卖 + 收藏").fetchSemanticsNodes().isEmpty().let { assertThat(it).isTrue() }
    }

    @Test
    fun defaultStance_isToExplore_forNewMerchants() {
        var saved: List<FavoritesImportDecision>? = null
        composeRule.setThemedContent {
            FavoritesImportScreen(
                state = FavoritesImportUiState.Ready(items = threeItems),
                onBack = {},
                onRetry = {},
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("favorites_save").performScrollTo().performClick()
        composeRule.waitForIdle()

        val decisions = requireNotNull(saved)
        assertThat(decisions[1].stance).isEqualTo(MerchantStance.TO_EXPLORE)
        assertThat(decisions[2].stance).isEqualTo(MerchantStance.TO_EXPLORE)
    }

    @Test
    fun batchFavorite_setsAllNewMerchantStances() {
        var saved: List<FavoritesImportDecision>? = null
        composeRule.setThemedContent {
            FavoritesImportScreen(
                state = FavoritesImportUiState.Ready(items = threeItems),
                onBack = {},
                onRetry = {},
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("favorites_batch_favorite").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("favorites_save").performScrollTo().performClick()
        composeRule.waitForIdle()

        val decisions = requireNotNull(saved)
        assertThat(decisions[1].stance).isEqualTo(MerchantStance.FAVORITE)
        assertThat(decisions[2].stance).isEqualTo(MerchantStance.FAVORITE)

        // 切回「全部待探」。
        composeRule.onNodeWithTag("favorites_batch_to_explore").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("favorites_save").performScrollTo().performClick()
        composeRule.waitForIdle()

        val reset = requireNotNull(saved)
        assertThat(reset[1].stance).isEqualTo(MerchantStance.TO_EXPLORE)
        assertThat(reset[2].stance).isEqualTo(MerchantStance.TO_EXPLORE)
    }

    @Test
    fun chipAndMenuCoverAllFourStances() {
        var saved: List<FavoritesImportDecision>? = null
        composeRule.setThemedContent {
            FavoritesImportScreen(
                state = FavoritesImportUiState.Ready(items = threeItems),
                onBack = {},
                onRetry = {},
                onSave = { saved = it },
            )
        }

        // 第 1 张新卡：Chip 先切「收藏」，再从 ⋯ 菜单选「一般」。
        composeRule.onNodeWithTag("favorites_chip_favorite_1").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("favorites_stance_menu_1").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("favorites_menu_neutral_1").performClick()
        composeRule.waitForIdle()

        // 第 2 张新卡：从 ⋯ 菜单选「避雷」。
        composeRule.onNodeWithTag("favorites_stance_menu_2").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("favorites_menu_avoid_2").performClick()
        composeRule.waitForIdle()

        // 第 1 张新卡：Chip 切回「待探」。
        composeRule.onNodeWithTag("favorites_chip_to_explore_1").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("favorites_save").performScrollTo().performClick()
        composeRule.waitForIdle()

        val decisions = requireNotNull(saved)
        assertThat(decisions[1].stance).isEqualTo(MerchantStance.TO_EXPLORE)
        assertThat(decisions[2].stance).isEqualTo(MerchantStance.AVOID)
    }

    @Test
    fun disabledEntry_showsHintAndOpensSettings() {
        var opened = false
        composeRule.setThemedContent {
            FavoritesImportScreen(
                state = FavoritesImportUiState.Disabled("尚未配置 AI 模型：当前档位不能直传，可去配置或切回离线识别。"),
                onBack = {},
                onRetry = {},
                onOpenAiSettings = { opened = true },
                onSave = {},
            )
        }

        composeRule.onNodeWithTag("favorites_disabled_hint").assertIsDisplayed()
        composeRule.onNodeWithTag("favorites_open_ai_settings").performClick()
        assertThat(opened).isTrue()
    }

    @Test
    fun mergedCardShowsPreservedStanceWithoutPicker() {
        composeRule.setThemedContent {
            FavoritesImportScreen(
                state = FavoritesImportUiState.Ready(items = threeItems),
                onBack = {},
                onRetry = {},
                onSave = {},
            )
        }

        composeRule.onNodeWithTag("favorites_stance_preserved_0").assertIsDisplayed()
        composeRule.onNodeWithText("避雷").assertIsDisplayed()
        // 已合并的库内商家不渲染单卡四档选择器。
        composeRule.onNodeWithTag("favorites_chip_to_explore_0").assertDoesNotExist()
        composeRule.onNodeWithTag("favorites_chip_favorite_0").assertDoesNotExist()
        composeRule.onNodeWithTag("favorites_stance_menu_0").assertDoesNotExist()
    }
}
