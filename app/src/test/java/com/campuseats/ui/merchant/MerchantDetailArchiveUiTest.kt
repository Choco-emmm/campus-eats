package com.campuseats.ui.merchant

import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.storage.MerchantFilter
import com.campuseats.storage.MerchantStance
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.waitForTag
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 商家详情页的归档入口与二次确认：入口固定在顶栏，未确认不动数据，确认后才归档。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantDetailArchiveUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun archiveEntry_isVisibleWithoutScrolling() {
        val profile = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)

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
            )
        }
        composeRule.waitForIdle()

        // 首屏即可见：不做 performScrollTo，入口在顶栏而不是滚动列底部。
        composeRule.onNodeWithTag("detail_archive_button").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_edit_button").assertIsDisplayed()
    }

    @Test
    fun archiveEntry_staysVisibleWithLongHistoryAndPantrySections() {
        val profile = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)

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
                // 历史区块往往很长：入口不能被它们推走。
                pantrySlot = { mid ->
                    androidx.compose.foundation.layout.Column {
                        repeat(40) { Text("囤货条目 $it：$mid") }
                    }
                },
                recordsSlot = { mid ->
                    androidx.compose.foundation.layout.Column {
                        repeat(120) { Text("用餐记录 $it：$mid") }
                    }
                },
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_archive_button").assertIsDisplayed()
    }

    @Test
    fun archiveEntry_asksForConfirmationBeforeArchiving() {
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

        composeRule.onNodeWithTag("detail_archive_button").performClick()

        // 二次确认弹窗出现，此时尚未归档。
        composeRule.waitForTag("merchant_archive_confirm_dialog").assertIsDisplayed()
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

        composeRule.onNodeWithTag("detail_archive_button").performClick()
        composeRule.onNodeWithTag("merchant_archive_cancel_button").performClick()

        assertThat(toggles).isEmpty()
        assertThat(
            composeRule.onAllNodesWithTag("merchant_archive_confirm_dialog").fetchSemanticsNodes()
        ).isEmpty()
    }

    @Test
    fun archivedMerchant_topBarEntryRestoresWithoutConfirmation() {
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
        composeRule.waitForIdle()

        // 同一 tag 承载两种方向：已归档时顶栏图标是「取消归档」，点击直接恢复。
        composeRule.onNodeWithTag("detail_archive_button").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_archive_button").performClick()

        assertThat(toggles).containsExactly(false)
        assertThat(
            composeRule.onAllNodesWithTag("merchant_archive_confirm_dialog").fetchSemanticsNodes()
        ).isEmpty()
    }

    @Test
    fun bottomRow_keepsDeleteOnly_soArchiveEntryIsUnique() {
        val profile = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)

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
            )
        }
        composeRule.waitForIdle()

        // 同一 tag 只能有一处：否则 onNodeWithTag 会二义。
        assertThat(
            composeRule.onAllNodesWithTag("detail_archive_button").fetchSemanticsNodes()
        ).hasSize(1)
        composeRule.onNodeWithTag("detail_delete_button").performScrollTo().assertIsDisplayed()
        // 顶栏那一处是唯一的归档语义节点：底部行只剩删除。
        assertThat(
            composeRule.onAllNodesWithContentDescription("归档商家").fetchSemanticsNodes()
        ).hasSize(1)
    }

    @Test
    fun archivingFromTopBar_thenBackToList_hidesItUntilIncludeArchivedRestoresIt() {
        val target = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)
        val other = TestFixtures.merchantProfile(id = "m-2", name = "在营面馆", stance = MerchantStance.FAVORITE)
        val profiles = mutableStateOf(listOf(target, other))
        val filterState = mutableStateOf(MerchantFilter())
        val showingDetail = mutableStateOf(false)
        val restoreCalls = mutableListOf<String>()

        fun setArchived(merchantId: String, archived: Boolean) {
            profiles.value = profiles.value.map { profile ->
                if (profile.merchant.id == merchantId) {
                    profile.copy(merchant = profile.merchant.copy(isArchived = archived))
                } else {
                    profile
                }
            }
        }

        composeRule.setThemedContent {
            if (showingDetail.value) {
                val profile = profiles.value.first { it.merchant.id == target.merchant.id }
                MerchantDetailScreen(
                    profile = profile,
                    onBack = { showingDetail.value = false },
                    onEdit = {},
                    onUpdateStance = {},
                    onToggleArchive = { archived -> setArchived(target.merchant.id, archived) },
                    onSoftDelete = {},
                    onLaunchChannel = {},
                    onLaunchNoteUrl = {},
                )
            } else {
                val filter = filterState.value
                MerchantListScreen(
                    merchants = profiles.value.filter { filter.includeArchived || !it.merchant.isArchived },
                    groups = emptyList(),
                    filter = filter,
                    onFilterChange = { filterState.value = it },
                    onCreateMerchant = {},
                    onOpenDetail = { showingDetail.value = true },
                    onLaunchPreferred = {},
                    onEditMerchant = {},
                    onCreateGroup = {},
                    onDeleteGroup = {},
                    onRestoreMerchant = { merchantId ->
                        restoreCalls += merchantId
                        setArchived(merchantId, false)
                    },
                )
            }
        }

        composeRule.waitForTag("merchant_card_${target.merchant.id}").performClick()
        composeRule.waitForIdle()

        // 顶栏入口归档（含二次确认）后返回列表。
        composeRule.onNodeWithTag("detail_archive_button").performClick()
        composeRule.onNodeWithTag("merchant_archive_confirm_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()

        assertThat(
            composeRule.onAllNodesWithTag("merchant_card_${target.merchant.id}").fetchSemanticsNodes()
        ).isEmpty()

        // 「含已归档」里可见，并能从列表当场恢复。
        composeRule.onNodeWithTag("merchant_filter_include_archived").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.waitForTag("merchant_card_${target.merchant.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_restore_${target.merchant.id}").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertThat(restoreCalls).containsExactly(target.merchant.id)
        assertThat(profiles.value.first { it.merchant.id == target.merchant.id }.merchant.isArchived).isFalse()
    }
}
