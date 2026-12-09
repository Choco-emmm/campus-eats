package com.campuseats.notify

import android.content.ComponentName
import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeNotificationReconnectPort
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
 * 监听连接状态编排：正常连接不重绑；断连才经端口请求标准重绑，
 * 且只有重绑调用成功发出后才记录最近一次重绑时间。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationReconnectControllerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var prefsScope: CoroutineScope
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var reconnectPort: FakeNotificationReconnectPort
    private lateinit var clock: FakeClock
    private lateinit var controller: NotificationListenerConnectionController

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("reconnect_prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "prefs.preferences_pb").toOkioPath() },
            ),
            scope = prefsScope,
        )
        preferences = UserPreferencesRepository(dataStore)
        reconnectPort = FakeNotificationReconnectPort()
        clock = FakeClock(1_760_000_000_000L)
        controller = NotificationListenerConnectionController(
            reconnectPort = reconnectPort,
            preferences = preferences,
            clock = clock,
        )
    }

    @After
    fun tearDown() {
        prefsScope.cancel()
    }

    private fun listenerComponent(): ComponentName =
        ComponentName(context, CampusEatsNotificationListenerService::class.java)

    @Test
    fun onDisconnected_requestsRebindAndRecordsRebindTime() = runTest {
        controller.onDisconnected(listenerComponent())

        assertThat(reconnectPort.requestRebindCount).isEqualTo(1)
        assertThat(reconnectPort.lastComponentName).isEqualTo(listenerComponent())
        assertThat(preferences.observePreferences().first().lastNotifyRebindEpochMillis)
            .isEqualTo(clock.nowEpochMillis())
    }

    @Test
    fun onDisconnectedRebindFails_doesNotRecordRebindTime() = runTest {
        reconnectPort.succeed = false

        controller.onDisconnected(listenerComponent())

        assertThat(reconnectPort.requestRebindCount).isEqualTo(1)
        assertThat(preferences.observePreferences().first().lastNotifyRebindEpochMillis).isNull()
    }

    @Test
    fun onConnected_doesNotRequestRebindOrRecordTime() = runTest {
        controller.onConnected()

        assertThat(reconnectPort.requestRebindCount).isEqualTo(0)
        assertThat(preferences.observePreferences().first().lastNotifyRebindEpochMillis).isNull()
    }

    @Test
    fun reconnectAfterPreviousDisconnect_overwritesRecordedTime() = runTest {
        controller.onDisconnected(listenerComponent())
        clock.advanceByMillis(60_000L)
        controller.onDisconnected(listenerComponent())

        assertThat(reconnectPort.requestRebindCount).isEqualTo(2)
        assertThat(preferences.observePreferences().first().lastNotifyRebindEpochMillis)
            .isEqualTo(clock.nowEpochMillis())
    }
}
