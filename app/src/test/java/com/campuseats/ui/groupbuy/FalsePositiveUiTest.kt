package com.campuseats.ui.groupbuy

import androidx.compose.material3.*
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.*
import com.campuseats.testutil.*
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
class FalsePositiveUiTest {
    private val ui = createComposeRule()
    private val resources = UiResourceLifecycleRule()
    private val temp = TemporaryFolder()
    @get:Rule val rules = uiTestRuleChain(resources, ui, temp)
    private val client = FakeL2ParserClient(Result.success("""{"addBlockKeywords":["外卖柜"]}"""))
    private val secret = FakeSecretStore()
    private val clock = FakeClock(TestFixtures.DEFAULT_NOW_EPOCH_MILLIS)
    private val app by lazy {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val db = TestFixtures.newInMemoryDb(ApplicationProvider.getApplicationContext())
        resources.database = db
        resources.prefsScope = scope
        val prefs = UserPreferencesRepository(TestFixtures.newTestDataStore(temp.root, scope), clock)
        AppContainer(clock, db, prefs, FakeExternalLaunchPort(), secretStoreOverride = secret, l2ClientOverride = client)
    }

    private fun delete(configured: Boolean): String {
        val activity = runBlocking {
            if (configured) {
                app.preferencesRepository.updateL2Config("https://example.org", "model")
                secret.write("test")
            }
            val id = app.merchantRepository.createMerchant(
                MerchantDraft(name = "小馆", supplyMode = SupplyMode.CAMPUS_GROUP_MEAL, channels = emptyList()),
            ).merchant.id
            app.watchSourceRepository.save(id, "午餐群", WatchSourceType.GROUP_CHAT)
            app.watchSourceRepository.save(id, "晚餐群", WatchSourceType.GROUP_CHAT)
            val saved = app.groupBuyRepository.upsert(
                GroupBuyActivityDraft(merchantId = id, autoCaptured = true, timeSource = TimeSource.LOCAL_RULE),
            )
            app.captureAuditLogRepository.record(
                null, null, "晚餐群", "外卖柜下单 13812345678", "AutoPromoted", false,
                activityId = saved.id, hitKeyword = "下单",
            )
            saved
        }
        ui.setThemedContent {
            val host = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            val remove = activityDeletionHandler(app, host, emptyMap(), {}, {})
            Button(onClick = { scope.launch { remove(activity) {} } }) { Text("删除") }
            SnackbarHost(host)
        }
        ui.onNodeWithText("删除").performClick()
        ui.waitForText("不再捕获同类")
        ui.onNodeWithText("已删除（由「下单」触发）", substring = true).assertExists()
        if (configured) ui.onNodeWithText("点击将把脱敏群名、消息和近期开团摘要发给 AI", substring = true).assertExists()
        assertThat(client.callCount).isEqualTo(0)
        ui.onNodeWithText("不再捕获同类").performClick()
        ui.waitForText("屏蔽词")
        return activity.merchantId
    }

    @Test fun manualBlockWorksWithoutCredentialsOnTheExactGroup() {
        val id = delete(false)
        ui.onNode(hasSetTextAction()).performTextInput("取餐码")
        ui.onNodeWithText("添加屏蔽词").performScrollTo().performClick()
        ui.waitForText("已为「晚餐群」添加屏蔽词")
        val groups = runBlocking { app.watchSourceRepository.listForMerchant(id) }
        assertThat(groups.single { it.sourceName == "晚餐群" }.keywordList.block).contains("取餐码")
        assertThat(groups.single { it.sourceName == "午餐群" }.keywordList.block).isEmpty()
        assertThat(client.callCount).isEqualTo(0)
    }

    @Test fun recommendationRequiresUserAction() {
        delete(true)
        ui.waitForText("+ 屏蔽「外卖柜」")
        assertThat(client.callCount).isEqualTo(1)
        ui.onNodeWithText("13812345678", substring = true).assertDoesNotExist()
        ui.onNodeWithText("+ 屏蔽「外卖柜」").performScrollTo().performClick()
        ui.waitForText("已为「晚餐群」添加屏蔽词")
    }
}
