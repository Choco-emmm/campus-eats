package com.campuseats.ui.merchant

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.campuseats.parser.ParseMode
import com.campuseats.parser.TriggerAttachmentKind
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.WatchSource
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.scrollAndClickTag
import com.campuseats.testutil.setThemedContent
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 商家详情来源编辑：在条件配置里取消全部勾选后，来源进入「暂不解析」态并在卡片上可见提示。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceTriggerConfigUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val profile = TestFixtures.merchantProfile(id = "m-1", name = "栗子面包团")

    private var submittedMode: TriggerMode? = null
    private var submittedParse: ParseMode? = null
    private var submittedAtAll: Boolean? = null
    private var submittedSenders: List<String>? = null
    private var submittedAttachments: List<TriggerAttachmentKind>? = null
    private var submittedKeywords: List<String>? = null

    private fun source(active: Boolean) = WatchSource(
        id = "ws-1",
        merchantId = "m-1",
        sourceName = "午团群",
        sourceType = WatchSourceType.GROUP_CHAT,
        enabled = true,
        triggerMode = TriggerMode.CONDITIONAL,
        parseMode = ParseMode.AI_HOSTED,
        triggerAtAll = false,
        triggerSenders = emptyList(),
        triggerAttachments = emptyList(),
        triggerKeywords = if (active) listOf("开团") else emptyList(),
        createdAtEpochMillis = 1L,
    )

    @Test
    fun deselectingAllConditions_submitsEmptyConditionPausedConfig() {
        mount(source(active = true))

        composeRule.scrollAndClickTag("detail_source_card_0")
        composeRule.onNodeWithTag("detail_source_edit_keywords").performTextReplacement("")
        composeRule.onNodeWithTag("detail_source_edit_save").performClick()
        composeRule.waitForIdle()

        // 取消全部勾选后提交：条件集合为空，仍按条件触发，进入暂不解析态。
        assertThat(submittedMode).isEqualTo(TriggerMode.CONDITIONAL)
        assertThat(submittedParse).isEqualTo(ParseMode.AI_HOSTED)
        assertThat(submittedAtAll).isFalse()
        assertThat(submittedSenders).isEmpty()
        assertThat(submittedAttachments).isEmpty()
        assertThat(submittedKeywords).isEmpty()
    }

    @Test
    fun emptyConditionSource_showsPausedParseBadgeInDetailCard() {
        mount(source(active = false))
        composeRule.onNodeWithText("未设置触发条件 · 暂不解析").assertExists()
    }

    private fun mount(src: WatchSource) {
        submittedMode = null
        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                watchSources = listOf(src),
                pickupPoints = emptyList(),
                onUpdateWatchSource = { _, _, _, _ -> },
                onAddPickupPoint = { null },
                onUpdateWatchTriggerConfig = { _, mode, parse, atAll, senders, attachments, keywords ->
                    submittedMode = mode
                    submittedParse = parse
                    submittedAtAll = atAll
                    submittedSenders = senders
                    submittedAttachments = attachments
                    submittedKeywords = keywords
                },
            )
        }
    }
}
