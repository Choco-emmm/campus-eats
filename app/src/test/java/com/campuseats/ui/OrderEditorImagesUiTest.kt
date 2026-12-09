package com.campuseats.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.capture.MealPhotoPort
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledReason
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionSupport
import com.campuseats.order.OrderRecognitionService
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.FakeOcrEngine
import com.campuseats.testutil.setThemedContent
import com.campuseats.ui.groupbuy.GroupBuyOrderEditorDialog
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OrderEditorImagesUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L

    private fun order(vararg images: String) = GroupBuyOrder(
        id = "o-1",
        activityId = "a-1",
        items = listOf(GroupBuyOrderItem(name = "吐司", quantity = 1, unitPriceCents = 1380)),
        totalPaidCents = null,
        totalManuallyOverridden = false,
        shipDateEpochDay = null,
        courier = null,
        origin = null,
        notes = "切 6 片",
        orderImagePaths = images.toList(),
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun photoPort(): MealPhotoPort = object : MealPhotoPort {
        override suspend fun importCompressed(imageUri: String): String = "/private/${imageUri.hashCode()}.jpg"
    }

    private fun recognition() = OrderRecognitionService(
        ocrEngine = FakeOcrEngine("吐司 x1 ¥13.80"),
        l2Client = FakeL2ParserClient(Result.success("""{"totalPaidCents":1380}""")),
        clock = FakeClock(now),
        resolveVision = {
            VisionEnvironment(VisionMode.OFFLINE_ONLY, configured = true, VisionSupport.SUPPORTED, isOnline = true)
        },
    )

    @Test
    fun existingImagesRenderDeleteRemovesOneAndSaveKeepsRest() {
        var saved: GroupBuyOrderDraft? = null
        composeRule.setThemedContent {
            GroupBuyOrderEditorDialog(
                activityId = "a-1",
                existing = order("/private/a.jpg", "/private/b.jpg"),
                zoneId = zone,
                nowEpochMillis = now,
                photoPort = photoPort(),
                recognition = recognition(),
                aiConfigured = true,
                onDismiss = {},
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("order_image_0").assertIsDisplayed()
        composeRule.onNodeWithTag("order_image_1").assertIsDisplayed()
        composeRule.onNodeWithTag("order_image_delete_0").performClick()
        composeRule.onAllNodesWithTag("order_image_1").assertCountEquals(0)
        composeRule.onNodeWithTag("order_save").performClick()

        assertThat(saved).isNotNull()
        assertThat(requireNotNull(saved).orderImagePaths).containsExactly("/private/b.jpg")
    }

    @Test
    fun addPhotoChipHiddenAtSixImageLimit() {
        composeRule.setThemedContent {
            GroupBuyOrderEditorDialog(
                activityId = "a-1",
                existing = order(*(1..6).map { "/private/$it.jpg" }.toTypedArray()),
                zoneId = zone,
                nowEpochMillis = now,
                photoPort = photoPort(),
                recognition = recognition(),
                aiConfigured = true,
                onDismiss = {},
                onSave = {},
            )
        }

        composeRule.onNodeWithTag("order_image_0").assertIsDisplayed()
        composeRule.onAllNodesWithTag("order_add_photo").assertCountEquals(0)
    }

    @Test
    fun scanEntryAbsentWhenRecognitionNotWired() {
        composeRule.setThemedContent {
            GroupBuyOrderEditorDialog(
                activityId = "a-1",
                existing = order(),
                zoneId = zone,
                nowEpochMillis = now,
                onDismiss = {},
                onSave = {},
            )
        }

        composeRule.onAllNodesWithTag("order_scan_screenshot").assertCountEquals(0)
        composeRule.onAllNodesWithTag("order_add_photo").assertCountEquals(0)
    }

    @Test
    fun aiOnlyNotConfigured_disablesEntryAndOpensSettings() {
        var opened = false
        composeRule.setThemedContent {
            GroupBuyOrderEditorDialog(
                activityId = "a-1",
                existing = order(),
                zoneId = zone,
                nowEpochMillis = now,
                photoPort = photoPort(),
                recognition = recognition(),
                aiConfigured = false,
                visionDecision = VisionDecision.EntryDisabled(VisionEntryDisabledReason.NOT_CONFIGURED),
                onOpenAiSettings = { opened = true },
                onDismiss = {},
                onSave = {},
            )
        }

        composeRule.onNodeWithTag("order_scan_screenshot").assertIsDisplayed()
        composeRule.onNodeWithTag("order_scan_screenshot").assertIsNotEnabled()
        composeRule.onNodeWithTag("order_open_ai_settings").performClick()

        assertThat(opened).isTrue()
    }
}
