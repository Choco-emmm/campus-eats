package com.campuseats.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.campuseats.ui.home.ProfileTabBody
import com.campuseats.ui.settings.KeepAliveHintBar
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
class KeepAliveUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun settingsPageShowsTwoStepGuideWithLiveStatus() {
        var requested = false
        var refreshed = false

        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = false,
                batteryOptimizationIgnored = false,
                ignoredSources = emptyList(),
                customOpenKeywords = emptyList(),
                customIgnoreKeywords = emptyList(),
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                onBack = {},
                onOpenPermissionSettings = {},
                onRequestBatteryOptimization = { requested = true },
                onRefreshBatteryStatus = { refreshed = true },
                onRemoveIgnoredSource = {},
                onAddCustomOpenKeyword = {},
                onRemoveCustomOpenKeyword = {},
                onAddCustomIgnoreKeyword = {},
                onRemoveCustomIgnoreKeyword = {},
                onResetCustomKeywords = {},
                onClearAuditLogs = {},
            )
        }

        composeRule.onNodeWithTag("battery_step_one_status")
            .assertIsDisplayed()
        composeRule.onNodeWithText("① 不限制电池：待设置").assertIsDisplayed()
        composeRule.onNodeWithText("② 允许自启动：厂商系统（MIUI / ColorOS / EMUI 等）需在应用详情里手动打开自启动与后台运行。")
            .assertExists()

        composeRule.onNodeWithTag("battery_opt_button").performClick()
        composeRule.onNodeWithTag("battery_opt_refresh").performClick()
        assertThat(requested).isTrue()
        assertThat(refreshed).isTrue()
    }

    @Test
    fun profileShowsPendingBadge() {
        composeRule.setContent {
            ProfileTabBody(
                contentPadding = PaddingValues(0.dp),
                keepAlivePending = true,
                onOpenMerchants = {},
                onOpenBackup = {},
                onOpenNotifySettings = {},
                onOpenByokSettings = {},
            )
        }

        composeRule.onNodeWithText("后台保活待处理").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("profile_province").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun hintActionOpensSettings() {
        var opened = false

        composeRule.setContent { KeepAliveHintBar(onOpenSettings = { opened = true }) }

        composeRule.onNodeWithTag("keepalive_hint").assertIsDisplayed()
        composeRule.onNodeWithTag("keepalive_hint_action").performClick()
        assertThat(opened).isTrue()
    }
}
