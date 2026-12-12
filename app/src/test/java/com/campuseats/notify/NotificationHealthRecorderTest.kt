package com.campuseats.notify

import com.campuseats.storage.UserPreferencesRepository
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
 * 通知健康元数据记录：只抽取时间、来源 App、正文长度与存在性标志；标题文本、正文文本、群名不落盘。
 * 标黄条件按「标题为空 OR 正文为空」的四组真值表覆盖。
 */
class NotificationHealthRecorderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var prefsScope: CoroutineScope
    private lateinit var clock: FakeClock
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var recorder: NotificationHealthRecorder

    @Before
    fun setUp() {
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        clock = FakeClock(1_760_000_000_000L)
        val prefsDir = tempFolder.newFolder("health_recorder_prefs")
        val dataStore = TestFixtures.newTestDataStore(prefsDir, prefsScope)
        preferences = UserPreferencesRepository(dataStore, clock)
        recorder = NotificationHealthRecorder(preferences)
    }

    @After
    fun tearDown() {
        prefsScope.cancel()
    }

    private fun snap(
        packageName: String = "com.tencent.mm",
        title: String?,
        text: String?,
        expandedText: String? = null,
        id: Int = 1,
        postTimeMillis: Long = 1_760_000_060_000L,
    ) = NotificationSnapshot(
        packageName = packageName,
        channelId = "message_channel_1751631527047",
        category = "msg",
        title = title,
        text = text,
        expandedText = expandedText,
        key = "0|$packageName|$id|null|10001",
        tag = null,
        id = id,
        postTimeMillis = postTimeMillis,
    )

    @Test
    fun record_storesMetadataOnly_forNotificationWithGroupTitleAndBody() = runTest {
        val groupTitle = "夜宵拼团群"
        val body = "张三：明天 11:40 开团，双拼套餐 13.8 元"
        val expandedBody = "张三：明天 11:40 开团，双拼套餐 13.8 元，剩两份"
        recorder.record(
            snap(
                title = groupTitle,
                text = body,
                expandedText = expandedBody,
            )
        )

        val status = preferences.observeNotificationHealth().first()
        val record = status.latestOrNull!!
        assertThat(record.epochMillis).isEqualTo(1_760_000_060_000L)
        assertThat(record.sourceAppPackage).isEqualTo("com.tencent.mm")
        assertThat(record.titlePresent).isTrue()
        assertThat(record.bodyPresent).isTrue()
        assertThat(record.bodyLength).isEqualTo(expandedBody.trim().length)

        // 白名单证明：持久化结构（NotificationHealthRecord 构造参数）只声明时间戳 / 来源 App /
        // 正文长度 / 标题存在标志 / 正文存在标志，不声明标题 / 正文 / 群名字段；群名与正文文本都不进入持久化数据。
        val raw = preferences.readNotificationHealthJson()
        assertThat(raw).doesNotContain(groupTitle)
        assertThat(raw).doesNotContain(body)
        assertThat(raw).doesNotContain(expandedBody)
    }

    @Test
    fun visibilityWarning_followsTitleOrBodyEmptyTruthTable() = runTest {
        val cases = listOf(
            WarningCase(title = "夜宵拼团群", text = "明天 11:40 开团", expectedWarning = false),
            WarningCase(title = null, text = "明天 11:40 开团", expectedWarning = true),
            WarningCase(title = "夜宵拼团群", text = "", expectedWarning = true),
            WarningCase(title = null, text = "", expectedWarning = true),
        )

        cases.forEachIndexed { index, case ->
            recorder.record(snap(title = case.title, text = case.text, id = index + 1))
            val status = preferences.observeNotificationHealth().first()
            assertThat(status.needsVisibilityHint)
                .isEqualTo(case.expectedWarning)
        }
    }

    @Test
    fun record_withBlankTitleAndBody_reportsMissingContentAndZeroLength() = runTest {
        recorder.record(snap(title = null, text = ""))

        val status = preferences.observeNotificationHealth().first()
        val record = status.latestOrNull!!
        assertThat(record.titlePresent).isFalse()
        assertThat(record.bodyPresent).isFalse()
        assertThat(record.bodyLength).isEqualTo(0)
        assertThat(status.needsVisibilityHint).isTrue()
    }

    @Test
    fun record_orderStatusNoise_persistsMetadataOnly() = runTest {
        val groupTitle = "群接龙"
        val body = "群接龙: 下单成功"
        recorder.record(snap(title = groupTitle, text = body))

        val status = preferences.observeNotificationHealth().first()
        val record = status.latestOrNull!!
        // 噪声通知在健康卡只留下元数据：时间 / 来源 App 包名 / 正文长度 / 存在性标志。
        assertThat(record.epochMillis).isEqualTo(1_760_000_060_000L)
        assertThat(record.sourceAppPackage).isEqualTo("com.tencent.mm")
        assertThat(record.titlePresent).isTrue()
        assertThat(record.bodyPresent).isTrue()
        assertThat(record.bodyLength).isEqualTo(body.trim().length)

        val raw = preferences.readNotificationHealthJson()
        assertThat(raw).doesNotContain("下单成功")
        assertThat(raw).doesNotContain(groupTitle)
    }

    @Test
    fun clearHealth_removesRecordedMetadata() = runTest {
        recorder.record(snap(title = "夜宵拼团群", text = "明天 11:40 开团"))
        recorder.clear()

        val status = preferences.observeNotificationHealth().first()
        assertThat(status.isEmpty).isTrue()
        assertThat(status.records).isEmpty()
        assertThat(status.latestOrNull).isNull()
    }

    private data class WarningCase(
        val title: String?,
        val text: String?,
        val expectedWarning: Boolean,
    )
}
