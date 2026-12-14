package com.campuseats.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.CaptureLeadStatus
import com.campuseats.storage.LeadSlot
import com.campuseats.ui.groupbuy.GroupBuysAndLeadsSection
import com.campuseats.ui.settings.NotifyCaptureSettingsScreen
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MuteUnboundGroupUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L
    private val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

    private fun pendingLead(id: String) = CaptureLead(
        id = id,
        source = CaptureLeadSource.NOTIFICATION,
        rawText = "明天 12:00 开团下单",
        imageUri = null,
        merchantId = null,
        candidateMerchantName = null,
        status = CaptureLeadStatus.PENDING,
        slots = listOf(LeadSlot(today.toEpochDay())),
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    @Test
    fun muteGroupButton_invokesMuteCallbackWithSourceName() {
        var muted: String? = null
        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = listOf(pendingLead("l-1")),
                    merchants = emptyList(),
                    zoneId = zone,
                    nowEpochMillis = now,
                    leadSourceNames = mapOf("l-1" to "夜宵拼团群"),
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                    onMuteGroup = { muted = it },
                )
            }
        }

        composeRule.onNodeWithTag("lead_mute_group_0").performScrollTo().performClick()
        assertThat(muted).isEqualTo("夜宵拼团群")
    }

    @Test
    fun repeatedDiscards_showDenoiseHintWithMuteAndLexiconActions() {
        var muted: String? = null
        var openedLexicon = false
        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = listOf(pendingLead("l-1")),
                    merchants = emptyList(),
                    zoneId = zone,
                    nowEpochMillis = now,
                    leadSourceNames = mapOf("l-1" to "夜宵拼团群"),
                    discardCountsBySource = mapOf("夜宵拼团群" to 2),
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                    onMuteGroup = { muted = it },
                    onOpenKeywordLexicon = { openedLexicon = true },
                )
            }
        }

        composeRule.onNodeWithTag("lead_denoise_hint_0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("lead_mute_hint_0").performClick()
        assertThat(muted).isEqualTo("夜宵拼团群")
        composeRule.onNodeWithTag("lead_lexicon_hint_0").performClick()
        assertThat(openedLexicon).isTrue()
    }

    @Test
    fun singleDiscard_doesNotShowDenoiseHint() {
        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = listOf(pendingLead("l-1")),
                    merchants = emptyList(),
                    zoneId = zone,
                    nowEpochMillis = now,
                    leadSourceNames = mapOf("l-1" to "夜宵拼团群"),
                    discardCountsBySource = mapOf("夜宵拼团群" to 1),
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                )
            }
        }

        composeRule.onNodeWithTag("lead_denoise_hint_0").assertDoesNotExist()
    }

    @Test
    fun settings_listsMutedGroups_andRestoresThroughCallback() {
        var restored: String? = null
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = false,
                ignoredSources = emptyList(),
                mutedUnboundGroups = listOf("夜宵拼团群"),
                auditLogs = emptyList(),
                zoneId = zone,
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onUnmuteUnboundGroup = { restored = it },
                onClearAuditLogs = {},
            )
        }

        composeRule.onNodeWithText("已屏蔽的未绑定群").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("restore_muted_group_${"夜宵拼团群".hashCode()}")
            .performScrollTo()
            .performClick()
        assertThat(restored).isEqualTo("夜宵拼团群")
    }
}
