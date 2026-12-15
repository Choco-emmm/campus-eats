package com.campuseats.ui

import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.campuseats.storage.TrackedItem
import com.campuseats.storage.TrackedItemTag
import com.campuseats.testutil.setScrollableThemedContent
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.waitForTag
import com.campuseats.ui.pantry.TrackedItemEditorDialog
import com.campuseats.ui.pantry.TrackedItemsEditorController
import com.campuseats.ui.pantry.TrackedItemsSection
import com.campuseats.ui.pantry.TrackedItemsSectionHost
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TrackedItemsSectionDirectTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun section_rendersSingleItemWithoutLoop() {
        val item = TrackedItem(
            id = "t-1",
            merchantId = "m-1",
            itemName = "辛拉面",
            tag = TrackedItemTag.STAPLE,
            targetPriceNote = "5 元以内",
            createdAtEpochMillis = 1L,
            updatedAtEpochMillis = 1L,
        )
        composeRule.setScrollableThemedContent {
            TrackedItemsSection(
                items = listOf(item),
                onAdd = {},
                onCycleTag = {},
                onEdit = {},
                onDelete = {},
            )
        }
        composeRule.onNodeWithTag("detail_tracked_section").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_tracked_card_t-1").assertIsDisplayed()
    }

    @Test
    fun host_rendersWithoutLoop() {
        val item = TrackedItem(
            id = "t-1",
            merchantId = "m-1",
            itemName = "辛拉面",
            tag = TrackedItemTag.STAPLE,
            targetPriceNote = "5 元以内",
            createdAtEpochMillis = 1L,
            updatedAtEpochMillis = 1L,
        )
        composeRule.setScrollableThemedContent {
            TrackedItemsSectionHost(
                merchantId = "m-1",
                items = listOf(item),
                controller = remember { TrackedItemsEditorController() },
                onSaveDraft = {},
                onSetTag = { _, _ -> },
                onDelete = {},
            )
        }
        composeRule.onNodeWithTag("detail_tracked_section").assertIsDisplayed()
    }

    @Test
    fun trackedNoteTagSharesWithAiLabel() {
        val item = TrackedItem(
            id = "t-1",
            merchantId = "m-1",
            itemName = "辛拉面",
            tag = TrackedItemTag.STAPLE,
            targetPriceNote = "5 元以内",
            createdAtEpochMillis = 1L,
            updatedAtEpochMillis = 1L,
        )
        composeRule.setScrollableThemedContent {
            TrackedItemsSection(
                items = listOf(item),
                onAdd = {},
                onCycleTag = {},
                onEdit = {},
                onDelete = {},
            )
        }
        composeRule.onNodeWithText("会发给 AI").assertIsDisplayed()
    }

    @Test
    fun editorDialog_opensWithoutLoop() {
        composeRule.setThemedContent {
            val controller = remember { TrackedItemsEditorController() }
            TrackedItemsSectionHost(
                merchantId = "m-1",
                items = emptyList(),
                controller = controller,
                onSaveDraft = {},
                onSetTag = { _, _ -> },
                onDelete = {},
            )
            if (controller.isOpen) {
                TrackedItemEditorDialog(
                    existing = controller.editing,
                    onDismiss = controller::close,
                    onSave = {},
                )
            }
        }
        composeRule.onNodeWithTag("detail_tracked_add").performClick()
        composeRule.waitForTag("tracked_name_input").assertIsDisplayed()
        composeRule.onNodeWithTag("tracked_note_input").assertIsDisplayed()
    }
}
