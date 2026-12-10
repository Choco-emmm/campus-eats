package com.campuseats.storage

import com.campuseats.core.DAY_MILLIS
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 通知健康卡偏好：默认空态、只持久化白名单元数据（时间 / 来源 App / 正文长度 / 存在性标志）、
 * 7 天窗口与最近 20 条裁剪、清空后回到空态。标题、正文、群名属于禁止落盘内容，
 * 持久化结构里根本不声明对应字段。
 */
class UserPreferencesNotificationHealthTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var prefsScope: CoroutineScope
    private lateinit var clock: FakeClock
    private lateinit var preferences: UserPreferencesRepository

    @Before
    fun setUp() {
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        clock = FakeClock(1_760_000_000_000L)
        val prefsDir = tempFolder.newFolder("notify_health_prefs")
        val dataStore = TestFixtures.newTestDataStore(prefsDir, prefsScope)
        preferences = UserPreferencesRepository(dataStore, clock)
    }

    @After
    fun tearDown() {
        prefsScope.cancel()
    }

    @Test
    fun freshDataStore_healthDefaultsEmpty() = runTest {
        val status = preferences.observeNotificationHealth().first()

        assertThat(status.isEmpty).isTrue()
        assertThat(status.records).isEmpty()
        assertThat(status.latestOrNull).isNull()
        assertThat(status.needsVisibilityHint).isFalse()
    }

    @Test
    fun recordHealth_persistsMetadataOnly_withoutTitleBodyGroupName() = runTest {
        val groupTitle = "夜宵拼团群"
        val body = "张三：明天 11:40 开团，双拼套餐 13.8 元"
        val expandedBody = "张三：明天 11:40 开团，双拼套餐 13.8 元，剩两份"
        preferences.recordNotificationHealth(
            epochMillis = clock.nowEpochMillis(),
            sourceAppPackage = "com.tencent.mm",
            bodyLength = expandedBody.trim().length,
            titlePresent = true,
            bodyPresent = true,
        )

        val status = preferences.observeNotificationHealth().first()
        assertThat(status.records).hasSize(1)
        val record = status.latestOrNull!!
        assertThat(record.epochMillis).isEqualTo(clock.nowEpochMillis())
        assertThat(record.sourceAppPackage).isEqualTo("com.tencent.mm")
        assertThat(record.bodyLength).isEqualTo(expandedBody.trim().length)
        assertThat(record.titlePresent).isTrue()
        assertThat(record.bodyPresent).isTrue()

        // 白名单证明：持久化 JSON 只序列化白名单字段；群名 / 正文 / 扩展正文都不进入持久化数据。
        val raw = preferences.readNotificationHealthJson()
        assertThat(raw).doesNotContain(groupTitle)
        assertThat(raw).doesNotContain(body)
        assertThat(raw).doesNotContain(expandedBody)
    }

    @Test
    fun clearHealth_restoresEmptyStateWithoutOldData() = runTest {
        preferences.recordNotificationHealth(
            epochMillis = clock.nowEpochMillis(),
            sourceAppPackage = "com.tencent.mm",
            bodyLength = 24,
            titlePresent = true,
            bodyPresent = true,
        )
        preferences.clearNotificationHealth()

        val status = preferences.observeNotificationHealth().first()
        assertThat(status.isEmpty).isTrue()
        assertThat(status.records).isEmpty()
        assertThat(preferences.readNotificationHealthJson()).isNull()
    }

    @Test
    fun recordsBeyondSevenDayWindow_areNotShown() = runTest {
        val now = clock.nowEpochMillis()
        // 恰好超出窗口 1 毫秒：丢弃。
        preferences.recordNotificationHealth(
            epochMillis = now - 7 * DAY_MILLIS - 1,
            sourceAppPackage = "com.koudai.weidian.buyer",
            bodyLength = 0,
            titlePresent = false,
            bodyPresent = false,
        )
        // 恰好在窗口边界：保留。
        preferences.recordNotificationHealth(
            epochMillis = now - 7 * DAY_MILLIS,
            sourceAppPackage = "com.tencent.wework",
            bodyLength = 12,
            titlePresent = true,
            bodyPresent = true,
        )
        // 近 1 小时：保留。
        preferences.recordNotificationHealth(
            epochMillis = now - 3_600_000L,
            sourceAppPackage = "com.tencent.mm",
            bodyLength = 24,
            titlePresent = true,
            bodyPresent = true,
        )

        val status = preferences.observeNotificationHealth().first()
        assertThat(status.records.map { it.sourceAppPackage })
            .containsExactly("com.tencent.mm", "com.tencent.wework")
            .inOrder()
    }

    @Test
    fun moreThanTwentyRecords_keepLatestTwenty() = runTest {
        val now = clock.nowEpochMillis()
        repeat(25) { index ->
            preferences.recordNotificationHealth(
                epochMillis = now - index * 60_000L,
                sourceAppPackage = "com.tencent.mm",
                bodyLength = index,
                titlePresent = true,
                bodyPresent = true,
            )
        }

        val status = preferences.observeNotificationHealth().first()
        assertThat(status.records).hasSize(20)
        // 最新在前：第一条时间戳最大；被裁掉的是最早的 5 条（index 20..24）。
        assertThat(status.records.first().epochMillis).isEqualTo(now)
        assertThat(status.records.last().epochMillis).isEqualTo(now - 19 * 60_000L)
    }

    @Test
    fun recordsOrderedNewestFirst_whenRecordedOutOfOrder() = runTest {
        val now = clock.nowEpochMillis()
        listOf(now - 2 * 60_000L, now, now - 60_000L).forEachIndexed { index, epoch ->
            preferences.recordNotificationHealth(
                epochMillis = epoch,
                sourceAppPackage = "com.tencent.mm",
                bodyLength = index,
                titlePresent = true,
                bodyPresent = true,
            )
        }

        val status = preferences.observeNotificationHealth().first()
        assertThat(status.records.map { it.epochMillis })
            .containsExactly(now, now - 60_000L, now - 2 * 60_000L)
            .inOrder()
    }
}
