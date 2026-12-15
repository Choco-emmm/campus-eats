package com.campuseats.ui.eat

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.core.NetworkAvailabilityPort
import com.campuseats.recommend.CandidateBucket
import com.campuseats.recommend.DailyRecommendationResult
import com.campuseats.recommend.RecommendSlot
import com.campuseats.recommend.RecommendedMerchant
import com.campuseats.recommend.RecommendationSource
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.FakeL2Transport
import com.campuseats.testutil.FakeSecretStore
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.setScrollableThemedContent
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.testutil.waitForNode
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DailyRecommendationHostIntegrationTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var prefsScope: CoroutineScope
    private lateinit var fakeLaunch: FakeExternalLaunchPort
    private lateinit var secretStore: FakeSecretStore
    private lateinit var transport: FakeL2Transport

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = TestFixtures.newInMemoryDb(context)
        clock = FakeClock()
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        fakeLaunch = FakeExternalLaunchPort()
        secretStore = FakeSecretStore()
        transport = FakeL2Transport()
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope
    }

    private fun buildContainer(online: Boolean, configureByok: Boolean): AppContainer {
        val dataStore = TestFixtures.newTestDataStore(tempFolder.newFolder("eat_prefs"), prefsScope)
        val container = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = UserPreferencesRepository(dataStore),
            externalLaunchPort = fakeLaunch,
            secretStoreOverride = secretStore,
            l2TransportOverride = transport,
            networkAvailabilityPort = object : NetworkAvailabilityPort {
                override fun isOnline(): Boolean = online
            },
        )
        runBlocking {
            if (configureByok) {
                container.preferencesRepository.updateL2Config("https://api.example.com/v1", "demo-model")
                secretStore.write("sk-test-key")
            }
            val profile = container.merchantRepository.createMerchant(
                MerchantDraft(
                    name = "麻辣香锅",
                    supplyMode = SupplyMode.DELIVERY,
                    stance = MerchantStance.TO_EXPLORE,
                    channels = listOf(
                        ChannelEntryDraft(
                            platform = ChannelPlatform.MEITUAN,
                            label = "麻辣香锅",
                            rawTarget = "https://dpurl.cn/malaxiangguo",
                            isPreferred = true,
                        ),
                    ),
                ),
            )
            // 预置一次手动 AI 成功快照：模拟跨进程重建后从 DataStore 回看。
            val item = RecommendedMerchant(
                profile = profile,
                slot = RecommendSlot.SAFE,
                badge = "稳妥复购",
                reason = "回购辣香锅",
                bucket = CandidateBucket.SAFE,
            )
            container.lastAiRecommendationStore.saveSuccess(
                "想吃香锅",
                null,
                DailyRecommendationResult(listOf(item), RecommendationSource.AI, null),
            )
        }
        return container
    }

    private fun aiResponseBody(vararg entries: String): Result<String> {
        val picks = entries.toList().chunked(3).map { (code, slot, reason) ->
            mapOf("code" to code, "slot" to slot, "reason" to reason)
        }
        val content = Json.encodeToString(picks)
        val body = Json.encodeToString(
            mapOf("choices" to listOf(mapOf("message" to mapOf("content" to content)))),
        )
        return Result.success(body)
    }

    @Test
    fun configuredOnline_recallsPersistedSnapshotAndTracksOutboundRequests() {
        val container = buildContainer(online = true, configureByok = true)
        transport.response = aiResponseBody("M1", "SAFE", "回购辣香锅")

        composeRule.setScrollableThemedContent {
            val host = rememberDailyRecommendationHost(container)
            DailyRecommendationSection(
                coordinator = host.coordinator,
                activeStatuses = host.activeStatuses,
                onOpenProfile = {},
                onMerchantClick = {},
                zoneId = container.clock.zoneId(),
            )
        }

        // 自动加载触发外发模型请求；预置回看快照在重建后仍可见。
        composeRule.waitUntil(timeoutMillis = 10_000L) { transport.callCount >= 1 }
        composeRule.waitForNode(hasTestTag("eat_last_ai_block"), timeoutMillis = 10_000L)
        composeRule.onNodeWithTag("eat_last_ai_block").assertIsDisplayed()
        composeRule.onNodeWithText("需求：想吃香锅").assertExists()
        composeRule.onNodeWithTag("eat_last_ai_time").assertIsDisplayed()

        // 发送箭头提交单次需求：新增一次外发请求并携带本次需求。
        val callsBeforeSubmit = transport.callCount
        composeRule.onNodeWithTag("eat_oneshot_input").performTextInput("加个轻食")
        composeRule.waitForNode(hasTestTag("eat_oneshot_submit") and isEnabled())
        composeRule.onNodeWithTag("eat_oneshot_submit").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            transport.requests.any { it.userText.contains("加个轻食") }
        }
        assertThat(transport.callCount).isGreaterThan(callsBeforeSubmit)

        // 失败降级本地：回看块保留，不被空态替换。
        composeRule.waitForNode(hasTestTag("eat_ai_request_button") and isEnabled())
        val callsBeforeFailure = transport.callCount
        transport.response = Result.failure(IllegalStateException("网关 500"))
        composeRule.onNodeWithTag("eat_ai_request_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 10_000L) { transport.callCount > callsBeforeFailure }
        composeRule.waitForNode(hasTestTag("eat_ai_request_button") and isEnabled())
        composeRule.onNodeWithTag("eat_last_ai_block").assertIsDisplayed()
        composeRule.onNodeWithTag("eat_last_ai_demand").assertIsDisplayed()
    }

    @Test
    fun notConfigured_showsLocalRefreshWithoutAnyTransportCall() {
        val container = buildContainer(online = false, configureByok = false)

        composeRule.setScrollableThemedContent {
            val host = rememberDailyRecommendationHost(container)
            DailyRecommendationSection(
                coordinator = host.coordinator,
                activeStatuses = host.activeStatuses,
                onOpenProfile = {},
                onMerchantClick = {},
                zoneId = container.clock.zoneId(),
            )
        }

        composeRule.waitForNode(hasTestTag("eat_local_flip_button") and isEnabled())
        composeRule.onNodeWithTag("eat_local_flip_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("换一批（本地）").assertExists()
        composeRule.onNodeWithTag("eat_ai_request_button").assertDoesNotExist()
        assertThat(transport.callCount).isEqualTo(0)

        composeRule.onNodeWithTag("eat_local_flip_button").performClick()
        composeRule.waitForIdle()
        assertThat(transport.callCount).isEqualTo(0)
    }
}
