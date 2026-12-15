package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.notify.HostedBatchMessage
import com.campuseats.notify.HostedBatchRequest
import com.campuseats.parser.ParseMode
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.CaptureAuditLogRepository
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.HostedRerunMarker
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.FakeOcrEngine
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HostedRetryFallbackTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val dec14 = LocalDate.of(2026, 12, 14)
    private lateinit var db: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var auditRepository: CaptureAuditLogRepository
    private lateinit var preferences: UserPreferencesRepository
    private val prefsScope = TestScope(UnconfinedTestDispatcher())

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun epochMillis(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(epochMillis(dec14, 12, 0), zone)
        merchants = MerchantRepository(db, clock)
        groupBuys = GroupBuyRepository(db, clock)
        leads = CaptureLeadRepository(db, clock, groupBuys)
        watchSources = WatchSourceRepository(db, clock)
        auditRepository = CaptureAuditLogRepository(db, clock)
        val dataStore = TestFixtures.newTestDataStore(
            directory = tempFolder.newFolder("prefs"),
            scope = prefsScope,
        )
        preferences = UserPreferencesRepository(dataStore, clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedHostedMerchant(
        name: String,
        supplyMode: SupplyMode = SupplyMode.DELIVERY,
    ): String {
        val profile = merchants.createMerchant(
            MerchantDraft(name = name, supplyMode = supplyMode, channels = emptyList()),
        )
        watchSources.save(
            merchantId = profile.merchant.id,
            sourceName = "${name}群",
            sourceType = WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.AI_HOSTED,
        )
        return profile.merchant.id
    }

    private fun newService(l2: FakeL2ParserClient) = GroupBuyCaptureService(
        ocrEngine = FakeOcrEngine(),
        merchants = merchants,
        leadRepository = leads,
        groupBuyRepository = groupBuys,
        clock = clock,
        watchSources = watchSources,
        l2Client = l2,
        hostedRerunStore = preferences,
    )

    private fun hostedRequest(sourceKey: String, text: String) = HostedBatchRequest(
        sourceKey = sourceKey,
        current = listOf(
            HostedBatchMessage("m1", text, clock.nowEpochMillis(), null, false),
        ),
        history = emptyList(),
    )

    @Test
    fun secondAttempt_success_landsNormallyWithoutRerunMarker() = runTest {
        val merchantId = seedHostedMerchant("雪媚娘小铺")
        val successJson = """
            {"actions":[{"action":"CREATE","supplyMode":"DELIVERY",
              "cutoffAt":"2026-12-15 20:30","summary":"线上团","confidence":"HIGH"}]}
        """.trimIndent()
        val l2 = FakeL2ParserClient(
            script = listOf(
                Result.failure(SocketTimeoutException("read timed out")),
                Result.success(successJson),
            ),
        )
        val service = newService(l2)

        val outcome = service.ingestHostedBatch(
            hostedRequest("雪媚娘小铺群", "雪媚娘小铺：明天 20:30 截单"),
        )

        assertThat(l2.callCount).isEqualTo(2)
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activities = groupBuys.observeActivities().first()
        assertThat(activities.map { it.merchantId }).contains(merchantId)
        assertThat(preferences.getHostedRerun(activities.first().id)).isNull()
        assertThat(preferences.observeHostedReruns().first()).isEmpty()
    }

    @Test
    fun allAttemptsFail_fallsBackToHardenedLocalRuleAndPersistsMarker() = runTest {
        val merchantId = seedHostedMerchant("雪媚娘小铺")
        groupBuys.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchantId,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                openAtEpochMillis = epochMillis(dec14, 10, 0),
                cutoffAtEpochMillis = epochMillis(dec14, 23, 0),
                summary = "线上团",
            ),
        )
        val l2 = FakeL2ParserClient(
            script = listOf(
                Result.failure(SocketTimeoutException("read timed out")),
                Result.failure(SocketTimeoutException("connection closed")),
                Result.failure(SocketTimeoutException("timeout")),
            ),
        )
        val service = newService(l2)

        val outcome = service.ingestHostedBatch(
            hostedRequest("雪媚娘小铺群", "雪媚娘小铺：今晚 20:30 截单啦"),
        )

        assertThat(l2.callCount).isEqualTo(3)
        // 加固后的本地规则把未来截单预告更新到进行中线上活动，绝不产生停接线索。
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.CutoffUpdated::class.java)
        val updated = (outcome as GroupBuyCaptureOutcome.CutoffUpdated).activity
        assertThat(updated.cutoffAtEpochMillis).isEqualTo(epochMillis(dec14, 20, 30))
        assertThat(updated.isClosed).isFalse()
        assertThat(leads.observePendingLeads().first()).isEmpty()

        val marker = preferences.getHostedRerun(updated.id)
        assertThat(marker).isNotNull()
        assertThat(marker!!.sourceKey).isEqualTo("雪媚娘小铺群")
        assertThat(marker.sourceName).isEqualTo("雪媚娘小铺群")
        assertThat(marker.rawBatchText).contains("今晚 20:30 截单啦")
        assertThat(marker.capturedAtEpochMillis).isEqualTo(clock.nowEpochMillis())
    }

    @Test
    fun retryRun_success_appliesHostedResultAndClearsMarker() = runTest {
        val merchantId = seedHostedMerchant("雪媚娘小铺")
        requireNotNull(
            groupBuys.upsertAutoCaptured(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                    openAtEpochMillis = epochMillis(dec14, 10, 0),
                    cutoffAtEpochMillis = epochMillis(dec14, 23, 0),
                    summary = "线上团",
                ),
            ),
        )
        val hostedJson = """
            {"actions":[{"action":"CREATE","supplyMode":"DELIVERY",
              "cutoffAt":"2026-12-15 12:00","summary":"AI 重跑新团","confidence":"HIGH"}]}
        """.trimIndent()
        val l2 = FakeL2ParserClient(
            response = Result.success(hostedJson),
            script = listOf(
                Result.failure(SocketTimeoutException("read timed out")),
                Result.failure(SocketTimeoutException("connection closed")),
                Result.failure(SocketTimeoutException("timeout")),
            ),
        )
        val service = newService(l2)

        val fallbackOutcome = service.ingestHostedBatch(
            hostedRequest("雪媚娘小铺群", "雪媚娘小铺：今晚 20:30 截单啦"),
        )
        assertThat(fallbackOutcome).isInstanceOf(GroupBuyCaptureOutcome.CutoffUpdated::class.java)
        val fallbackActivity = (fallbackOutcome as GroupBuyCaptureOutcome.CutoffUpdated).activity
        assertThat(preferences.getHostedRerun(fallbackActivity.id)).isNotNull()

        val rerunOutcome = service.retryHostedActivity(fallbackActivity.id)

        assertThat(rerunOutcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(l2.callCount).isEqualTo(4)
        val landed = (rerunOutcome as GroupBuyCaptureOutcome.AutoPromoted).activities
        assertThat(landed.map { it.id }).contains(fallbackActivity.id)
        assertThat(preferences.getHostedRerun(fallbackActivity.id)).isNull()
    }

    @Test
    fun expiredHostedRerunMarker_isHiddenOnRead() = runTest {
        val merchantId = seedHostedMerchant("雪媚娘小铺")
        val activity = requireNotNull(groupBuys.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchantId,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                openAtEpochMillis = epochMillis(dec14, 10, 0),
                cutoffAtEpochMillis = epochMillis(dec14, 23, 0),
                summary = "线上团",
            ),
        ))
        preferences.saveHostedRerun(
            HostedRerunMarker(
                activityId = activity.id,
                sourceKey = "雪媚娘小铺群",
                sourceName = "雪媚娘小铺群",
                rawBatchText = "今晚 20:30 截单啦",
                capturedAtEpochMillis = clock.nowEpochMillis(),
            ),
        )
        assertThat(preferences.getHostedRerun(activity.id)).isNotNull()

        clock.advanceByMillis(UserPreferencesRepository.HOSTED_RERUN_TTL_MILLIS + 1)

        assertThat(preferences.getHostedRerun(activity.id)).isNull()
        assertThat(preferences.observeHostedReruns().first()).isEmpty()
    }

    @Test
    fun nonRetryableError_isNotRetriedAndFallsBackToLocalRule() = runTest {
        seedHostedMerchant("雪媚娘小铺")
        val l2 = FakeL2ParserClient(
            script = listOf(Result.failure(IllegalStateException("401 unauthorized: invalid key"))),
        )
        val service = newService(l2)

        val outcome = service.ingestHostedBatch(
            hostedRequest("雪媚娘小铺群", "雪媚娘小铺：明天 11:30 截单"),
        )

        // 认证 / 配额类错误不白白重试，仅一次真实请求；本地规则兜底仍落地。
        assertThat(l2.callCount).isEqualTo(1)
        assertThat(outcome).isNotEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(groupBuys.observeActivities().first() + leads.observePendingLeads().first())
            .isNotEmpty()
    }
}
