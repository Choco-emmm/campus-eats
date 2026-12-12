package com.campuseats.notify

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.test.core.app.ApplicationProvider
import com.campuseats.capture.GroupBuyCaptureOutcome
import com.campuseats.storage.CaptureAuditLogRepository
import com.campuseats.storage.InboxEnqueueRequest
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeWakeLockPort
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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

/** 记录入队请求的 Fake 入队端口。 */
class RecordingInboxEnqueuer : NotificationInboxEnqueuer {
    val requests = mutableListOf<InboxEnqueueRequest>()
    override suspend fun enqueue(request: InboxEnqueueRequest) {
        requests += request
    }
}

/** 计数 Fake 捕获链路：验证采集段不回喂同步解析。 */
class CountingCaptureSink : NotificationCaptureSink {
    var calls = 0
    override suspend fun ingestNotification(
        groupKey: String,
        messageId: String,
        text: String,
        epochMillis: Long,
        channelTarget: String?,
        isOwnMessage: Boolean,
    ): GroupBuyCaptureOutcome {
        calls++
        return GroupBuyCaptureOutcome.Ignored
    }
}

/**
 * 两段式采集段：白名单判定通过后毫秒级入队，唤醒锁恰好释放一次；
 * 不等网络 / 模型，同步捕获链路不被调用。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationInboxEnqueueOrchestratorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var auditRepository: CaptureAuditLogRepository
    private lateinit var prefsScope: CoroutineScope
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var enqueuer: RecordingInboxEnqueuer
    private lateinit var sink: CountingCaptureSink
    private lateinit var wakeLock: FakeWakeLockPort

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = TestFixtures.newInMemoryDb(context)
        clock = FakeClock(1_760_000_000_000L)
        auditRepository = CaptureAuditLogRepository(database, clock)

        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("inbox_prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "prefs.preferences_pb").toOkioPath() },
            ),
            scope = prefsScope,
        )
        preferences = UserPreferencesRepository(dataStore, clock)

        enqueuer = RecordingInboxEnqueuer()
        sink = CountingCaptureSink()
        wakeLock = FakeWakeLockPort()
    }

    @After
    fun tearDown() {
        prefsScope.cancel()
        database.close()
    }

    private fun snap(text: String, id: Int) = NotificationSnapshot(
        packageName = "com.tencent.mm",
        channelId = "message_channel_1751631527047",
        category = "msg",
        title = "甜品团",
        text = text,
        key = "0|com.tencent.mm|$id|null|10001",
        tag = null,
        id = id,
        postTimeMillis = clock.nowEpochMillis(),
    )

    @Test
    fun acceptedNotification_enqueuesReleasesWakeLock_andSkipsSyncCapture() = runTest {
        val orchestrator = NotificationCaptureOrchestrator(
            sink = sink,
            auditRepository = auditRepository,
            preferences = preferences,
            wakeLockPort = wakeLock,
            inboxEnqueuer = enqueuer,
        )

        val result = orchestrator.handle(snap("甜品商家A：明天 11:40 开团下单", id = 1))

        // 入队一条，载荷携带来源键与正文。
        assertThat(enqueuer.requests).hasSize(1)
        val request = enqueuer.requests.single()
        assertThat(request.sourceKey).isEqualTo("甜品团")
        assertThat(request.text).contains("11:40 开团下单")
        assertThat(request.epochMillis).isEqualTo(clock.nowEpochMillis())
        // 采集段不回喂同步解析：捕获链路零调用，结果暂不落库。
        assertThat(sink.calls).isEqualTo(0)
        assertThat(result.outcome).isNull()
        // 唤醒锁恰好 acquire / release 各一次。
        assertThat(wakeLock.acquireCount).isEqualTo(1)
        assertThat(wakeLock.releaseCount).isEqualTo(1)
    }

    @Test
    fun rejectedNotification_isNotEnqueued() = runTest {
        val orchestrator = NotificationCaptureOrchestrator(
            sink = sink,
            auditRepository = auditRepository,
            preferences = preferences,
            wakeLockPort = wakeLock,
            inboxEnqueuer = enqueuer,
        )

        orchestrator.handle(
            snap("我刚才下单成功了", id = 2).copy(packageName = "com.some.chat.app", channelId = "other_channel"),
        )

        assertThat(enqueuer.requests).isEmpty()
        assertThat(sink.calls).isEqualTo(0)
        assertThat(wakeLock.acquireCount).isEqualTo(1)
        assertThat(wakeLock.releaseCount).isEqualTo(1)
    }

    @Test
    fun enqueueFailure_isRecordedAsFailedAuditWithoutThrowing() = runTest {
        // 入队抛异常：采集段只留失败审计标记，不落正文、不清通知，也不把异常抛出监听链路。
        val failingEnqueuer = object : NotificationInboxEnqueuer {
            override suspend fun enqueue(request: InboxEnqueueRequest) {
                throw RuntimeException("db down")
            }
        }
        val orchestrator = NotificationCaptureOrchestrator(
            sink = sink,
            auditRepository = auditRepository,
            preferences = preferences,
            wakeLockPort = wakeLock,
            inboxEnqueuer = failingEnqueuer,
        )

        val result = orchestrator.handle(snap("甜品商家A：明天 11:40 开团下单", id = 3))

        assertThat(result.outcome).isNull()
        val logs = auditRepository.observeLogs().first()
        assertThat(logs).hasSize(1)
        assertThat(logs.single().outcome).isEqualTo("Failed")
        assertThat(wakeLock.releaseCount).isEqualTo(1)
    }
}
