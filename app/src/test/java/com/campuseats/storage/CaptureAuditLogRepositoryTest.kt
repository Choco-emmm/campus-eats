package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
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
class CaptureAuditLogRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var repository: CaptureAuditLogRepository

    private val dayMillis = 24 * 60 * 60_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        repository = CaptureAuditLogRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun latestActivityAuditExpiresEvenWithoutFurtherWrites() = runTest {
        suspend fun record(id: String, word: String) = repository.record(
            "WECHAT_GROUP", null, "甜品群", "下单", "AutoPromoted", false,
            activityId = id, hitKeyword = word, hitOrigin = "GROUP",
        )
        record("one", "接龙")
        val latest = record("one", "下单")
        record("two", "开团")
        for (outcome in listOf("CutoffUpdated", "ClosedExisting")) {
            repository.record(null, null, "甜品群", "截单", outcome, false, activityId = "one")
            assertThat(repository.findLatestByActivityId("one")).isEqualTo(latest)
        }
        assertThat(repository.findLatestByActivityId("one")).isEqualTo(latest)
        clock.advanceByMillis(8 * dayMillis)
        assertThat(repository.findLatestByActivityId("one")).isNull()
    }

    @Test
    fun recordsAreLinkedWithSourceOutcomeAndCleanedFlag() = runTest {
        repository.record(
            sourceName = "WECHAT_GROUP",
            channelId = "message_channel_1751631527047",
            title = "甜品团",
            bodyPreview = "明天开团",
            outcome = "LeadCreated",
            cleaned = false,
            leadId = "lead-1",
        )

        val logs = repository.observeLogs().first()
        assertThat(logs).hasSize(1)
        with(logs.first()) {
            assertThat(sourceName).isEqualTo("WECHAT_GROUP")
            assertThat(channelId).isEqualTo("message_channel_1751631527047")
            assertThat(title).isEqualTo("甜品团")
            assertThat(outcome).isEqualTo("LeadCreated")
            assertThat(cleaned).isFalse()
            assertThat(leadId).isEqualTo("lead-1")
        }
    }

    @Test
    fun record_persistsHitKeywordAndOrigin() = runTest {
        repository.record(
            sourceName = "WECHAT_GROUP",
            channelId = null,
            title = "甜品团",
            bodyPreview = "参团接龙",
            outcome = "LeadCreated",
            cleaned = false,
            hitKeyword = "接龙",
            hitOrigin = "GLOBAL",
        )

        val logs = repository.observeLogs().first()
        assertThat(logs).hasSize(1)
        with(logs.first()) {
            assertThat(hitKeyword).isEqualTo("接龙")
            assertThat(hitOrigin).isEqualTo("GLOBAL")
        }
    }

    @Test
    fun prunesRecordsOlderThanSevenDays_keepsRecent() = runTest {
        repository.record("WECHAT_GROUP", null, "旧群", "旧消息", "Ignored", cleaned = false)

        clock.advanceByMillis(8 * dayMillis)
        repository.record("WEIDIAN", null, "新商家", "新消息", "LeadCreated", cleaned = false)

        repository.pruneExpired()
        val logs = repository.observeLogs().first()
        assertThat(logs).hasSize(1)
        assertThat(logs.first().title).isEqualTo("新商家")
    }

    @Test
    fun recordsWithinSevenDaysAreKept() = runTest {
        repository.record("WECHAT_GROUP", null, "一周内", "消息", "Ignored", cleaned = false)

        clock.advanceByMillis(6 * dayMillis + 23 * 60 * 60_000L)
        repository.pruneExpired()

        assertThat(repository.observeLogs().first()).hasSize(1)
    }

    @Test
    fun clearAll_removesEveryLog() = runTest {
        repeat(3) {
            repository.record("WECHAT_GROUP", null, "群$it", "消息", "Ignored", cleaned = false)
        }
        assertThat(repository.observeLogs().first()).hasSize(3)

        repository.clearAll()

        assertThat(repository.observeLogs().first()).isEmpty()
    }

    @Test
    fun auditBodyPreview_isRedactedAtWriteTime_noRecoverableRawFragment() = runTest {
        val sensitiveBody = "联系人 13800138000，订单号 1234567890123，" +
            "收货地址 广州市天河区大学城内环东路1号，三饭 301 室，吐司 x2 ¥13.80"

        repository.record(
            sourceName = "WECHAT_GROUP",
            channelId = null,
            title = "甜品团",
            bodyPreview = sensitiveBody,
            outcome = "LeadCreated",
            cleaned = false,
        )

        val logs = repository.observeLogs().first()
        val preview = logs.single().bodyPreview.orEmpty()
        // 手机号 / 订单号 / 地址 / 房间号原文片段均不得落库；脱敏摘要不可还原。
        assertThat(preview).doesNotContain("13800138000")
        assertThat(preview).doesNotContain("1234567890123")
        assertThat(preview).doesNotContain("内环东路1号")
        assertThat(preview).doesNotContain("301 室")
        assertThat(preview).contains("已隐藏")
    }

    @Test
    fun auditPreview_after48hTtl_keepsOnlyRedactedSummary() = runTest {
        val sensitiveBody = "联系人 13800138000，订单号 1234567890123，收货地址 广州市天河区内环东路1号"

        repository.record(
            sourceName = "WECHAT_GROUP",
            channelId = null,
            title = "甜品团",
            bodyPreview = sensitiveBody,
            outcome = "LeadCreated",
            cleaned = false,
        )

        // 超过 48h（收件箱原文已由 TTL 整行清理），审计摘要保留 7 天但只存脱敏版。
        clock.advanceByMillis(49 * 60 * 60_000L)
        repository.pruneExpired()

        val logs = repository.observeLogs().first()
        assertThat(logs).hasSize(1)
        val preview = logs.single().bodyPreview.orEmpty()
        assertThat(preview).doesNotContain("13800138000")
        assertThat(preview).doesNotContain("1234567890123")
        assertThat(preview).doesNotContain("内环东路1号")
    }

    @Test
    fun legacyRejectedRows_areNotSurfacedAndCanBePurged() = runTest {
        repository.record(
            sourceName = "WECHAT_GROUP",
            channelId = "message_channel_1",
            title = "旧群",
            bodyPreview = "私聊正文",
            outcome = "Rejected",
            cleaned = false,
            rejectReason = "NOT_WHITELISTED",
        )
        repository.record("WECHAT_GROUP", null, "甜品团", "明天开团", "LeadCreated", cleaned = false)

        val logs = repository.observeLogs().first()

        assertThat(logs).hasSize(1)
        assertThat(logs.first().outcome).isEqualTo("LeadCreated")

        repository.purgeLegacyRejections()

        assertThat(database.captureAuditLogDao().getAll().map { it.outcome })
            .containsExactly("LeadCreated")
    }
}
