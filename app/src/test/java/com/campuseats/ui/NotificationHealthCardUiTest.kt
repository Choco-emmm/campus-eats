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
import com.campuseats.notify.NotificationHealthRecord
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

    private fun statusOf(
        epochMillis: Long = 1_760_000_060_000L,
        sourceAppPackage: String = "com.tencent.mm",
        bodyLength: Int = 24,
        titlePresent: Boolean = true,
        bodyPresent: Boolean = true,
    ) = NotificationHealthStatus(
        records = listOf(
            NotificationHealthRecord(
                epochMillis = epochMillis,
                sourceAppPackage = sourceAppPackage,
                bodyLength = bodyLength,
                titlePresent = titlePresent,
                bodyPresent = bodyPresent,
            ),
        ),
    )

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
        composeRule.onNodeWithText("尚未收到通知；消息到达后这里会显示最近通知的元数据。")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("notify_health_warning").assertDoesNotExist()
        composeRule.onNodeWithTag("notify_health_clear_button").assertDoesNotExist()
    }

    @Test
    fun populatedWithFullContent_showsMetadataWithoutWarning() {
        mount(statusOf(bodyLength = 24))

        assertThat(composeRule.onAllNodesWithText("通知健康卡").fetchSemanticsNodes()).hasSize(1)
        composeRule.onNodeWithText("通知健康卡").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("来源：微信", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("正文长度：24 字 · 有正文", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("notify_health_warning").assertDoesNotExist()
    }

    @Test
    fun missingBody_showsHintPointingAtBothSystemSettings() {
        mount(
            statusOf(
                bodyLength = 0,
                titlePresent = true,
                bodyPresent = false,
            ),
        )

        composeRule.onNodeWithTag("notify_health_warning").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("通知显示消息详情", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("锁屏显示通知内容", substring = true).assertIsDisplayed()
    }

    @Test
    fun missingTitle_showsWarningAsWell() {
        mount(
            statusOf(
                bodyLength = 12,
                titlePresent = false,
                bodyPresent = true,
            ),
        )

        composeRule.onNodeWithTag("notify_health_warning").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun multipleRecords_listNewestFirst_withEarlierEntriesVisible() {
        val health = NotificationHealthStatus(
            records = listOf(
                NotificationHealthRecord(
                    epochMillis = 1_760_000_060_000L,
                    sourceAppPackage = "com.tencent.mm",
                    bodyLength = 24,
                    titlePresent = true,
                    bodyPresent = true,
                ),
                NotificationHealthRecord(
                    epochMillis = 1_760_000_000_000L,
                    sourceAppPackage = "com.koudai.weidian.buyer",
                    bodyLength = 0,
                    titlePresent = false,
                    bodyPresent = false,
                ),
            ),
        )
        mount(health)

        composeRule.onNodeWithText("来源：微信", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("来源：微店", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("正文长度：24 字 · 有正文", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("正文长度：0 字 · 无正文", substring = true).performScrollTo().assertIsDisplayed()
        // 最新一条内容完整，不触发黄色告警。
        composeRule.onNodeWithTag("notify_health_warning").assertDoesNotExist()
    }

    @Test
    fun clearButton_clearsCard_andOldDataDisappear() {
        var health by mutableStateOf(
            statusOf(bodyLength = 24),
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
        composeRule.onNodeWithText("尚未收到通知；消息到达后这里会显示最近通知的元数据。")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
