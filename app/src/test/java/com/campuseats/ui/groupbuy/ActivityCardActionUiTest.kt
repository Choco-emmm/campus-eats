package com.campuseats.ui.groupbuy

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import com.campuseats.testutil.waitForTag
import com.campuseats.testutil.waitForText
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ActivityCardActionUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val now = 1_760_000_000_000L
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private var openedActivityIds: MutableList<String> = mutableListOf()
    private var followedIds: MutableList<Pair<String, Boolean>> = mutableListOf()
    private var deletedIds: MutableList<String> = mutableListOf()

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
        disposition: GroupBuyDisposition,
        bookingState: BookingState,
        openAt: Long?,
        followed: Boolean = false,
    ) = GroupBuyActivity(
        id = id,
        merchantId = "m1",
        channelEntryId = "ch-1",
        openAtEpochMillis = openAt,
        cutoffAtEpochMillis = null,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = null,
        summary = "贝果预告",
        isClosed = false,
        disposition = disposition,
        manuallyEdited = false,
        bookingState = bookingState,
        followed = followed,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun mount(activities: List<GroupBuyActivity>) {
        openedActivityIds = mutableListOf()
        followedIds = mutableListOf()
        deletedIds = mutableListOf()
        rule.setScrollableThemedContent {
            GroupBuysAndLeadsSection(
                activities = activities,
                leads = emptyList(),
                merchants = listOf(merchantProfile()),
                zoneId = zone,
                nowEpochMillis = now,
                onConvertLead = { _, _, _, _, _, _ -> },
                onDiscardLead = {},
                onOpenActivity = { openedActivityIds.add(it.id) },
                onCreateActivity = {},
                onSetDisposition = { _, _ -> },
                onDeleteActivity = { deletedIds.add(it.id) },
                onFollow = { activity, followed -> followedIds.add(activity.id to followed) },
                onSetReminder = { _, _, _ -> },
                onLaunchChannel = {},
            )
        }
    }

    private fun shown(tag: String) =
        rule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()

    @Test
    fun previewCard_mainActionFollow_channelVisible_deleteInOverflow() {
        mount(
            listOf(
                activity("a-preview", GroupBuyDisposition.PENDING, BookingState.UNKNOWN, now + 3_600_000L),
            ),
        )

        // 待开订预告不在默认可订段，切到「全部」再核对卡片主操作与溢出菜单。
        rule.onNodeWithTag("segment_ALL").performScrollTo().performClick()
        shown("card_main_preview_follow_a-preview")
        shown("activity_channel_a-preview")
        shown("skip_activity_a-preview")
        // 删除收进更多菜单，菜单展开前不可见。
        rule.onNodeWithTag("delete_activity_a-preview").assertDoesNotExist()

        rule.onNodeWithTag("activity_overflow_a-preview").performClick()
        rule.waitForTag("delete_activity_a-preview").assertIsDisplayed()
        rule.onNodeWithTag("delete_activity_a-preview").performClick()
        assertThat(deletedIds).containsExactly("a-preview")
    }

    @Test
    fun bookableCard_mainActionRecordOrder() {
        mount(
            // 可订中场：开订时刻已到，接单状态为 ACCEPTING，落在默认可订段。
            listOf(
                activity("a-bookable", GroupBuyDisposition.PENDING, BookingState.ACCEPTING, now - 3_600_000L),
            ),
        )

        shown("record_order_a-bookable")
        rule.onNodeWithTag("card_main_preview_follow_a-bookable").assertDoesNotExist()
    }

    @Test
    fun joinedCard_mainActionOpensOrderAndPickup() {
        mount(
            listOf(
                activity("a-joined", GroupBuyDisposition.JOINED, BookingState.ACCEPTING, now - 3_600_000L),
            ),
        )

        shown("card_main_joined_a-joined")
        rule.onNodeWithTag("card_main_joined_a-joined").performClick()
        assertThat(openedActivityIds).containsExactly("a-joined")
    }

    @Test
    fun watchedCutoffCanBeRecordedFromHistoryWithoutReminderOrReceiptAction() {
        mount(listOf(activity("old", GroupBuyDisposition.WATCHING, BookingState.CLOSED, now - 1000,
            followed = true).copy(cutoffAtEpochMillis = now)))
        rule.onNodeWithTag("segment_HISTORY").performScrollTo().performClick()
        shown("record_order_old")
        rule.onNodeWithTag("card_main_preview_reminder_old").assertDoesNotExist()
        rule.onNodeWithTag("confirm_receipt_old").assertDoesNotExist()
    }

    @Test
    fun receiptConfirmButton_onlyOnCutoffWithoutPickup_andClickInvokesCallback() {
        val cutoffNoPickup = activity(
            "a-cut-nopick", GroupBuyDisposition.JOINED, BookingState.UNKNOWN, now - 3_600_000L,
        ).copy(
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            cutoffAtEpochMillis = now - 3_600_000L,
            pickupAtEpochMillis = null,
        )
        val bookable = activity("a-book", GroupBuyDisposition.PENDING, BookingState.ACCEPTING, now - 3_600_000L)
        val ended = activity("a-end", GroupBuyDisposition.PENDING, BookingState.UNKNOWN, now - 3_600_000L)
            .copy(isClosed = true, cutoffAtEpochMillis = now - 3_600_000L)
        val cutoffWithPickup = activity(
            "a-cut-pick", GroupBuyDisposition.PENDING, BookingState.UNKNOWN, now - 4 * 3_600_000L,
        ).copy(cutoffAtEpochMillis = now - 3_600_000L, pickupAtEpochMillis = now + 3_600_000L)

        val receiptIds: MutableList<String> = mutableListOf()
        rule.setScrollableThemedContent {
            GroupBuysAndLeadsSection(
                activities = listOf(cutoffNoPickup, bookable, ended, cutoffWithPickup),
                leads = emptyList(),
                merchants = listOf(merchantProfile()),
                zoneId = zone,
                nowEpochMillis = now,
                onConvertLead = { _, _, _, _, _, _ -> },
                onDiscardLead = {},
                onOpenActivity = {},
                onCreateActivity = {},
                onSetDisposition = { _, _ -> },
                onConfirmReceipt = { receiptIds.add(it.id) },
                onDeleteActivity = {},
                onFollow = { _, _ -> },
                onSetReminder = { _, _, _ -> },
                onLaunchChannel = {},
            )
        }

        // 默认可订段：收货按钮不出现。
        rule.onNodeWithTag("confirm_receipt_a-cut-nopick").assertDoesNotExist()

        // 切全部并展开已截单分区：只有缺收货时刻的截单团出现按钮。
        rule.onNodeWithTag("segment_ALL").performScrollTo().performClick()
        rule.onNodeWithTag("cutoff_section").performScrollTo().performClick()
        rule.waitForTag("confirm_receipt_a-cut-nopick").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("confirm_receipt_a-cut-pick").assertDoesNotExist()

        rule.onNodeWithTag("confirm_receipt_a-cut-nopick").performClick()
        assertThat(receiptIds).containsExactly("a-cut-nopick")
    }

    @Test
    fun receiptConfirm_afterConfirmActivityEndsAndButtonDisappears() {
        val confirmed = activity(
            "a-cut-nopick", GroupBuyDisposition.PENDING, BookingState.CLOSED, now - 3_600_000L,
        ).copy(
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            cutoffAtEpochMillis = now - 3_600_000L,
            pickupAtEpochMillis = now,
            isClosed = true,
        )

        rule.setScrollableThemedContent {
            GroupBuysAndLeadsSection(
                activities = listOf(confirmed),
                leads = emptyList(),
                merchants = listOf(merchantProfile()),
                zoneId = zone,
                nowEpochMillis = now,
                onConvertLead = { _, _, _, _, _, _ -> },
                onDiscardLead = {},
                onOpenActivity = {},
                onCreateActivity = {},
                onSetDisposition = { _, _ -> },
                onConfirmReceipt = {},
                onDeleteActivity = {},
                onFollow = { _, _ -> },
                onSetReminder = { _, _, _ -> },
                onLaunchChannel = {},
            )
        }

        // 已结束的场归入历史分区，收货按钮不再出现。
        rule.onNodeWithTag("confirm_receipt_a-cut-nopick").assertDoesNotExist()
        rule.onNodeWithTag("segment_HISTORY").performScrollTo().performClick()
        rule.waitForText("线上吐司").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun followedPreview_mainActionOpensReminder() {
        mount(
            listOf(
                activity(
                    "a-followed",
                    GroupBuyDisposition.WATCHING,
                    BookingState.UNKNOWN,
                    now + 3_600_000L,
                    followed = true,
                ),
            ),
        )

        // 待开订预告不在默认可订段，切到「全部」再核对已关注预告的提醒主操作。
        rule.onNodeWithTag("segment_ALL").performScrollTo().performClick()
        shown("card_main_preview_reminder_a-followed")
        rule.onNodeWithTag("card_main_preview_follow_a-followed").assertDoesNotExist()
    }
}
