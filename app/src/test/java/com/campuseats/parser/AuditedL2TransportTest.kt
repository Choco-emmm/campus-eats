package com.campuseats.parser

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.AiEgressAuditRepository
import com.campuseats.storage.AiTokenUsageRepository
import com.campuseats.storage.db.AiEgressOutcome
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2Transport
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AuditedL2TransportTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var auditRepository: AiEgressAuditRepository
    private lateinit var usageRepository: AiTokenUsageRepository
    private lateinit var delegate: FakeL2Transport
    private var redactEnabled = true

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        auditRepository = AiEgressAuditRepository(database, clock)
        usageRepository = AiTokenUsageRepository(database, clock)
        delegate = FakeL2Transport()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun transport() = AuditedL2Transport(
        delegate = delegate,
        auditRepository = auditRepository,
        usageRepository = usageRepository,
        clock = clock,
        redactBeforeSend = { redactEnabled },
    )

    private fun request(
        module: AiModule = AiModule.MANUAL_TEXT,
        text: String = "已脱敏的团购文本",
        sourceLabel: String? = "手动导入",
        redacted: Boolean = true,
        privateNotes: List<String> = emptyList(),
        imageDataUrl: String? = null,
    ) = L2ChatRequest(
        endpoint = "https://api.example.com/v1/chat/completions",
        apiKey = "sk-test-key",
        model = "demo-model",
        systemPrompt = "系统提示",
        userText = text,
        module = module,
        sourceLabel = sourceLabel,
        redacted = redacted,
        privateNotes = privateNotes,
        imageDataUrl = imageDataUrl,
    )

    @Test
    fun success_recordsAuditWithModuleRedactedSummaryAndUsage() = runTest {
        delegate.response = Result.success(
            """{"choices":[{"message":{"content":"RECOMMEND"}}],"usage":{"prompt_tokens":12,"completion_tokens":8,"total_tokens":20}}""",
        )

        val result = transport().postChatCompletion(
            request(module = AiModule.DAILY_RECOMMENDATION, text = "坚果铺｜每日坚果", redacted = true),
        )

        assertThat(result.isSuccess).isTrue()
        val logs = auditRepository.observeLogs().first()
        assertThat(logs).hasSize(1)
        with(logs.first()) {
            assertThat(module).isEqualTo(AiModule.DAILY_RECOMMENDATION)
            assertThat(sourceLabel).isEqualTo("手动导入")
            assertThat(redacted).isTrue()
            assertThat(summary).isEqualTo("坚果铺｜每日坚果")
            assertThat(outcome).isEqualTo(AiEgressOutcome.SUCCESS)
            assertThat(modelResult).isEqualTo("RECOMMEND")
            assertThat(usage).isEqualTo(TokenUsage(12, 8, 20))
        }
        val today = usageRepository.observeTodayByModule().first()
        assertThat(today[AiModule.DAILY_RECOMMENDATION]).isEqualTo(TokenUsage(12, 8, 20))
    }

    @Test
    fun failure_recordsAuditWithFailureOutcomeAndZeroUsageAndPropagatesResult() = runTest {
        delegate.response = Result.failure(IllegalStateException("网络不可用"))

        val result = transport().postChatCompletion(request(module = AiModule.PURCHASE_ADVICE))

        assertThat(result.isFailure).isTrue()
        val logs = auditRepository.observeLogs().first()
        assertThat(logs).hasSize(1)
        with(logs.first()) {
            assertThat(module).isEqualTo(AiModule.PURCHASE_ADVICE)
            assertThat(outcome).isEqualTo(AiEgressOutcome.FAILURE)
            assertThat(modelResult).isEqualTo("网络不可用")
            assertThat(usage).isEqualTo(TokenUsage.ZERO)
        }
        val today = usageRepository.observeTodayByModule().first()
        assertThat(today[AiModule.PURCHASE_ADVICE]).isEqualTo(TokenUsage.ZERO)
    }

    @Test
    fun missingUsage_recordsZeroWithoutBreakingMainFlow() = runTest {
        delegate.response = Result.success(
            """{"choices":[{"message":{"content":"商家：测试商家"}}]}""",
        )

        val result = transport().postChatCompletion(request(module = AiModule.VISION))

        assertThat(result.isSuccess).isTrue()
        val logs = auditRepository.observeLogs().first()
        assertThat(logs.single().usage).isEqualTo(TokenUsage.ZERO)
        val today = usageRepository.observeTodayByModule().first()
        assertThat(today[AiModule.VISION]).isEqualTo(TokenUsage.ZERO)
    }

    @Test
    fun privateNote_strippedFromOutboundRequestAndAuditSummary() = runTest {
        val secret = "老板留的暗号m9x2"
        delegate.response = Result.success(
            """{"choices":[{"message":{"content":"OK"}}],"usage":{"prompt_tokens":3,"completion_tokens":2,"total_tokens":5}}""",
        )

        val result = transport().postChatCompletion(
            request(
                text = "坚果铺｜备注：$secret；每日坚果",
                redacted = false,
                privateNotes = listOf(secret),
            ),
        )

        assertThat(result.isSuccess).isTrue()
        val outbound = delegate.requests.single()
        assertThat(outbound.userText).doesNotContain(secret)
        val logs = auditRepository.observeLogs().first()
        assertThat(logs.single().summary).doesNotContain(secret)
        // 业务文本仍在摘要里。
        assertThat(logs.single().summary).contains("坚果铺")
        assertThat(logs.single().summary).contains("每日坚果")
    }

    @Test
    fun imageOnly_recordsImagePlaceholderSummary() = runTest {
        delegate.response = Result.success(
            """{"choices":[{"message":{"content":"商家：测试商家"}}]}""",
        )

        transport().postChatCompletion(
            request(text = "", imageDataUrl = "data:image/png;base64,abc"),
        )

        val logs = auditRepository.observeLogs().first()
        assertThat(logs.single().summary).isEqualTo("[图片：多模态直传]")
    }

    @Test
    fun redactionEnabled_redactsPhoneOrderRoomAndMarksAuditRedacted() = runTest {
        delegate.response = Result.success(
            """{"choices":[{"message":{"content":"OK"}}],"usage":{"prompt_tokens":3,"completion_tokens":2,"total_tokens":5}}""",
        )
        redactEnabled = true
        val raw = "送到 3栋302室 联系 13812345678 订单号 2024120812345678901 甜品商家A"

        transport().postChatCompletion(request(text = raw, redacted = true))

        val outbound = delegate.requests.single()
        assertThat(outbound.redacted).isTrue()
        assertThat(outbound.userText).doesNotContain("13812345678")
        assertThat(outbound.userText).doesNotContain("2024120812345678901")
        assertThat(outbound.userText).doesNotContain("302室")
        // 校园楼栋取餐点原样保留。
        assertThat(outbound.userText).contains("3栋")
        val log = auditRepository.observeLogs().first().single()
        assertThat(log.redacted).isTrue()
        assertThat(log.summary).doesNotContain("13812345678")
        assertThat(log.summary).doesNotContain("302室")
    }

    @Test
    fun redactionDisabled_sendsRawTextAndMarksAuditNotRedacted() = runTest {
        delegate.response = Result.success(
            """{"choices":[{"message":{"content":"OK"}}],"usage":{"prompt_tokens":3,"completion_tokens":2,"total_tokens":5}}""",
        )
        redactEnabled = false
        val raw = "送到 3栋302室 联系 13812345678 订单号 2024120812345678901 甜品商家A"

        transport().postChatCompletion(request(text = raw, redacted = false))

        val outbound = delegate.requests.single()
        assertThat(outbound.redacted).isFalse()
        assertThat(outbound.userText).isEqualTo(raw)
        val log = auditRepository.observeLogs().first().single()
        assertThat(log.redacted).isFalse()
        assertThat(log.summary).isEqualTo(raw)
    }
}
