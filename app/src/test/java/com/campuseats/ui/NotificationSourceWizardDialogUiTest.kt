package com.campuseats.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.notify.ActiveNotificationSourceItem
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupListSourceDraft
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.waitForText
import com.campuseats.ui.merchant.NotificationSourceWizardDialog
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationSourceWizardDialogUiTest {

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
            ),
        ),
        groups = emptyList(),
    )

    private fun candidates() = listOf(
        ActiveNotificationSourceItem("一号食堂团购群", "微信", now),
        ActiveNotificationSourceItem("二号食堂团购群", "企业微信", now - 60_000),
    )

    private fun mount(
        drafts: MutableList<GroupListSourceDraft>,
        candidates: List<ActiveNotificationSourceItem> = candidates(),
        merchants: List<MerchantProfile> = listOf(profile("merchant-1", "老面包子铺")),
    ) {
        composeRule.setContent {
            NotificationSourceWizardDialog(
                candidates = candidates,
                merchants = merchants,
                zoneId = ZoneId.of("Asia/Shanghai"),
                onQuickCreateMerchant = null,
                onConfirm = { drafts.addAll(it) },
                onDismiss = {},
                onOpenScreenshotImport = {},
            )
        }
    }

    @Test
    fun availableCandidates_explainWhichSourcesAreHidden() {
        mount(mutableListOf())

        composeRule.onNodeWithText("已绑定或已屏蔽的来源不会显示在此列表中").assertIsDisplayed()
    }

    @Test
    fun noCandidates_explainsFilteringAndOffersManagementAndScreenshotImport() {
        mount(mutableListOf(), candidates = emptyList())

        composeRule.onNodeWithText("当前没有可新建的来源", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("已绑定或已屏蔽的来源不会显示在此列表中").assertIsDisplayed()
        composeRule.onNodeWithText("去「发团来源」列表管理已有来源", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("上传微信群列表截图导入", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("wizard_screenshot_import").assertIsDisplayed()
    }

    @Test
    fun selectedRowWithMerchant_buildsBoundDraft() {
        val drafts = mutableListOf<GroupListSourceDraft>()
        mount(drafts)

        // 只保留第一行，第二行取消勾选。
        composeRule.onNodeWithTag("wizard_row_1").performScrollTo().performClick()
        composeRule.onNodeWithTag("wizard_merchant_0_chip_merchant-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("wizard_confirm").performClick()
        composeRule.waitForIdle()

        assertThat(drafts).hasSize(1)
        assertThat(drafts.first().merchantId).isEqualTo("merchant-1")
        assertThat(drafts.first().sourceName).isEqualTo("一号食堂团购群")
    }

    @Test
    fun unselectedRow_isNotIncludedInBatch() {
        val drafts = mutableListOf<GroupListSourceDraft>()
        mount(drafts)

        composeRule.onNodeWithTag("wizard_row_1").performScrollTo().performClick()
        composeRule.onNodeWithTag("wizard_merchant_0_chip_merchant-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("wizard_confirm").performClick()
        composeRule.waitForIdle()

        assertThat(drafts.none { it.sourceName == "二号食堂团购群" }).isTrue()
    }

    @Test
    fun noSelectedRow_showsError_andDoesNotConfirm() {
        val drafts = mutableListOf<GroupListSourceDraft>()
        mount(drafts)

        composeRule.onNodeWithTag("wizard_row_0").performScrollTo().performClick()
        composeRule.onNodeWithTag("wizard_row_1").performScrollTo().performClick()
        composeRule.onNodeWithTag("wizard_confirm").performClick()
        composeRule.waitForIdle()

        composeRule.waitForText("请至少勾选一个会话").assertIsDisplayed()
        assertThat(drafts).isEmpty()
    }

    @Test
    fun selectedRowWithoutMerchant_showsError_andDoesNotConfirm() {
        val drafts = mutableListOf<GroupListSourceDraft>()
        mount(drafts)

        // 第一行保持勾选，但不归属商家。
        composeRule.onNodeWithTag("wizard_row_1").performScrollTo().performClick()
        composeRule.onNodeWithTag("wizard_confirm").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("请为勾选的会话选择归属商家", substring = true).assertIsDisplayed()
        assertThat(drafts).isEmpty()
    }

    @Test
    fun privacy_messageBodyIsNeverRendered() {
        val drafts = mutableListOf<GroupListSourceDraft>()
        mount(drafts)

        // 候选模型只携带群名 / 来源 / 时间；聊天正文不出现在向导界面。
        composeRule.onNodeWithText("明天 11:40 开团").assertDoesNotExist()
        composeRule.onNodeWithText("一号食堂团购群").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("二号食堂团购群").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun screenshotImportEntry_isPresentAlongsideBatchCreate() {
        val drafts = mutableListOf<GroupListSourceDraft>()
        mount(drafts)

        composeRule.onNodeWithTag("wizard_screenshot_import").assertIsDisplayed()
        composeRule.onNodeWithTag("wizard_confirm").assertIsDisplayed()
    }
}
