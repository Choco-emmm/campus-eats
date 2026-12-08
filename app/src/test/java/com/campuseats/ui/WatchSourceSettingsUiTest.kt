package com.campuseats.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.WatchSource
import com.campuseats.ui.settings.NotifyCaptureSettingsScreen
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WatchSourceSettingsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val now = 1_760_000_000_000L

    private fun profile(id: String, name: String): MerchantProfile = MerchantProfile(
        merchant = Merchant(
            id = id,
            name = name,
            aliases = emptyList(),
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
            stance = MerchantStance.TO_EXPLORE,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        ),
        channels = listOf(
            ChannelEntry(
                id = "c-$id",
                merchantId = id,
                platform = ChannelPlatform.WECHAT_GROUP,
                label = "群接龙",
                rawTarget = "campus-eats://group/$id",
                isPreferred = true,
                createdAtEpochMillis = now,
            )
        ),
        groups = emptyList(),
    )

    private fun render(
        watchSources: List<WatchSource> = emptyList(),
        merchants: List<MerchantProfile> = emptyList(),
        alertsEnabled: Boolean = true,
        onToggleAlerts: (Boolean) -> Unit = {},
        onAdd: (String, String, WatchSourceType, List<String>) -> Unit = { _, _, _, _ -> },
        onRemove: (String) -> Unit = {},
    ) {
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = true,
                ignoredSources = emptyList(),
                watchSources = watchSources,
                merchants = merchants,
                captureAlertsEnabled = alertsEnabled,
                onToggleCaptureAlerts = onToggleAlerts,
                onAddWatchSource = onAdd,
                onRemoveWatchSource = onRemove,
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onClearAuditLogs = {},
            )
        }
    }

    @Test
    fun addsWatchSourceWithPickedMerchantAndType() {
        var added: Pair<Triple<String, String, WatchSourceType>, List<String>>? = null
        render(
            merchants = listOf(profile("m-1", "吐司店")),
            onAdd = { merchantId, name, type, keywords ->
                added = Triple(merchantId, name, type) to keywords
            },
        )

        composeRule.onNodeWithTag("watch_source_name").performScrollTo().performTextInput("吐司店团购群")
        composeRule.onNodeWithTag("watch_type_MERCHANT_DM").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_merchant_m-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_add").performScrollTo().performClick()

        assertThat(added?.first?.first).isEqualTo("m-1")
        assertThat(added?.first?.second).isEqualTo("吐司店团购群")
        assertThat(added?.first?.third).isEqualTo(WatchSourceType.MERCHANT_DM)
        assertThat(added?.second).isEmpty()
    }

    @Test
    fun addsWatchSourceWithIgnoredKeywordsAndShowsThem() {
        var added: Pair<Triple<String, String, WatchSourceType>, List<String>>? = null
        render(
            merchants = listOf(profile("m-1", "吐司店")),
            onAdd = { merchantId, name, type, keywords ->
                added = Triple(merchantId, name, type) to keywords
            },
        )

        composeRule.onNodeWithTag("watch_source_name").performScrollTo().performTextInput("吐司店团购群")
        composeRule.onNodeWithTag("watch_ignored_keywords").performScrollTo()
            .performTextInput("食堂通知，广告")
        composeRule.onNodeWithTag("watch_merchant_m-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_add").performScrollTo().performClick()

        assertThat(added?.second).containsExactly("食堂通知", "广告").inOrder()
    }

    @Test
    fun existingWatchSourceShowsKeywordsAndCanEditThem() {
        val target = WatchSource(
            id = "w-2",
            merchantId = "m-1",
            sourceName = "吐司店团购群",
            sourceType = WatchSourceType.GROUP_CHAT,
            enabled = true,
            ignoredKeywords = listOf("食堂通知"),
            createdAtEpochMillis = now,
        )
        var updated: Pair<String, List<String>>? = null
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = true,
                ignoredSources = emptyList(),
                watchSources = listOf(target),
                merchants = listOf(profile("m-1", "吐司店")),
                onUpdateWatchKeywords = { id, keywords -> updated = id to keywords },
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onClearAuditLogs = {},
            )
        }

        composeRule.onNodeWithText("屏蔽词：食堂通知").performScrollTo()
        composeRule.onNodeWithTag("watch_keywords_${"w-2".hashCode()}").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_keywords_input").performTextReplacement("食堂通知，外卖红包")
        composeRule.onNodeWithTag("watch_keywords_save").performClick()

        assertThat(updated?.first).isEqualTo("w-2")
        assertThat(updated?.second).containsExactly("食堂通知", "外卖红包").inOrder()
    }

    @Test
    fun existingWatchSourceCanBeRemovedFromSettings() {
        val target = WatchSource(
            id = "w-1",
            merchantId = "m-1",
            sourceName = "吐司店团购群",
            sourceType = WatchSourceType.GROUP_CHAT,
            enabled = true,
            createdAtEpochMillis = now,
        )
        var removed: String? = null
        render(watchSources = listOf(target), merchants = listOf(profile("m-1", "吐司店")), onRemove = { removed = it })

        composeRule.onNodeWithText("吐司店团购群").performScrollTo()
        composeRule.onNodeWithTag("watch_remove_${"w-1".hashCode()}").performScrollTo().performClick()

        assertThat(removed).isEqualTo("w-1")
    }

    @Test
    fun alertsSwitchReflectsAndTogglesPreference() {
        var enabled: Boolean? = null
        render(alertsEnabled = true, onToggleAlerts = { enabled = it })

        composeRule.onNodeWithTag("capture_alerts_switch").performScrollTo().performClick()

        assertThat(enabled).isFalse()
    }
}
