package com.campuseats.ui.groupbuy

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.campuseats.storage.ActivityCustomEntry
import com.campuseats.storage.BookingState
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.setScrollableThemedContent
import com.campuseats.testutil.setThemedContent
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import androidx.compose.ui.test.junit4.createComposeRule
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ActivityChannelEntryUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L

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
        channelEntryId: String? = null,
        customEntry: ActivityCustomEntry? = null,
    ) = GroupBuyActivity(
        id = id,
        merchantId = "m1",
        activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
        channelEntryId = channelEntryId,
        customEntry = customEntry,
        openAtEpochMillis = now - 3_600_000L,
        cutoffAtEpochMillis = null,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = null,
        summary = "贝果预告",
        isClosed = false,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = true,
        bookingState = BookingState.ACCEPTING,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    @Test
    fun editor_defaultsToNone_savesNoChannel() {
        var saved: GroupBuyActivityDraft? = null
        rule.setThemedContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchantProfile()),
                existing = null,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = { saved = it },
            )
        }

        rule.onNodeWithTag("activity_summary").performScrollTo().performTextInput("贝果预告")
        rule.onNodeWithTag("save_activity_button").performClick()

        val draft = requireNotNull(saved)
        assertThat(draft.channelEntryId).isNull()
        assertThat(draft.customEntry).isNull()
    }

    @Test
    fun editor_referenceEntry_savesReferencedChannelId() {
        var saved: GroupBuyActivityDraft? = null
        rule.setThemedContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchantProfile()),
                existing = null,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = { saved = it },
            )
        }

        rule.onNodeWithTag("activity_channel_mode_REFERENCED").performScrollTo().performClick()
        rule.onNodeWithTag("activity_channel_ref_ch-1").performScrollTo().performClick()
        rule.onNodeWithTag("activity_summary").performTextInput("贝果预告")
        rule.onNodeWithTag("save_activity_button").performClick()

        val draft = requireNotNull(saved)
        assertThat(draft.channelEntryId).isEqualTo("ch-1")
        assertThat(draft.customEntry).isNull()
    }

    @Test
    fun editor_customEntry_savesDedicatedEntry() {
        var saved: GroupBuyActivityDraft? = null
        rule.setThemedContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchantProfile()),
                existing = null,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = { saved = it },
            )
        }

        rule.onNodeWithTag("activity_channel_mode_CUSTOM").performScrollTo().performClick()
        rule.onNodeWithTag("activity_channel_custom_platform_MINI_PROGRAM").performScrollTo().performClick()
        rule.onNodeWithTag("activity_channel_custom_label").performTextInput("快团团")
        rule.onNodeWithTag("activity_channel_custom_target").performTextInput("tt://group/789")
        rule.onNodeWithTag("activity_summary").performTextInput("贝果预告")
        rule.onNodeWithTag("save_activity_button").performClick()

        val draft = requireNotNull(saved)
        assertThat(draft.channelEntryId).isNull()
        assertThat(draft.customEntry?.platform).isEqualTo(ChannelPlatform.MINI_PROGRAM)
        assertThat(draft.customEntry?.label).isEqualTo("快团团")
        assertThat(draft.customEntry?.rawTarget).isEqualTo("tt://group/789")
    }

    @Test
    fun editor_existingReferenceEchoesSelectedChannel() {
        val existing = activity("a-ref", channelEntryId = "ch-1")
        var saved: GroupBuyActivityDraft? = null
        rule.setThemedContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchantProfile()),
                existing = existing,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = { saved = it },
            )
        }

        rule.onNodeWithTag("activity_channel_mode_REFERENCED").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("activity_channel_ref_ch-1").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("save_activity_button").performClick()

        val draft = requireNotNull(saved)
        assertThat(draft.channelEntryId).isEqualTo("ch-1")
        assertThat(draft.customEntry).isNull()
    }

    @Test
    fun editor_existingCustomEchoesDedicatedEntry() {
        val existing = activity(
            id = "a-custom",
            customEntry = ActivityCustomEntry(
                platform = ChannelPlatform.MINI_PROGRAM,
                label = "快团团",
                rawTarget = "tt://group/789",
            ),
        )
        var saved: GroupBuyActivityDraft? = null
        rule.setThemedContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchantProfile()),
                existing = existing,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = { saved = it },
            )
        }

        rule.onNodeWithTag("activity_channel_mode_CUSTOM").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("activity_channel_custom_label").performTextClearance()
        rule.onNodeWithTag("activity_channel_custom_label").performTextInput("快团团")
        rule.onNodeWithTag("activity_channel_custom_target").performTextClearance()
        rule.onNodeWithTag("activity_channel_custom_target").performTextInput("tt://group/789")
        rule.onNodeWithTag("save_activity_button").performClick()

        val draft = requireNotNull(saved)
        assertThat(draft.channelEntryId).isNull()
        assertThat(draft.customEntry?.platform).isEqualTo(ChannelPlatform.MINI_PROGRAM)
        assertThat(draft.customEntry?.label).isEqualTo("快团团")
        assertThat(draft.customEntry?.rawTarget).isEqualTo("tt://group/789")
    }

    @Test
    fun card_withoutChannel_hidesJumpRow() {
        rule.setScrollableThemedContent {
            GroupBuysAndLeadsSection(
                activities = listOf(activity("a-none")),
                leads = emptyList(),
                merchants = listOf(merchantProfile()),
                zoneId = zone,
                nowEpochMillis = now,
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

        rule.onNodeWithTag("activity_channel_a-none").assertDoesNotExist()
    }

    @Test
    fun card_referencedMissingChannel_hidesJumpRow() {
        rule.setScrollableThemedContent {
            GroupBuysAndLeadsSection(
                activities = listOf(activity("a-gone", channelEntryId = "deleted-entry")),
                leads = emptyList(),
                merchants = listOf(merchantProfile()),
                zoneId = zone,
                nowEpochMillis = now,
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

        rule.onNodeWithTag("activity_channel_a-gone").assertDoesNotExist()
    }

    @Test
    fun card_customEntry_showsDedicatedEntryRow() {
        rule.setScrollableThemedContent {
            GroupBuysAndLeadsSection(
                activities = listOf(
                    activity(
                        id = "a-custom",
                        customEntry = ActivityCustomEntry(
                            platform = ChannelPlatform.MINI_PROGRAM,
                            label = "快团团",
                            rawTarget = "tt://group/789",
                        ),
                    ),
                ),
                leads = emptyList(),
                merchants = listOf(merchantProfile()),
                zoneId = zone,
                nowEpochMillis = now,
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

        rule.onNodeWithTag("activity_channel_a-custom").performScrollTo().assertIsDisplayed()
    }
}
