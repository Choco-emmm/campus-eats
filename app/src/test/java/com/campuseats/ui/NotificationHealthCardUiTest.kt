package com.campuseats.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.notify.NotificationHealthStatus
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
class NotificationHealthCardUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun mount(
        health: NotificationHealthStatus,
        onClear: () -> Unit = {},
    ) {
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = false,
                ignoredSources = emptyList(),
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                notifyGuideSeen = true,
                notificationHealth = health,
                onClearNotificationHealth = onClear,
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onClearAuditLogs = {},
            )
        }
    }

    @Test
    fun emptyState_showsPlaceholderWithoutWarningOrClearButton() {
        mount(NotificationHealthStatus.EMPTY)

        assertThat(composeRule.onAllNodesWithText("通知健康卡").fetchSemanticsNodes()).hasSize(1)
        composeRule.onNodeWithText("通知健康卡").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("尚未收到通知；消息到达后这里会显示最近一条通知的元数据。")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("notify_health_warning").assertDoesNotExist()
        composeRule.onNodeWithTag("notify_health_clear_button").assertDoesNotExist()
    }

    @Test
    fun populatedWithFullContent_showsMetadataWithoutWarning() {
        val health = NotificationHealthStatus(
            lastNotifiedEpochMillis = 1_760_000_060_000L,
            sourceAppPackage = "com.tencent.mm",
            bodyLength = 24,
            titlePresent = true,
            bodyPresent = true,
        )
        mount(health)

        assertThat(composeRule.onAllNodesWithText("通知健康卡").fetchSemanticsNodes()).hasSize(1)
        composeRule.onNodeWithText("通知健康卡").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("来源：微信", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("正文长度：24 字 · 有正文", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("notify_health_warning").assertDoesNotExist()
    }

    @Test
    fun missingBody_showsHintPointingAtBothSystemSettings() {
        val health = NotificationHealthStatus(
            lastNotifiedEpochMillis = 1_760_000_060_000L,
            sourceAppPackage = "com.tencent.mm",
            bodyLength = 0,
            titlePresent = true,
            bodyPresent = false,
        )
        mount(health)

        composeRule.onNodeWithTag("notify_health_warning").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("通知显示消息详情", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("锁屏显示通知内容", substring = true).assertIsDisplayed()
    }

    @Test
    fun missingTitle_showsWarningAsWell() {
        val health = NotificationHealthStatus(
            lastNotifiedEpochMillis = 1_760_000_060_000L,
            sourceAppPackage = "com.tencent.mm",
            bodyLength = 12,
            titlePresent = false,
            bodyPresent = true,
        )
        mount(health)

        composeRule.onNodeWithTag("notify_health_warning").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun clearButton_clearsCard_andOldDataDisappear() {
        var health by mutableStateOf(
            NotificationHealthStatus(
                lastNotifiedEpochMillis = 1_760_000_060_000L,
                sourceAppPackage = "com.tencent.mm",
                bodyLength = 24,
                titlePresent = true,
                bodyPresent = true,
            )
        )
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = false,
                ignoredSources = emptyList(),
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                notifyGuideSeen = true,
                notificationHealth = health,
                onClearNotificationHealth = { health = NotificationHealthStatus.EMPTY },
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onClearAuditLogs = {},
            )
        }

        composeRule.onNodeWithTag("notify_health_clear_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertThat(health.isEmpty).isTrue()

        composeRule.onNodeWithText("来源：微信", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("正文长度：24 字 · 有正文", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("尚未收到通知；消息到达后这里会显示最近一条通知的元数据。")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
