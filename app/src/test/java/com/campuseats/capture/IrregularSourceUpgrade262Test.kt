package com.campuseats.capture

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.DAY_MILLIS
import com.campuseats.parser.ParseMode
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.ActivityListSegment
import com.campuseats.storage.BookingState
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TimeSource
import com.campuseats.storage.WatchSource
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setThemedContent
import com.campuseats.ui.groupbuy.GroupBuysAndLeadsSection
import com.campuseats.ui.merchant.MerchantDetailScreen
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IrregularSourceUpgrade262Test {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = LocalDate.of(2026, 12, 13).atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
    private lateinit var db: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var watchSources: WatchSourceRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(now, zone)
        watchSources = WatchSourceRepository(db, clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun localPendingActivity(id: String, merchantId: String, createdAt: Long) = GroupBuyActivity(
        id = id,
        merchantId = merchantId,
        activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        channelEntryId = null,
        openAtEpochMillis = null,
        cutoffAtEpochMillis = null,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = null,
        summary = "明天下午团～",
        isClosed = false,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = false,
        bookingState = BookingState.UNKNOWN,
        timeSource = TimeSource.LOCAL_RULE,
        mealDateEpochDay = LocalDate.of(2026, 12, 14).toEpochDay(),
        createdAtEpochMillis = createdAt,
        updatedAtEpochMillis = createdAt,
    )

    private fun watchSource(
        id: String,
        merchantId: String,
        name: String,
        parseMode: ParseMode = ParseMode.LOCAL_ONLY,
    ) = WatchSource(
        id = id,
        merchantId = merchantId,
        sourceName = name,
        sourceType = WatchSourceType.GROUP_CHAT,
        enabled = true,
        triggerMode = TriggerMode.ANY_NOTIFICATION,
        parseMode = parseMode,
        createdAtEpochMillis = now - 10 * DAY_MILLIS,
    )

    @Test
    fun evaluator_gatesOnAiConfigured_7DayWindow_threshold2_andLocalOnly() {
        val localSource = watchSource("ws-1", "m-1", "卷满满群", ParseMode.LOCAL_ONLY)
        val hostedSource = watchSource("ws-2", "m-2", "幸福小院群", ParseMode.AI_HOSTED)
        val singleDropSource = watchSource("ws-3", "m-3", "规律群", ParseMode.LOCAL_ONLY)
        val activities = listOf(
            localPendingActivity("a-1", "m-1", now - 2 * DAY_MILLIS),
            localPendingActivity("a-2", "m-1", now - 1 * DAY_MILLIS),
            // 8 天前的记录不计入近 7 天窗口
            localPendingActivity("a-old", "m-3", now - 8 * DAY_MILLIS),
            localPendingActivity("a-recent", "m-3", now - 1 * DAY_MILLIS),
            // 已开启 AI 托管的来源不再提示
            localPendingActivity("a-h1", "m-2", now - 2 * DAY_MILLIS),
            localPendingActivity("a-h2", "m-2", now - 1 * DAY_MILLIS),
        )

        // 未配置大模型时返回空
        assertThat(
            IrregularSourceUpgradeEvaluator.evaluate(
                watchSources = listOf(localSource, hostedSource, singleDropSource),
                activities = activities,
                nowMillis = now,
                aiConfigured = false,
            ),
        ).isEmpty()

        // 已配置大模型：仅 localSource 达到近 7 天 >= 2 次
        val hints = IrregularSourceUpgradeEvaluator.evaluate(
            watchSources = listOf(localSource, hostedSource, singleDropSource),
            activities = activities,
            nowMillis = now,
            aiConfigured = true,
        )
        assertThat(hints.keys).containsExactly("ws-1")
        assertThat(hints["ws-1"]!!.recentPendingCount).isEqualTo(2)

        // 忽略后隐藏
        val afterDismiss = IrregularSourceUpgradeEvaluator.evaluate(
            watchSources = listOf(localSource),
            activities = activities,
            nowMillis = now,
            aiConfigured = true,
            dismissedSourceIds = setOf("ws-1"),
        )
        assertThat(afterDismiss).isEmpty()
    }

    @Test
    fun setParseMode_upgradesSingleSourceWithoutTouchingOthers() = runTest {
        val merchants = MerchantRepository(db, clock)
        val m1 = merchants.createMerchant(
            MerchantDraft(name = "卷满满", supplyMode = SupplyMode.CAMPUS_GROUP_MEAL, channels = emptyList()),
        )
        val m2 = merchants.createMerchant(
            MerchantDraft(name = "规律铺", supplyMode = SupplyMode.CAMPUS_GROUP_MEAL, channels = emptyList()),
        )
        val s1 = watchSources.save(
            merchantId = m1.merchant.id,
            sourceName = "卷满满群",
            sourceType = WatchSourceType.GROUP_CHAT,
            parseMode = ParseMode.LOCAL_ONLY,
        )
        val s2 = watchSources.save(
            merchantId = m2.merchant.id,
            sourceName = "规律群",
            sourceType = WatchSourceType.GROUP_CHAT,
            parseMode = ParseMode.LOCAL_ONLY,
        )

        watchSources.setParseMode(s1.id, ParseMode.AI_HOSTED)

        val all = watchSources.listEnabled().associateBy { it.id }
        assertThat(all[s1.id]!!.parseMode).isEqualTo(ParseMode.AI_HOSTED)
        assertThat(all[s2.id]!!.parseMode).isEqualTo(ParseMode.LOCAL_ONLY)
    }

    @Test
    fun pendingActivityCard_showsUpgradeHint_andSupportsEnableAndDismiss() {
        val merchant = TestFixtures.merchantProfile(id = "m-1", name = "卷满满")
        val source = watchSource("ws-1", "m-1", "卷满满群", ParseMode.LOCAL_ONLY)
        val pendingActivity = localPendingActivity("a-1", "m-1", now)
        val hint = IrregularSourceUpgradeHint(source, recentPendingCount = 2)
        var upgradedSource: WatchSource? = null

        composeRule.setThemedContent {
            var dismissed by remember { mutableStateOf(false) }
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(pendingActivity),
                    leads = emptyList(),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    initialSegment = ActivityListSegment.PENDING_VERIFICATION,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                    upgradeHintForActivity = { if (dismissed) null else hint },
                    onUpgradeSourceToAiHosted = { upgradedSource = it },
                    onDismissUpgradeHint = { dismissed = true },
                )
            }
        }

        composeRule.onNodeWithTag("activity_upgrade_hint_ws-1", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("upgrade_hint_enable_ws-1").performScrollTo().performClick()
        assertThat(upgradedSource).isEqualTo(source)

        composeRule.onNodeWithTag("upgrade_hint_dismiss_ws-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("activity_upgrade_hint_ws-1", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun merchantDetailSourceCard_showsUpgradeHint_andOneTapEnables() {
        val merchant = TestFixtures.merchantProfile(id = "m-1", name = "卷满满")
        val source = watchSource("ws-1", "m-1", "卷满满群", ParseMode.LOCAL_ONLY)
        val hint = IrregularSourceUpgradeHint(source, recentPendingCount = 3)
        var upgradedSource: WatchSource? = null

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = merchant,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                watchSources = listOf(source),
                irregularSourceHints = mapOf(source.id to hint),
                onUpgradeSourceToAiHosted = { upgradedSource = it },
            )
        }

        composeRule.onNodeWithTag("source_upgrade_hint_ws-1", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("upgrade_hint_enable_ws-1").performScrollTo().performClick()
        assertThat(upgradedSource).isEqualTo(source)
    }
}
