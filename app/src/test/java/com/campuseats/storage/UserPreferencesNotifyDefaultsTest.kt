package com.campuseats.storage

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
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
import java.io.File

/**
 * 通知加固相关偏好的默认值与持久化：保活通知开关默认关闭，三步引导默认未看过，重绑时间默认空。
 */
class UserPreferencesNotifyDefaultsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var prefsScope: CoroutineScope
    private lateinit var preferences: UserPreferencesRepository

    @Before
    fun setUp() {
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("notify_defaults_prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "prefs.preferences_pb").toOkioPath() },
            ),
            scope = prefsScope,
        )
        preferences = UserPreferencesRepository(dataStore)
    }

    @After
    fun tearDown() {
        prefsScope.cancel()
    }

    @Test
    fun freshDataStore_keepAliveNotificationDefaultsOff() = runTest {
        val defaults = preferences.observePreferences().first()

        assertThat(defaults.keepAliveNotificationEnabled).isFalse()
    }

    @Test
    fun freshDataStore_notifyGuideDefaultsUnseenAndRebindTimeNull() = runTest {
        val defaults = preferences.observePreferences().first()

        assertThat(defaults.notifyGuideSeen).isFalse()
        assertThat(defaults.lastNotifyRebindEpochMillis).isNull()
    }

    @Test
    fun keepAliveToggle_persistsAcrossReads() = runTest {
        preferences.setKeepAliveNotificationEnabled(true)

        assertThat(preferences.observePreferences().first().keepAliveNotificationEnabled).isTrue()

        preferences.setKeepAliveNotificationEnabled(false)
        assertThat(preferences.observePreferences().first().keepAliveNotificationEnabled).isFalse()
    }

    @Test
    fun guideSeenMark_persistsAfterBeingDismissed() = runTest {
        preferences.markNotifyGuideSeen()

        assertThat(preferences.observePreferences().first().notifyGuideSeen).isTrue()
    }

    @Test
    fun rebindTime_persistsEpochMillis() = runTest {
        preferences.setLastNotifyRebindEpochMillis(1_760_000_060_000L)

        assertThat(preferences.observePreferences().first().lastNotifyRebindEpochMillis)
            .isEqualTo(1_760_000_060_000L)
    }
}
