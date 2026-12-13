package com.campuseats.ui.home

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.campuseats.storage.BookingState
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.testutil.setScrollableThemedContent
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomePendingVerificationSectionUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val now = 1_760_000_000_000L

    private fun activity(id: String, summary: String) = GroupBuyActivity(
        id = id,
        merchantId = "m-1",
        activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        channelEntryId = null,
        openAtEpochMillis = null,
        cutoffAtEpochMillis = null,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = null,
        summary = summary,
        isClosed = false,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = false,
        bookingState = BookingState.UNKNOWN,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    @Test
    fun pendingActivities_showEntryWithCountAndClickOpensGroupTab() {
        val clickedIds = mutableListOf<String>()
        val pending = listOf(
            activity("a-1", "AI 推测·待核实：贝果"),
            activity("a-2", "AI 推测·待核实：吐司"),
        )

        rule.setScrollableThemedContent {
            HomePendingVerificationSection(
                activities = pending,
                onClick = { clickedIds += "go" },
            )
        }

        rule.onNodeWithTag("home_pending_verification").assertIsDisplayed()
        rule.onNodeWithText("待核实开团").assertIsDisplayed()
        rule.onNodeWithText("时间待补").assertIsDisplayed()
        rule.onNodeWithText("有 2 场待核实开团，去补全时间 →").assertIsDisplayed()

        rule.onNodeWithTag("home_pending_verification").performClick()
        rule.runOnIdle { assertThat(clickedIds).containsExactly("go") }
    }

    @Test
    fun emptyList_hidesEntireSection() {
        rule.setScrollableThemedContent {
            HomePendingVerificationSection(activities = emptyList(), onClick = {})
        }

        rule.onNodeWithTag("home_pending_verification").assertDoesNotExist()
    }
}
