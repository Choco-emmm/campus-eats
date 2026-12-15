package com.campuseats.ui.groupbuy

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.storage.ActivityListSegment
import com.campuseats.storage.BookingState
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.setScrollableThemedContent
import com.campuseats.testutil.waitForText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PendingVerificationSegmentUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val now = 1_760_000_000_000L
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun merchantProfile(): MerchantProfile {
        val merchant = Merchant(
            id = "m1",
            name = "线上吐司",
            aliases = emptyList(),
            supplyMode = SupplyMode.ONLINE_BAKERY,
            stance = MerchantStance.TO_EXPLORE,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        val channel = ChannelEntry(
            id = "ch-1",
            merchantId = "m1",
            platform = ChannelPlatform.WECHAT_GROUP,
            label = "群接龙",
            rawTarget = "campus-eats://group/toast",
            isPreferred = true,
            createdAtEpochMillis = now,
        )
        return MerchantProfile(merchant = merchant, channels = listOf(channel), groups = emptyList())
    }

    private fun activity(
        id: String,
        summary: String,
        bookingState: BookingState,
        openAt: Long?,
        cutoffAt: Long?,
    ) = GroupBuyActivity(
        id = id,
        merchantId = "m1",
        activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        channelEntryId = "ch-1",
        openAtEpochMillis = openAt,
        cutoffAtEpochMillis = cutoffAt,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = null,
        summary = summary,
        isClosed = false,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = false,
        bookingState = bookingState,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun mount(
        activities: List<GroupBuyActivity>,
        initialSegment: ActivityListSegment = ActivityListSegment.BOOKABLE,
    ) {
        rule.setScrollableThemedContent {
            GroupBuysAndLeadsSection(
                activities = activities,
                leads = emptyList(),
                merchants = listOf(merchantProfile()),
                zoneId = zone,
                nowEpochMillis = now,
                initialSegment = initialSegment,
                onConvertLead = { _, _, _, _, _, _ -> },
                onDiscardLead = {},
                onOpenActivity = {},
                onCreateActivity = {},
                onSetDisposition = { _, _ -> },
                onDeleteActivity = {},
                onFollow = { _, _ -> },
                onSetReminder = { _, _, _ -> },
                onLaunchChannel = {},
            )
        }
    }

    @Test
    fun fourSegmentsRender_pendingChipCarriesCountSuffix() {
        mount(
            listOf(
                activity("a-bookable", "可订贝果", BookingState.ACCEPTING, now - 3_600_000L, now + 3_600_000L),
                activity("a-pending", "AI 推测·待核实：缺时间团", BookingState.UNKNOWN, null, null),
            ),
        )

        rule.onNodeWithTag("segment_BOOKABLE").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("segment_PENDING_VERIFICATION").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("segment_ALL").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("segment_HISTORY").performScrollTo().assertIsDisplayed()

        // 待核实档数量后缀：uiautomator 可直接 dump 出「待核实 1」。
        rule.onNodeWithText("待核实 1").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun pendingSegmentShowsOnlyPendingActivity() {
        mount(
            listOf(
                activity("a-bookable", "可订贝果", BookingState.ACCEPTING, now - 3_600_000L, now + 3_600_000L),
                activity("a-pending", "AI 推测·待核实：缺时间团", BookingState.UNKNOWN, null, null),
            ),
        )

        rule.onNodeWithTag("segment_PENDING_VERIFICATION").performScrollTo().performClick()
        rule.waitForText("AI 推测·待核实：缺时间团").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("可订贝果").assertDoesNotExist()
    }

    @Test
    fun initialSegment_pending_selectedWithoutManualClick() {
        mount(
            listOf(
                activity("a-bookable", "可订贝果", BookingState.ACCEPTING, now - 3_600_000L, now + 3_600_000L),
                activity("a-pending", "AI 推测·待核实：缺时间团", BookingState.UNKNOWN, null, null),
            ),
            initialSegment = ActivityListSegment.PENDING_VERIFICATION,
        )

        // 首页兜底直达预选「待核实」：无需手动点分段，待核实活动直接可见。
        rule.onNodeWithText("AI 推测·待核实：缺时间团").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("可订贝果").assertDoesNotExist()
    }

    @Test
    fun pendingEmptyState_showsGuidanceCopy() {
        mount(
            listOf(
                activity("a-bookable", "可订贝果", BookingState.ACCEPTING, now - 3_600_000L, now + 3_600_000L),
            ),
        )

        rule.onNodeWithTag("segment_PENDING_VERIFICATION").performScrollTo().performClick()
        rule.onNodeWithText("暂无待核实活动：缺开团/截单时刻或 AI 低置信度落库的活动会先放这里，补全时间后自动移出")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
