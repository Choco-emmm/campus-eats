package com.campuseats.capture

import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.parser.*
import com.campuseats.storage.*
import com.campuseats.testutil.*
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceSmartConfigTest {
    @get:Rule val temp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = FakeL2ParserClient()
    private val secret = FakeSecretStore()
    private val clock = FakeClock(1_760_000_000_000L)
    private val db = TestFixtures.newInMemoryDb(ApplicationProvider.getApplicationContext())
    private val prefs by lazy { UserPreferencesRepository(TestFixtures.newTestDataStore(temp.root, scope), clock) }
    private val app by lazy {
        AppContainer(clock, db, prefs, FakeExternalLaunchPort(), secretStoreOverride = secret, l2ClientOverride = client)
    }

    @After fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test fun deletedNotificationUsesOnlySafeBlockWordsAndRedactedConfirmedExamples() = runBlocking {
        val source = prepare()
        app.watchSourceRepository.setParseMode(source.id, ParseMode.LOCAL_ONLY)
        app.groupBuyRepository.upsert(
            GroupBuyActivityDraft(
                merchantId = source.merchantId, summary = "广工取餐 13912345678",
                openAtEpochMillis = clock.nowEpochMillis(), cutoffAtEpochMillis = clock.nowEpochMillis() + 60000,
            ),
        )
        client.response = Result.success("""{"addBlockKeywords":["广工","取餐","外卖柜","编造","外卖柜"]}""")
        val result = app.sourceSmartConfigService.suggestBlockKeywords(
            source.merchantId, source.id, "广工外卖柜取餐 13812345678",
        )
        assertThat(result).containsExactly("外卖柜")
        val request = client.calls.single()
        assertThat(request.module).isEqualTo(AiModule.SOURCE_CONFIG_SUGGEST)
        assertThat(request.text).contains("广工取餐")
        assertThat(request.text).doesNotContain("13912345678")
        assertThat(request.text).doesNotContain("13812345678")
        assertThat(request.text).doesNotContain("私人备注")
    }

    @Test fun blockOnlyChangesTargetGroupAndInheritsGlobalListOnce() = runBlocking {
        val source = prepare()
        val service = app.sourceSmartConfigService
        service.addBlockKeyword(source.merchantId, source.id, "外卖柜")
        prefs.setGlobalKeywords(LocalKeywordCategory.BLOCK, listOf("新广告"))
        service.addBlockKeyword(source.merchantId, source.id, "尾号取餐")
        service.addBlockKeyword(source.merchantId, source.id, " 外卖柜 ")
        val groups = app.watchSourceRepository.listForMerchant(source.merchantId)
        val words = groups.single { it.id == source.id }.keywordList
        assertThat(words.open).containsExactly("接龙")
        assertThat(words.stop).containsExactly("停接")
        assertThat(words.block).containsExactly("广告", "外卖柜", "尾号取餐")
        assertThat(groups.single { it.id != source.id }.keywordList.block).isEmpty()
    }

    @Test fun threeRecentDeletesOfferHostingOnlyForTheAffectedLocalSource() = runBlocking {
        val source = prepare()
        app.watchSourceRepository.setParseMode(source.id, ParseMode.LOCAL_ONLY)
        val sources = app.watchSourceRepository.listForMerchant(source.merchantId)
        suspend fun hints(configured: Boolean = true, dismissed: Set<String> = emptySet()) =
            IrregularSourceUpgradeEvaluator.evaluate(
                sources, emptyList(), clock.nowEpochMillis(), configured, dismissed,
                prefs.observeFalsePositiveDeleteCounts().first(),
            )
        repeat(2) { prefs.recordFalsePositiveDelete(source.id) }
        assertThat(hints()).isEmpty()
        prefs.recordFalsePositiveDelete(source.id)
        assertThat(hints().keys).containsExactly(source.id)
        assertThat(hints().getValue(source.id).message).contains("3 次误判删除")
        assertThat(hints(configured = false)).isEmpty()
        assertThat(hints(dismissed = setOf(source.id))).isEmpty()
        clock.advanceByMillis(8 * com.campuseats.core.DAY_MILLIS)
        assertThat(hints()).isEmpty()
    }

    @Test fun missingConfigurationOrSamplesSkipsInference() = runBlocking {
        val service = app.sourceSmartConfigService
        assertThat(service.analyze("merchant", "source")).isEqualTo(SourceSmartConfigResult.NotConfigured)
        prefs.updateL2Config("https://example.org", "model")
        secret.write("test")
        assertThat(service.analyze("merchant", "source")).isEqualTo(SourceSmartConfigResult.NoSamples)
        assertThat(client.callCount).isEqualTo(0)
    }

    private suspend fun prepare(mode: SupplyMode = SupplyMode.CAMPUS_GROUP_MEAL): WatchSource {
        prefs.updateL2Config("https://example.org", "model")
        secret.write("test")
        prefs.setGlobalKeywords(LocalKeywordCategory.OPEN, listOf("接龙"))
        prefs.setGlobalKeywords(LocalKeywordCategory.STOP, listOf("停接"))
        prefs.setGlobalKeywords(LocalKeywordCategory.BLOCK, listOf("广告"))
        val id = app.merchantRepository.createMerchant(
            MerchantDraft(name = "Bobo", supplyMode = mode, notes = "私人备注", channels = emptyList()),
        ).merchant.id
        val source = app.watchSourceRepository.save(id, "一群", WatchSourceType.GROUP_CHAT, parseMode = ParseMode.AI_HOSTED)
        app.watchSourceRepository.save(id, "二群", WatchSourceType.GROUP_CHAT)
        app.durableInboxRepository.enqueue(InboxEnqueueRequest("一群", "a", "预订 13812345678", clock.nowEpochMillis()))
        app.durableInboxRepository.enqueue(InboxEnqueueRequest("二群", "b", "其他群的消息", clock.nowEpochMillis()))
        app.merchantSuspectedRuleRepository.mergeCandidates(
            id,
            listOf(
                SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "午餐十点截单"),
                SuspectedRuleCandidate(SuspectedRuleCategory.COMMAND_NOISE, "泰国留学"),
            ),
        )
        client.response = Result.success(
            """
            <think>{"ignored":true}</think>
            ```json
            {"bookingWindows":[
              {"slot":"LUNCH","openMinuteOfDay":480,"cutoffMinuteOfDay":600,"pickupMinuteOfDay":690},
              {"slot":"DINNER","openMinuteOfDay":800,"cutoffMinuteOfDay":900,"pickupMinuteOfDay":899},
              {"slot":"DINNER","openMinuteOfDay":840,"cutoffMinuteOfDay":990,"pickupMinuteOfDay":1020}],
             "sourceSuggestion":{"triggerMode":"CONDITIONAL","triggerAtAll":true,"parseMode":"LOCAL_ONLY","reason":"规律清晰"},
             "addOpenKeywords":["接龙","预订"," 预订 "],"addBlockKeywords":["广告","泰国留学"],
             "ruleNote":"午餐十点截单"}
            ```
            """.trimIndent(),
        )
        return source
    }

    private suspend fun analyze(source: WatchSource): SourceSmartConfigPlan =
        (app.sourceSmartConfigService.analyze(source.merchantId, source.id) as SourceSmartConfigResult.Success).plan

    @Test fun onlyRedactedTargetContextLeavesDeviceAndResponseIsFiltered() = runBlocking {
        val source = prepare()
        val plan = analyze(source)
        val request = client.calls.single()
        assertThat(request.module).isEqualTo(AiModule.SOURCE_CONFIG_SUGGEST)
        assertThat(request.text).contains(Redactor.PHONE_MASK)
        assertThat(request.text).contains("午餐十点截单")
        assertThat(request.text).doesNotContain("其他群的消息")
        assertThat(request.text).doesNotContain("私人备注")
        assertThat(request.text).doesNotContain("13812345678")
        assertThat(plan.bookingWindows.map { it.pickupMinuteOfDay }).containsExactly(690, 1020)
        assertThat(plan.sourceSuggestion?.parseMode).isEqualTo(ParseMode.LOCAL_ONLY)
        assertThat(plan.addOpenKeywords).containsExactly("预订")
        assertThat(plan.addBlockKeywords).containsExactly("泰国留学")
        assertThat(plan.ruleNote).isEqualTo("午餐十点截单")
    }

    @Test fun onlineMerchantDoesNotReceiveMealWindows() = runBlocking {
        assertThat(analyze(prepare(SupplyMode.ONLINE_BAKERY)).bookingWindows).isEmpty()
    }

    @Test fun auditRecordsMandatoryRedactionEvenWithOptionalRedactionOff() = runBlocking {
        val source = prepare()
        val transport = FakeL2Transport(client.response)
        val audited = AuditedL2Transport(transport, app.aiEgressAuditRepository, app.aiTokenUsageRepository, clock) { false }
        val live = AppContainer(clock, db, prefs, FakeExternalLaunchPort(), secretStoreOverride = secret, l2TransportOverride = audited)
        live.sourceSmartConfigService.analyze(source.merchantId, source.id)
        assertThat(transport.requests.single().userText).doesNotContain("13812345678")
        val log = app.aiEgressAuditRepository.observeLogs().first().single()
        assertThat(log.module).isEqualTo(AiModule.SOURCE_CONFIG_SUGGEST)
        assertThat(log.redacted).isTrue()
    }

    @Test fun defaultSelectionProtectsLockedValuesAndInheritsAllGlobalLists() = runBlocking<Unit> {
        val source = prepare()
        val id = source.merchantId
        val old = BookingWindowRule("old", CampusMealSlot.LUNCH, openMinuteOfDay = 450, cutoffMinuteOfDay = 630)
        app.merchantRepository.updateBookingWindowRules(id, listOf(old))
        app.merchantRepository.updateRuleNote(id, "只开午餐")
        val plan = analyze(source)
        val conflicts = plan.items.filter { !it.defaultSelected }
        assertThat(conflicts.map { it.original }).containsExactly(old.describeRule(), "只开午餐", "收到即触发 · AI 托管")
        app.sourceSmartConfigApplier.apply(plan, plan.items.filter { it.defaultSelected }.map { it.id }.toSet())
        val merchant = app.merchantRepository.getMerchant(id)!!.merchant
        assertThat(merchant.ruleNote).isEqualTo("只开午餐")
        assertThat(merchant.bookingWindowRules).containsExactly(old, plan.bookingWindows.last())
        val current = app.watchSourceRepository.listForMerchant(id).single { it.id == source.id }
        assertThat(current.parseMode).isEqualTo(ParseMode.AI_HOSTED)
        assertThat(current.keywordList.open).containsExactly("接龙", "预订")
        assertThat(current.keywordList.stop).containsExactly("停接")
        assertThat(current.keywordList.block).containsExactly("广告", "泰国留学")
        assertThat(app.merchantSuspectedRuleRepository.listActive(id).map { it.text }).containsExactly("午餐十点截单")
    }

    @Test fun explicitApprovalRemovesOnlyCoveredActiveRules() = runBlocking {
        val source = prepare()
        val id = source.merchantId
        val rules = app.merchantSuspectedRuleRepository
        rules.ignore(id, rules.listActive(id).single { it.text == "泰国留学" }.id)
        val plan = analyze(source)
        assertThat(client.calls.single().text).doesNotContain("泰国留学")
        app.sourceSmartConfigApplier.apply(plan, plan.items.map { it.id }.toSet())
        assertThat(app.merchantRepository.getMerchant(id)!!.merchant.ruleNote).isEqualTo("午餐十点截单")
        val current = app.watchSourceRepository.listForMerchant(id).single { it.id == source.id }
        assertThat(current.parseMode).isEqualTo(ParseMode.LOCAL_ONLY)
        assertThat(current.triggerAtAll).isTrue()
        assertThat(rules.listAll(id).single().status).isEqualTo(SuspectedRuleStatus.IGNORED)
    }

    @Test fun adoptedWindowClearsSameSlotRuleInDifferentWording() = runBlocking<Unit> {
        val source = prepare()
        val id = source.merchantId
        app.merchantSuspectedRuleRepository.mergeCandidates(
            id,
            listOf(
                SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "午餐通常 10 点截单"),
                SuspectedRuleCandidate(SuspectedRuleCategory.COMMAND_NOISE, "周三不出摊"),
            ),
        )
        val plan = analyze(source)
        app.sourceSmartConfigApplier.apply(plan, plan.items.map { it.id }.toSet())
        // 采纳午餐窗口后，「午餐通常 10 点截单」被同餐段同时刻的结构化事实覆盖，
        // 只共享词语但不指向同一字段的规律仍然保留。
        assertThat(app.merchantSuspectedRuleRepository.listActive(id).map { it.text })
            .containsExactly("周三不出摊")
    }

    @Test fun changedRuleAfterPreviewAbortsEntireApply() = runBlocking {
        val source = prepare()
        val plan = analyze(source)
        app.merchantRepository.updateRuleNote(source.merchantId, "刚刚手改")
        val result = runCatching { app.sourceSmartConfigApplier.apply(plan, plan.items.map { it.id }.toSet()) }
        assertThat(result.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)
        assertThat(app.merchantRepository.getMerchant(source.merchantId)!!.merchant.bookingWindowRules).isEmpty()
        assertThat(app.watchSourceRepository.listForMerchant(source.merchantId)).contains(source)
    }

    @Test fun oneSelectedWordMergesIntoLatestSourceListWithoutTouchingOtherSettings() = runBlocking {
        val source = prepare()
        val plan = analyze(source)
        val manual = StoredKeywordList(open = listOf("限量"), stop = listOf("售罄"), block = listOf("寒暄"))
        app.watchSourceRepository.updateKeywordList(source.id, manual)
        val selected = plan.items.single { it.suggestion == "预订" }.id
        repeat(2) { app.sourceSmartConfigApplier.apply(plan, setOf(selected)) }
        val current = app.watchSourceRepository.listForMerchant(source.merchantId).single { it.id == source.id }
        assertThat(current.keywordList).isEqualTo(manual.copy(open = listOf("限量", "预订")))
        assertThat(current.triggerKeywords).isEqualTo(current.keywordList.open)
        assertThat(current.parseMode).isEqualTo(ParseMode.AI_HOSTED)
        assertThat(app.merchantRepository.getMerchant(source.merchantId)!!.merchant.ruleNote).isNull()
        assertThat(app.merchantSuspectedRuleRepository.listActive(source.merchantId)).hasSize(2)
    }

    @Test fun invalidResponseAndRequestFailureAreReportedWithoutPartialSuggestions() = runBlocking {
        val source = prepare()
        for (response in listOf(Result.success("无法识别"), Result.failure(IllegalStateException()))) {
            client.response = response
            val result = app.sourceSmartConfigService.analyze(source.merchantId, source.id)
            assertThat(result).isEqualTo(SourceSmartConfigResult.Failed)
        }
    }
}
