package com.campuseats.core

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import com.campuseats.parser.L2ChatRequest
import com.campuseats.parser.L2Transport
import com.campuseats.parser.SecretStore
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.testutil.FakeVisionOverrideStore
import com.campuseats.testutil.FakeVisionProbeCache
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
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
import java.util.concurrent.Executors

private class RecordingOnlinePort : NetworkAvailabilityPort {
    var lastThreadName: String? = null
    var callCount = 0

    override fun isOnline(): Boolean {
        callCount++
        lastThreadName = Thread.currentThread().name
        return true
    }
}

private class InMemorySecretStore : SecretStore {
    var value: String? = null

    override fun read(): String? = value
    override fun write(value: String) { this.value = value }
    override fun clear() { value = null }
}

private object StubTransport : L2Transport {
    override suspend fun postChatCompletion(request: L2ChatRequest): Result<String> = Result.success("")
}

/**
 * 联网探测必须落在 IO 调度器上，不能在主线程做 ConnectivityManager binder IPC；
 * 经可注入的调度器记录探测所在线程名断言。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VisionEnvironmentResolverTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var prefsScope: CoroutineScope
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var online: RecordingOnlinePort
    private lateinit var probe: ModelSettingsProbeService
    private val ioDispatcher: ExecutorCoroutineDispatcher =
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "vision-io") }
            .asCoroutineDispatcher()

    @Before
    fun setUp() {
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dir = tempFolder.newFolder("prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(dir, "prefs.pb").toOkioPath() },
            ),
            scope = prefsScope,
        )
        preferences = UserPreferencesRepository(dataStore)
        online = RecordingOnlinePort()
        probe = ModelSettingsProbeService(StubTransport, FakeVisionProbeCache(), FakeVisionOverrideStore())
    }

    @After
    fun tearDown() {
        prefsScope.cancel()
        ioDispatcher.close()
    }

    @Test
    fun onlineProbe_runsOnInjectedIoDispatcherNotMainThread() = runTest {
        val resolver = VisionEnvironmentResolver(
            preferences = preferences,
            secretStore = InMemorySecretStore(),
            probe = probe,
            online = online,
            ioDispatcher = ioDispatcher,
        )

        val env = resolver.current()

        assertThat(online.callCount).isEqualTo(1)
        assertThat(online.lastThreadName).isEqualTo("vision-io")
        assertThat(online.lastThreadName).isNotEqualTo("main")
        assertThat(env.isOnline).isTrue()
    }
}
