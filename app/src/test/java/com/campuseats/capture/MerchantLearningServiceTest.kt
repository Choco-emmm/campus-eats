package com.campuseats.capture

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.ParseMode
import com.campuseats.parser.Redactor
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.ActivitySnapshot
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.LearningSampleEvent
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantSuspectedRuleRepository
import com.campuseats.storage.PickupPointRepository
import com.campuseats.storage.SuspectedRuleCandidate
import com.campuseats.storage.SuspectedRuleCategory
import com.campuseats.storage.SuspectedRuleStatus
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.FakeSecretStore
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantLearningServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var secretStore: FakeSecretStore
    private lateinit var l2Client: FakeL2ParserClient
    private lateinit var prefsScope: CoroutineScope
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var merchants: MerchantRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var points: PickupPointRepository
    private lateinit var suspected: MerchantSuspectedRuleRepository
    private lateinit var operatingProfile: MerchantOperatingProfileService
    private lateinit var samples: com.campuseats.storage.MerchantLearningSampleRepository
    private lateinit var service: MerchantLearningService

    private val now = 1_760_000_000_000L
    private val activeImportId = "active-import-1"

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(now)
        secretStore = FakeSecretStore()
        l2Client = FakeL2ParserClient()
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("learning_prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "prefs.pb").toOkioPath() },
            ),
            scope = prefsScope,
        )
        preferences = UserPreferencesRepository(dataStore)
        merchants = MerchantRepository(database, clock)
        watchSources = WatchSourceRepository(database, clock)
        points = PickupPointRepository(database, clock)
        suspected = MerchantSuspectedRuleRepository(database, clock)
        operatingProfile = MerchantOperatingProfileService(
            merchants = merchants,
            watchSources = watchSources,
            suspectedRules = suspected,
            pickupPoints = points,
        )
        samples = com.campuseats.storage.MerchantLearningSampleRepository(database, clock)
        service = MerchantLearningService(
            samples = samples,
            operatingProfile = operatingProfile,
            preferences = preferences,
            secretStore = secretStore,
            l2Client = l2Client,
            clock = clock,
            watchSources = watchSources,
            isActiveImportActivity = { it == activeImportId },
        )
    }

    @After
    fun tearDown() {
        prefsScope.cancel()
        database.close()
    }

    private suspend fun configure() {
        preferences.updateL2Config(baseUrl = "https://api.example.com/v1", modelName = "demo-model")
        secretStore.write("sk-test-key")
    }

    private suspend fun seedMerchant(ruleNote: String? = null): String {
        val merchant = merchants.createQuickMerchant("家常小馆", SupplyMode.DELIVERY)
        watchSources.save(
            merchantId = merchant.merchant.id,
            sourceType = WatchSourceType.GROUP_CHAT,
            sourceName = "托管团群",
            parseMode = ParseMode.AI_HOSTED,
        )
        if (ruleNote != null) {
            val existing = requireNotNull(merchants.getMerchant(merchant.merchant.id))
            merchants.updateMerchant(
                MerchantDraft(
                    id = merchant.merchant.id,
                    name = existing.merchant.name,
                    supplyMode = existing.merchant.supplyMode,
                    stance = existing.merchant.stance,
                    ruleNote = ruleNote,
                    bookingWindowRules = existing.merchant.bookingWindowRules,
                    channels = existing.channels.map { entry ->
                        ChannelEntryDraft(
                            id = entry.id,
                            platform = entry.platform,
                            label = entry.label,
                            rawTarget = entry.rawTarget,
                            isPreferred = entry.isPreferred,
                        )
                    },
                ),
            )
        }
        return merchant.merchant.id
    }

    private fun snapshot(summary: String = "AI 摘要", pickupRaw: String? = "三饭") = ActivitySnapshot(
        summary = summary,
        openAtEpochMillis = now - 60_000,
        cutoffAtEpochMillis = now,
        pickupPointRaw = pickupRaw,
        tags = listOf("面包"),
        timeSource = "AI",
    )

    @Test
    fun explicitCorrections_enqueueWithWeightFlagsAndStayUnconsumed() = runTest {
        val merchantId = seedMerchant()

        service.recordEditCorrection(merchantId, snapshot(), "用户最终摘要", "截单时间改为 12:30")
        service.recordVerifyCompleted(merchantId, snapshot(), "补全午餐场次")
        service.recordFalsePositiveDelete(merchantId, snapshot(), "误判删除")

        val pending = samples.listUnconsumed(merchantId)
        assertThat(pending.map { it.eventType }).containsExactly(
            LearningSampleEvent.USER_EDIT_CORRECTION,
            LearningSampleEvent.VERIFY_COMPLETED,
            LearningSampleEvent.FALSE_POSITIVE_DELETE,
        )
        val byType = pending.associateBy { it.eventType }
        assertThat(byType.getValue(LearningSampleEvent.USER_EDIT_CORRECTION).highWeight).isTrue()
        assertThat(byType.getValue(LearningSampleEvent.VERIFY_COMPLETED).highWeight).isTrue()
        assertThat(byType.getValue(LearningSampleEvent.FALSE_POSITIVE_DELETE).highWeight).isTrue()
        pending.forEach { assertThat(it.consumed).isFalse() }
        assertThat(byType.getValue(LearningSampleEvent.USER_EDIT_CORRECTION).diffSummary).contains("截单")
    }

    @Test
    fun activeImportActivity_isNotLearnedEvenWithHostedSource() = runTest {
        val merchantId = seedMerchant()
        configure()

        val outcome = service.recordEditCorrection(
            merchantId,
            snapshot(),
            "用户最终摘要",
            "截单时间改为 12:30",
            activityId = activeImportId,
        )

        assertThat(outcome).isEqualTo(MerchantLearningService.DistillOutcome.SkippedActiveImport)
        assertThat(samples.listUnconsumed(merchantId)).isEmpty()
        assertThat(l2Client.calls).isEmpty()
    }

    @Test
    fun highWeightFastDistill_mergesCandidateAndMarksConsumed() = runTest {
        val merchantId = seedMerchant()
        configure()
        l2Client.response = Result.success(
            """{"rules":[{"category":"OPEN_CUTOFF_PACE","text":"每天傍晚 6 点开团"}]}""",
        )

        val outcome = service.recordEditCorrection(merchantId, snapshot(), "用户最终摘要", "时间修正")

        assertThat(outcome).isEqualTo(MerchantLearningService.DistillOutcome.Success)
        val active = suspected.listActive(merchantId)
        assertThat(active.map { it.text }).contains("每天傍晚 6 点开团")
        assertThat(samples.listUnconsumed(merchantId)).isEmpty()
    }

    @Test
    fun legacyLandingsAndConfirmations_neverTriggerOrJoinLearning() = runTest {
        val merchantId = seedMerchant()
        configure()
        repeat(3) {
            samples.enqueue(merchantId, LearningSampleEvent.ACTIVITY_LANDED, snapshot(), "常规落团", null, false)
            samples.enqueue(merchantId, LearningSampleEvent.VERIFY_CONFIRMED, snapshot(), "确认无误", null, false)
        }
        service.maybeDistill(merchantId)
        assertThat(l2Client.callCount).isEqualTo(0)

        service.recordFalsePositiveDelete(merchantId, snapshot(), "误判删除")
        val outbound = l2Client.calls.single().text
        assertThat(outbound).contains("误判删除")
        assertThat(outbound).doesNotContain("常规落团")
        assertThat(outbound).doesNotContain("确认无误")
    }

    @Test
    fun notConfigured_samplesRetainedWithoutTokenOrError() = runTest {
        val merchantId = seedMerchant()

        val outcome = service.recordEditCorrection(merchantId, snapshot(), "用户最终摘要", "差值")

        assertThat(outcome).isEqualTo(MerchantLearningService.DistillOutcome.SkippedNotConfigured)
        assertThat(l2Client.callCount).isEqualTo(0)
        assertThat(samples.unconsumedCount(merchantId)).isEqualTo(1)
    }

    @Test
    fun lockedRule_isNotRewrittenByDistill() = runTest {
        val merchantId = seedMerchant(ruleNote = "锁定规律：每天中午 12 点开团")
        configure()
        l2Client.response = Result.success(
            """{"rules":[{"category":"OPEN_CUTOFF_PACE","text":"傍晚 6 点开团"}]}""",
        )

        service.recordEditCorrection(merchantId, snapshot(), "用户最终摘要", "差值")

        val stored = requireNotNull(merchants.getMerchant(merchantId))
        assertThat(stored.merchant.ruleNote).isEqualTo("锁定规律：每天中午 12 点开团")
        // 锁定段原文仍在上下文最前，AI 推测规律另起一段。
        val context = operatingProfile.buildContextText(merchantId)
        assertThat(context.indexOf("锁定规律：每天中午 12 点开团")).isLessThan(
            context.indexOf("傍晚 6 点开团"),
        )
    }

    @Test
    fun ignoredRule_isNotRevivedByDistill() = runTest {
        val merchantId = seedMerchant()
        val seeded = suspected.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.COMMAND_NOISE, "口令含「今天的团」")),
        )
        operatingProfile.ignoreRule(merchantId, seeded.single().id)
        configure()
        // 模型再次推回同一条被屏蔽的噪音规律。
        l2Client.response = Result.success(
            """{"rules":[{"category":"COMMAND_NOISE","text":"口令含「今天的团」"}]}""",
        )

        service.recordFalsePositiveDelete(merchantId, snapshot(), "误判删除")

        assertThat(suspected.listActive(merchantId)).isEmpty()
        val ignored = requireNotNull(suspected.get(merchantId, seeded.single().id))
        assertThat(ignored.status).isEqualTo(SuspectedRuleStatus.IGNORED)
    }

    @Test
    fun distilledRule_entersNextRoundContext() = runTest {
        val merchantId = seedMerchant()
        configure()
        l2Client.response = Result.success(
            """{"rules":[{"category":"WEEKDAY","text":"周三不出摊"}]}""",
        )

        service.recordVerifyCompleted(merchantId, snapshot(), "补全天数")

        val context = operatingProfile.buildContextText(merchantId)
        assertThat(context).contains("周三不出摊")
    }

    @Test
    fun highWeightWithinDebounce_defersSecondThenTriggersAfterWindow() = runTest {
        val merchantId = seedMerchant()
        configure()
        l2Client.response = Result.success(
            """{"rules":[{"category":"OPEN_CUTOFF_PACE","text":"傍晚 6 点开团"}]}""",
        )

        val first = service.recordEditCorrection(merchantId, snapshot(), "摘要一", "差值一")
        val second = service.recordEditCorrection(merchantId, snapshot(), "摘要二", "差值二")

        assertThat(first).isEqualTo(MerchantLearningService.DistillOutcome.Success)
        assertThat(second).isEqualTo(MerchantLearningService.DistillOutcome.DeferredDebounce)
        assertThat(l2Client.callCount).isEqualTo(1)

        clock.advanceByMillis(4_000L)
        val afterWindow = service.maybeDistill(merchantId)

        assertThat(afterWindow).isEqualTo(MerchantLearningService.DistillOutcome.Success)
        assertThat(l2Client.callCount).isEqualTo(2)
    }

    @Test
    fun unparseableResponse_keepsExistingProfileAndSamplesUnconsumed() = runTest {
        val merchantId = seedMerchant()
        suspected.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.WEEKDAY, "周三不出摊")),
        )
        configure()
        l2Client.response = Result.success("抱歉，我无法分析这段内容")

        val outcome = service.recordEditCorrection(merchantId, snapshot(), "摘要", "差值")

        assertThat(outcome).isInstanceOf(MerchantLearningService.DistillOutcome.Failed::class.java)
        assertThat(suspected.listActive(merchantId).map { it.text }).contains("周三不出摊")
        assertThat(samples.unconsumedCount(merchantId)).isEqualTo(1)
    }

    private suspend fun saveHostedSource(merchantId: String, enabled: Boolean = true) {
        val source = watchSources.save(
            merchantId = merchantId,
            sourceType = WatchSourceType.GROUP_CHAT,
            sourceName = "托管团群",
            parseMode = ParseMode.AI_HOSTED,
        )
        watchSources.setEnabled(source.id, enabled)
    }

    private suspend fun disableHostedSources(merchantId: String) {
        watchSources.listForMerchant(merchantId)
            .filter { it.parseMode == ParseMode.AI_HOSTED }
            .forEach { watchSources.setEnabled(it.id, false) }
    }

    @Test
    fun mixedSources_localAndManualCorrectionsNeverEnterHostedRequest() = runTest {
        val merchantId = seedMerchant()
        watchSources.save(
            merchantId = merchantId,
            sourceType = WatchSourceType.GROUP_CHAT,
            sourceName = "本地规则群",
            parseMode = ParseMode.LOCAL_ONLY,
        )
        configure()
        val local = snapshot("本地内容").copy(timeSource = "LOCAL_RULE")
        service.recordEditCorrection(merchantId, local, "本地", "改时间")
        service.recordVerifyCompleted(merchantId, local, "补全")
        service.recordFalsePositiveDelete(merchantId, snapshot().copy(timeSource = "MANUAL"), "手动")
        assertThat(l2Client.callCount).isEqualTo(0)
        assertThat(samples.listUnconsumed(merchantId)).isEmpty()

        // 旧版未消费的纯本地纠偏也必须隔离。
        samples.enqueue(merchantId, LearningSampleEvent.USER_EDIT_CORRECTION, local, "本地", null, true)
        service.recordVerifyCompleted(merchantId, snapshot(), "补全 AI")
        val outbound = l2Client.calls.single().text
        assertThat(outbound).contains("补全 AI")
        assertThat(outbound).doesNotContain("本地内容")
    }

    @Test
    fun localOnlySource_doesNotTriggerModelRequest() = runTest {
        val merchantId = seedMerchant()
        disableHostedSources(merchantId)
        watchSources.save(
            merchantId = merchantId,
            sourceType = WatchSourceType.GROUP_CHAT,
            sourceName = "本地规则群",
            parseMode = ParseMode.LOCAL_ONLY,
        )
        configure()

        val outcome = service.recordEditCorrection(merchantId, snapshot(), "最终摘要", "差值")

        assertThat(outcome).isEqualTo(MerchantLearningService.DistillOutcome.SkippedNoHostedSource)
        assertThat(l2Client.callCount).isEqualTo(0)
        assertThat(samples.unconsumedCount(merchantId)).isEqualTo(0)
    }

    @Test
    fun disabledHostedSource_doesNotTriggerModelRequest() = runTest {
        val merchantId = seedMerchant()
        disableHostedSources(merchantId)
        configure()

        val outcome = service.recordEditCorrection(merchantId, snapshot(), "最终摘要", "差值")

        assertThat(outcome).isEqualTo(MerchantLearningService.DistillOutcome.SkippedNoHostedSource)
        assertThat(l2Client.callCount).isEqualTo(0)
        assertThat(samples.unconsumedCount(merchantId)).isEqualTo(0)
    }

    @Test
    fun enabledHostedSource_triggersDistill() = runTest {
        val merchantId = seedMerchant()
        saveHostedSource(merchantId)
        configure()
        l2Client.response = Result.success(
            """{"rules":[{"category":"WEEKDAY","text":"周三不出摊"}]}""",
        )

        val outcome = service.recordEditCorrection(merchantId, snapshot(), "最终摘要", "差值")

        assertThat(outcome).isEqualTo(MerchantLearningService.DistillOutcome.Success)
        assertThat(l2Client.callCount).isEqualTo(1)
        assertThat(suspected.listActive(merchantId).map { it.text }).contains("周三不出摊")
    }

    @Test
    fun samplePayload_formatsTimesReadablyAndKeepsRealSecretsRedacted() = runTest {
        val merchantId = seedMerchant()
        saveHostedSource(merchantId)
        configure()
        l2Client.response = Result.success(
            """{"rules":[{"category":"WEEKDAY","text":"周三不出摊"}]}""",
        )
        val snap = snapshot(
            summary = "联系 13812345678；订单号 2024120812345678901",
            pickupRaw = "三饭",
        )

        service.recordEditCorrection(merchantId, snap, "最终摘要", "截单时间：未填 → 12-18 19:00")

        val outbound = l2Client.calls.single().text
        // 时刻以本地可读短日期呈现，快照里的原始毫秒串不再外发。
        assertThat(outbound).contains("12-18 19:00")
        assertThat(outbound).doesNotContain(now.toString())
        assertThat(outbound).doesNotContain((now - 60_000).toString())
        // 真实手机号 / 长订单号仍由脱敏器兜底抹除。
        val redacted = Redactor.redact(outbound).redactedText
        assertThat(redacted).contains(Redactor.PHONE_MASK)
        assertThat(redacted).contains(Redactor.ORDER_MASK)
        assertThat(redacted).doesNotContain("13812345678")
        assertThat(redacted).doesNotContain("2024120812345678901")
    }

    @Test
    fun editCorrection_sampleCarriesBeforeAfterFieldComparison() = runTest {
        val merchantId = seedMerchant()
        saveHostedSource(merchantId)
        configure()
        l2Client.response = Result.success(
            """{"rules":[{"category":"OPEN_CUTOFF_PACE","text":"傍晚 6 点开团"}]}""",
        )

        service.recordEditCorrection(
            merchantId,
            snapshot(),
            "最终摘要",
            "截单时间：未填 → 12-18 19:00；取餐点：三饭 → 南门",
        )

        val outbound = l2Client.calls.single().text
        assertThat(outbound).contains("截单时间：未填 → 12-18 19:00")
        assertThat(outbound).contains("取餐点：三饭 → 南门")
    }

    @Test
    fun learningPrompt_asksForObjectiveFactsAndCarriesCategoryLabels() = runTest {
        val merchantId = seedMerchant()
        saveHostedSource(merchantId)
        configure()
        l2Client.response = Result.success(
            """{"rules":[{"category":"WEEKDAY","text":"周三不出摊"}]}""",
        )

        service.recordVerifyCompleted(merchantId, snapshot(), "补全天数")

        val prompt = l2Client.calls.single().systemPrompt.orEmpty()
        assertThat(prompt).contains("客观")
        assertThat(prompt).contains("事实")
        assertThat(prompt).contains("OPEN_CUTOFF_PACE")
        assertThat(prompt).contains("PICKUP_POINT")
        assertThat(prompt).contains("WEEKDAY")
        assertThat(prompt).contains("COMMAND_NOISE")
    }

    @Test
    fun concurrentHighWeightBurst_sendsOnlyOneModelRequest() = runTest {
        val merchantId = seedMerchant()
        saveHostedSource(merchantId)
        configure()
        l2Client.response = Result.success(
            """{"rules":[{"category":"WEEKDAY","text":"周三不出摊"}]}""",
        )

        val outcomes = listOf(
            async { service.recordEditCorrection(merchantId, snapshot(), "摘要一", "差值一") },
            async { service.recordEditCorrection(merchantId, snapshot(), "摘要二", "差值二") },
        ).awaitAll()

        // 两条并发调用经 Room 后台线程交错，第二条样本可能晚于首次待处理快照才入队：
        // 无论哪种合法调度，同一爆发都只能外发一次模型请求；晚到样本按防抖语义保留，
        // 窗口结束后由下一次触发正常消费。
        assertThat(outcomes.count { it == MerchantLearningService.DistillOutcome.Success }).isEqualTo(1)
        assertThat(
            outcomes.all {
                it == MerchantLearningService.DistillOutcome.Success ||
                    it == MerchantLearningService.DistillOutcome.NoPending ||
                    it == MerchantLearningService.DistillOutcome.DeferredDebounce
            },
        ).isTrue()
        assertThat(l2Client.callCount).isEqualTo(1)

        val pending = samples.listUnconsumed(merchantId)
        if (outcomes.contains(MerchantLearningService.DistillOutcome.DeferredDebounce)) {
            val deferred = pending.single()
            assertThat(deferred.finalSummary).isAnyOf("摘要一", "摘要二")
            clock.advanceByMillis(4_000L)
            assertThat(service.maybeDistill(merchantId))
                .isEqualTo(MerchantLearningService.DistillOutcome.Success)
            assertThat(l2Client.callCount).isEqualTo(2)
            assertThat(l2Client.calls.last().text).contains(deferred.finalSummary.orEmpty())
            assertThat(samples.listUnconsumed(merchantId)).isEmpty()
        } else {
            assertThat(outcomes).containsExactly(
                MerchantLearningService.DistillOutcome.Success,
                MerchantLearningService.DistillOutcome.NoPending,
            )
            assertThat(pending).isEmpty()
        }
    }
}
