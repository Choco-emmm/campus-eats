package com.campuseats.ui.merchant

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.*
import com.campuseats.testutil.*
import com.campuseats.ui.CampusEatsApp
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmartConfigUiTest {
    private val ui = createComposeRule()
    private val resources = UiResourceLifecycleRule()
    private val temp = TemporaryFolder()
    @get:Rule val rules = uiTestRuleChain(resources, ui, temp)
    private val client = FakeL2ParserClient()
    private val secret = FakeSecretStore()
    private val clock = FakeClock(TestFixtures.DEFAULT_NOW_EPOCH_MILLIS)
    private val app by lazy {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val db = TestFixtures.newInMemoryDb(ApplicationProvider.getApplicationContext())
        resources.database = db
        resources.prefsScope = scope
        val prefs = UserPreferencesRepository(TestFixtures.newTestDataStore(temp.root, scope))
        AppContainer(clock, db, prefs, FakeExternalLaunchPort(), secretStoreOverride = secret, l2ClientOverride = client)
    }

    private fun openDetail(secondGroup: Boolean = false): String {
        val id = runBlocking {
            val merchant = app.merchantRepository.createMerchant(
                MerchantDraft(name = "小馆", supplyMode = SupplyMode.CAMPUS_GROUP_MEAL, channels = emptyList()),
            ).merchant
            app.watchSourceRepository.save(merchant.id, "午餐群", WatchSourceType.GROUP_CHAT)
            if (secondGroup) {
                clock.advanceByMillis(1) // 来源按创建时间升序展示，保证午餐群在前。
                app.watchSourceRepository.save(merchant.id, "晚餐群", WatchSourceType.GROUP_CHAT)
                app.merchantRepository.updateRuleNote(merchant.id, "每天开团")
                app.durableInboxRepository.enqueue(InboxEnqueueRequest("晚餐群", "eve", "周五开团", clock.nowEpochMillis()))
            }
            merchant.id
        }
        ui.setContent { CampusEatsApp(container = app) }
        ui.waitForTag("tab_MERCHANTS")
        ui.onNodeWithTag("tab_MERCHANTS").performClick()
        ui.waitForTag("merchant_card_$id")
        ui.onNodeWithTag("merchant_card_$id").performScrollTo().performClick()
        return id
    }

    private fun receive(count: Int) = runBlocking {
        repeat(count) {
            app.durableInboxRepository.enqueue(InboxEnqueueRequest("午餐群", "$it", "今日午餐$it", clock.nowEpochMillis()))
        }
    }

    @Test fun missingModelStillShowsLiveCountAndDismissibleGuidance() {
        val id = openDetail()
        ui.waitForTag(SmartConfigTags.ANALYZE)
        ui.onNodeWithTag(SmartConfigTags.ANALYZE).assertIsNotEnabled()
        ui.onNodeWithText("配置模型后可用").assertExists()
        ui.onNodeWithText("只要该群的关键开团消息能弹进系统通知栏", substring = true).assertExists()
        receive(5)
        ui.waitForText("近 7 天 5 条通知")
        ui.waitForTag(SmartConfigTags.IGNORE)
        ui.onNodeWithTag(SmartConfigTags.IGNORE).performScrollTo().assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.waitUntil(5_000) {
            ui.waitForIdle()
            ui.onAllNodesWithTag(SmartConfigTags.IGNORE).fetchSemanticsNodes().isEmpty()
        }
        ui.onNodeWithContentDescription("返回").performClick()
        ui.waitForTag("merchant_card_$id")
        ui.onNodeWithTag("merchant_card_$id").performScrollTo().performClick()
        ui.waitForText("近 7 天 5 条通知")
        ui.onNodeWithTag(SmartConfigTags.IGNORE).assertDoesNotExist()
    }

    @Test fun previewUsesChosenGroupAndSavesOnlyCheckedChanges() {
        runBlocking {
            app.preferencesRepository.updateL2Config("https://example.org", "model")
            secret.write("test")
        }
        client.response = Result.success("""{"ruleNote":"周五开团","addOpenKeywords":["开饭啦"],"addBlockKeywords":["广告推送"]}""")
        val merchantId = openDetail(secondGroup = true)
        receive(5)
        ui.waitForText("近 7 天 6 条通知")
        ui.onNodeWithText("晚餐群 · 1 条").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithTag(SmartConfigTags.ANALYZE).assertIsEnabled().performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForText("应用已选")
        assertThat(client.calls.single().text).doesNotContain("今日午餐")
        ui.onNodeWithText("每天开团 → 周五开团").assertIsOff().performScrollTo().performClick()
        ui.waitForText("广告推送").assertIsOn().performScrollTo().performClick()
        ui.onNodeWithText("应用已选").performClick()
        ui.waitForText("已应用 2 项智能配置")
        ui.waitForText("周五开团")
        val groups = runBlocking { app.watchSourceRepository.listForMerchant(merchantId) }
        val words = groups.single { it.sourceName == "晚餐群" }.keywordList
        assertThat(words.open).contains("开饭啦")
        assertThat(words.block).doesNotContain("广告推送")
        assertThat(groups.single { it.sourceName == "午餐群" }.keywordList.open).doesNotContain("开饭啦")
    }

    @Test fun localOnlySourcesWithHistoryHideLearnedRules() {
        val id = openDetail()
        runBlocking {
            app.merchantSuspectedRuleRepository.mergeCandidates(
                id,
                listOf(SuspectedRuleCandidate(SuspectedRuleCategory.COMMAND_NOISE, "周三不出摊")),
            )
        }
        receive(5)
        ui.waitForText("近 7 天 5 条通知")
        // 纯本地来源的历史不能展示成 AI 学习成果。
        ui.onNodeWithTag("detail_suspected_rules_section").assertDoesNotExist()
    }

    @Test fun guidanceAppearsAtCombinedThresholdAndAnalyzesLargerSecondGroup() {
        runBlocking {
            app.preferencesRepository.updateL2Config("https://example.org", "model")
            secret.write("test")
        }
        client.response = Result.success("""{"ruleNote":"周五开团"}""")
        openDetail(secondGroup = true) // 已收到 1 条晚餐群通知。
        val lunchCount = 2
        val dinnerCount = GUIDE_MIN_SAMPLES - lunchCount
        receive(lunchCount)
        runBlocking {
            repeat(dinnerCount - 2) {
                app.durableInboxRepository.enqueue(
                    InboxEnqueueRequest("晚餐群", "eve-$it", "今日晚餐$it", clock.nowEpochMillis()),
                )
            }
        }
        ui.waitForText("近 7 天 ${GUIDE_MIN_SAMPLES - 1} 条通知")
        ui.onNodeWithText("午餐群 · $lunchCount 条").assertExists()
        ui.onNodeWithText("晚餐群 · ${dinnerCount - 1} 条").assertExists()
        ui.onNodeWithTag(SmartConfigTags.IGNORE).assertDoesNotExist()
        ui.onNodeWithTag(SmartConfigTags.GUIDE_ANALYZE).assertDoesNotExist()

        runBlocking {
            app.durableInboxRepository.enqueue(
                InboxEnqueueRequest("晚餐群", "extra", "周五晚餐加场", clock.nowEpochMillis()),
            )
        }
        ui.waitForText("近 7 天 $GUIDE_MIN_SAMPLES 条通知")
        ui.onNodeWithText("晚餐群 · $dinnerCount 条").assertExists()
        ui.waitForTag(SmartConfigTags.GUIDE_ANALYZE).assertTextContains("晚餐群", substring = true)
            .performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForText("应用已选")
        assertThat(client.calls.single().text).contains("晚餐群")
        assertThat(client.calls.single().text).doesNotContain("午餐群")
    }

    @Test fun guidanceCountsSamplesAcrossGroupsAndIgnoresSeedBlockWords() {
        runBlocking {
            app.preferencesRepository.updateL2Config("https://example.org", "model")
            secret.write("test")
        }
        client.response = Result.success("""{"ruleNote":"周五开团"}""")
        val merchantId = openDetail(secondGroup = true)
        runBlocking {
            val lunch = app.watchSourceRepository.listForMerchant(merchantId).single { it.sourceName == "午餐群" }
            // 绑定新群时会把含内置屏蔽词的全局词表复制到来源上，不能因此挡住引导。
            app.watchSourceRepository.updateKeywordList(lunch.id, lunch.keywordList.copy(block = listOf("广告推送")))
            app.durableInboxRepository.enqueue(
                InboxEnqueueRequest("晚餐群", "extra", "周五晚餐加场", clock.nowEpochMillis()),
            )
        }
        receive(4)
        ui.waitForText("近 7 天 6 条通知")
        ui.waitForTag(SmartConfigTags.GUIDE_ANALYZE)
        ui.onNodeWithTag(SmartConfigTags.GUIDE_ANALYZE).performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForText("应用已选")
        // 2 条晚餐 + 4 条午餐：引导应指向样本更多的午餐群，而不是单一群各自满 5 条才出现。
        assertThat(client.calls.single().text).contains("午餐群")
        assertThat(client.calls.single().text.contains("晚餐群")).isFalse()
    }

    @Test fun guidanceCanStartAnalysisAndReportFailureWithoutSaving() {
        runBlocking {
            app.preferencesRepository.updateL2Config("https://example.org", "model")
            secret.write("test")
        }
        client.response = Result.success("无效格式")
        val id = openDetail()
        receive(5)
        ui.waitForTag(SmartConfigTags.GUIDE_ANALYZE)
        ui.onNodeWithTag(SmartConfigTags.GUIDE_ANALYZE).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForText("模型请求失败或返回格式无效，请重试")
        ui.onNodeWithText("应用已选").assertDoesNotExist()
        val merchant = runBlocking { app.merchantRepository.getMerchant(id)!!.merchant }
        assertThat(merchant.ruleNote).isNull()
        assertThat(merchant.bookingWindowRules).isEmpty()
    }
}
