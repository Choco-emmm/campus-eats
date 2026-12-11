package com.campuseats.notify

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.capture.GroupBuyCaptureOutcome
import com.campuseats.storage.CaptureAuditLogRepository
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeWakeLockPort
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

/**
 * 通知处理期间 WakeLock 持有与释放：正常路径与异常路径都必须恰好释放一次，不重复释放。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationWakeLockTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var auditRepository: CaptureAuditLogRepository
    private lateinit var prefsScope: CoroutineScope
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var wakeLock: FakeWakeLockPort

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        auditRepository = CaptureAuditLogRepository(database, clock)

        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("wake_lock_prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "prefs.preferences_pb").toOkioPath() },
            ),
            scope = prefsScope,
        )
        preferences = UserPreferencesRepository(dataStore)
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
    fun successfulProcessing_acquiresWakeLockWithTimeoutAndReleasesOnce() = runTest {
        val workingSink = object : NotificationCaptureSink {
            override suspend fun ingestNotification(
                groupKey: String,
                messageId: String,
                text: String,
                epochMillis: Long,
                channelTarget: String?,
                isOwnMessage: Boolean,
            ): GroupBuyCaptureOutcome = GroupBuyCaptureOutcome.Ignored
        }
        val orchestrator = NotificationCaptureOrchestrator(
            sink = workingSink,
            auditRepository = auditRepository,
            preferences = preferences,
            wakeLockPort = wakeLock,
        )

        orchestrator.handle(snap(text = "甜品商家A：明天 11:40 开团下单", id = 1))

        assertThat(wakeLock.acquireCount).isEqualTo(1)
        assertThat(wakeLock.releaseCount).isEqualTo(1)
        assertThat(wakeLock.lastTimeoutMillis).isEqualTo(NotificationCaptureOrchestrator.WAKE_LOCK_TIMEOUT_MILLIS)
    }

    @Test
    fun failingProcessing_releasesWakeLockExactlyOnceWithoutDoubleRelease() = runTest {
        val failingSink = object : NotificationCaptureSink {
            override suspend fun ingestNotification(
                groupKey: String,
                messageId: String,
                text: String,
                epochMillis: Long,
                channelTarget: String?,
                isOwnMessage: Boolean,
            ): GroupBuyCaptureOutcome = throw RuntimeException("db down")
        }
        val orchestrator = NotificationCaptureOrchestrator(
            sink = failingSink,
            auditRepository = auditRepository,
            preferences = preferences,
            wakeLockPort = wakeLock,
        )

        orchestrator.handle(snap(text = "甜品商家A：明天 11:40 开团下单", id = 2))

        assertThat(wakeLock.acquireCount).isEqualTo(1)
        assertThat(wakeLock.releaseCount).isEqualTo(1)
    }

    @Test
    fun rejectedNotification_stillReleasesWakeLockOnce() = runTest {
        val orchestrator = NotificationCaptureOrchestrator(
            sink = object : NotificationCaptureSink {
                override suspend fun ingestNotification(
                    groupKey: String,
                    messageId: String,
                    text: String,
                    epochMillis: Long,
                    channelTarget: String?,
                    isOwnMessage: Boolean,
                ): GroupBuyCaptureOutcome = GroupBuyCaptureOutcome.Ignored
            },
            auditRepository = auditRepository,
            preferences = preferences,
            wakeLockPort = wakeLock,
        )

        orchestrator.handle(
            snap(text = "我刚才下单成功了", id = 3).copy(
                packageName = "com.some.chat.app",
                channelId = "other_channel",
            ),
        )

        assertThat(wakeLock.acquireCount).isEqualTo(1)
        assertThat(wakeLock.releaseCount).isEqualTo(1)
    }

}
