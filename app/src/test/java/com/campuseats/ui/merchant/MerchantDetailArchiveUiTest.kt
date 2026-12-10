package com.campuseats.ui.merchant

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.storage.MerchantStance
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setThemedContent
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 商家详情页的归档入口与二次确认：未确认不动数据，确认后才归档。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantDetailArchiveUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun archiveEntry_isVisibleAndAsksForConfirmationBeforeArchiving() {
        val profile = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)
        val toggles = mutableListOf<Boolean>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = { toggles += it },
                onSoftDelete = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }

        composeRule.onNodeWithTag("detail_archive_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_archive_button").performClick()

        // 二次确认弹窗出现，此时尚未归档。
        composeRule.onNodeWithTag("merchant_archive_confirm_dialog").assertIsDisplayed()
        assertThat(toggles).isEmpty()

        composeRule.onNodeWithTag("merchant_archive_confirm_button").performClick()

        assertThat(toggles).containsExactly(true)
        assertThat(
            composeRule.onAllNodesWithTag("merchant_archive_confirm_dialog").fetchSemanticsNodes()
        ).isEmpty()
    }

    @Test
    fun cancellingConfirmation_leavesMerchantUnarchived() {
        val profile = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)
        val toggles = mutableListOf<Boolean>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = { toggles += it },
                onSoftDelete = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }

        composeRule.onNodeWithTag("detail_archive_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("merchant_archive_cancel_button").performClick()

        assertThat(toggles).isEmpty()
        assertThat(
            composeRule.onAllNodesWithTag("merchant_archive_confirm_dialog").fetchSemanticsNodes()
        ).isEmpty()
    }

    @Test
    fun archivedMerchant_detailOffersRestoreWithoutConfirmation() {
        val profile = TestFixtures.merchantProfile(
            id = "m-2",
            name = "误建面包店",
            stance = MerchantStance.TO_EXPLORE,
            isArchived = true,
        )
        val toggles = mutableListOf<Boolean>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = { toggles += it },
                onSoftDelete = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }

        composeRule.onNodeWithText("已归档").assertExists()
        composeRule.onNodeWithTag("detail_unarchive_button").performScrollTo().performClick()

        assertThat(toggles).containsExactly(false)
        assertThat(
            composeRule.onAllNodesWithTag("merchant_archive_confirm_dialog").fetchSemanticsNodes()
        ).isEmpty()
    }
}
