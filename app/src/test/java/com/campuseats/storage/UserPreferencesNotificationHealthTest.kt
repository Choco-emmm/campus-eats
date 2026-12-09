package com.campuseats.storage

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import com.campuseats.notify.NotificationHealthStatus
import com.campuseats.notify.toNotificationHealthStatus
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
 * 通知健康卡偏好：默认空态、只持久化元数据（时间 / 来源 App / 正文长度 / 存在性标志）、清空后回到空态。
 * 标题、正文、群名属于禁止落盘内容，持久化结构里根本不声明对应字段。
 */
class UserPreferencesNotificationHealthTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var prefsScope: CoroutineScope
    private lateinit var preferences: UserPreferencesRepository

    @Before
    fun setUp() {
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("notify_health_prefs")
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
    fun freshDataStore_healthDefaultsEmpty() = runTest {
        val status = preferences.observePreferences().first().toNotificationHealthStatus()

        assertThat(status.isEmpty).isTrue()
        assertThat(status.lastNotifiedEpochMillis).isNull()
        assertThat(status.sourceAppPackage).isNull()
        assertThat(status.bodyLength).isEqualTo(0)
        assertThat(status.titlePresent).isFalse()
        assertThat(status.bodyPresent).isFalse()
    }

    @Test
    fun recordHealth_persistsMetadataOnly_withoutTitleBodyGroupName() = runTest {
        preferences.recordNotificationHealth(
            epochMillis = 1_760_000_060_000L,
            sourceAppPackage = "com.tencent.mm",
            bodyLength = 24,
            titlePresent = true,
            bodyPresent = true,
        )

        val status = preferences.observePreferences().first().toNotificationHealthStatus()
        assertThat(status.lastNotifiedEpochMillis).isEqualTo(1_760_000_060_000L)
        assertThat(status.sourceAppPackage).isEqualTo("com.tencent.mm")
        assertThat(status.bodyLength).isEqualTo(24)
        assertThat(status.titlePresent).isTrue()
        assertThat(status.bodyPresent).isTrue()

        // 元数据白名单证明：持久化结构（NotificationHealthStatus 构造参数）只声明
        // 时间戳 / 来源 App / 正文长度 / 标题存在标志 / 正文存在标志，不声明标题 / 正文 / 群名 / 会话名字段。
    }

    @Test
    fun clearHealth_restoresEmptyStateWithoutOldData() = runTest {
        preferences.recordNotificationHealth(
            epochMillis = 1_760_000_060_000L,
            sourceAppPackage = "com.tencent.mm",
            bodyLength = 24,
            titlePresent = true,
            bodyPresent = true,
        )
        preferences.clearNotificationHealth()

        val status = preferences.observePreferences().first().toNotificationHealthStatus()
        assertThat(status.isEmpty).isTrue()
        assertThat(status.lastNotifiedEpochMillis).isNull()
        assertThat(status.sourceAppPackage).isNull()
        assertThat(status.bodyLength).isEqualTo(0)
        assertThat(status.titlePresent).isFalse()
        assertThat(status.bodyPresent).isFalse()
    }

    @Test
    fun secondRecord_overwritesPreviousMetadata() = runTest {
        preferences.recordNotificationHealth(
            epochMillis = 1_760_000_000_000L,
            sourceAppPackage = "com.tencent.mm",
            bodyLength = 24,
            titlePresent = true,
            bodyPresent = true,
        )
        preferences.recordNotificationHealth(
            epochMillis = 1_760_000_060_000L,
            sourceAppPackage = "com.koudai.weidian.buyer",
            bodyLength = 0,
            titlePresent = false,
            bodyPresent = false,
        )

        val status = preferences.observePreferences().first().toNotificationHealthStatus()
        assertThat(status.lastNotifiedEpochMillis).isEqualTo(1_760_000_060_000L)
        assertThat(status.sourceAppPackage).isEqualTo("com.koudai.weidian.buyer")
        assertThat(status.bodyLength).isEqualTo(0)
        assertThat(status.titlePresent).isFalse()
        assertThat(status.bodyPresent).isFalse()
    }
}
