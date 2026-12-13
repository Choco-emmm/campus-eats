package com.campuseats.ui.merchant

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
class MerchantActiveActivitiesSectionUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val now = 1_760_000_000_000L

    private fun activity(
        id: String,
        merchantId: String,
        summary: String,
        bookingState: BookingState,
        openAt: Long? = null,
        cutoffAt: Long? = null,
        isClosed: Boolean = false,
    ) = GroupBuyActivity(
        id = id,
        merchantId = merchantId,
        activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        channelEntryId = null,
        openAtEpochMillis = openAt,
        cutoffAtEpochMillis = cutoffAt,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = null,
        summary = summary,
        isClosed = isClosed,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = false,
        bookingState = bookingState,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    @Test
    fun activeActivities_listedForMerchant_withStagePillAndClickOpensActivity() {
        val bookable = activity(
            "a-bookable", "m-1", "可订贝果", BookingState.ACCEPTING,
            openAt = now - 3_600_000L, cutoffAt = now + 3_600_000L,
        )
        val pending = activity(
            "a-pending", "m-1", "AI 推测·待核实：缺时间团", BookingState.UNKNOWN,
        )
        val otherMerchant = activity(
            "a-other", "m-2", "别家吐司", BookingState.ACCEPTING,
            openAt = now - 3_600_000L, cutoffAt = now + 3_600_000L,
        )
        val opened = mutableListOf<String>()

        rule.setScrollableThemedContent {
            MerchantActiveActivitiesSection(
                merchantId = "m-1",
                activities = listOf(bookable, pending, otherMerchant),
                ordersByActivity = emptyMap(),
                nowEpochMillis = now,
                onOpenActivity = { opened += it.id },
            )
        }

        rule.onNodeWithText("正在开的团").assertIsDisplayed()
        rule.onNodeWithText("可订贝果").assertIsDisplayed()
        rule.onNodeWithText("AI 推测·待核实：缺时间团").assertIsDisplayed()
        rule.onNodeWithText("别家吐司").assertDoesNotExist()

        rule.onNodeWithTag("merchant_active_activity_0").performClick()
        rule.runOnIdle { assertThat(opened).containsExactly("a-bookable") }
    }

    @Test
    fun noActiveActivity_hidesEntireSection() {
        val closed = activity(
            "a-closed", "m-1", "已结束团", BookingState.CLOSED,
            isClosed = true,
        )

        rule.setScrollableThemedContent {
            MerchantActiveActivitiesSection(
                merchantId = "m-1",
                activities = listOf(closed),
                ordersByActivity = emptyMap(),
                nowEpochMillis = now,
                onOpenActivity = {},
            )
        }

        rule.onNodeWithTag("merchant_active_activities_section").assertDoesNotExist()
    }
}
