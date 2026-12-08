package com.campuseats.notify

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import com.campuseats.storage.UserPreferencesRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationPreferencesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildRepository(): Pair<UserPreferencesRepository, TestScope> {
        val prefsDir = tempFolder.newFolder("prefs")
        val scope = TestScope(UnconfinedTestDispatcher())
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "campus_eats.preferences_pb").toOkioPath() },
            ),
            scope = scope,
        )
        return UserPreferencesRepository(dataStore) to scope
    }

    @Test
    fun whitelistsAndCleanFlagsPersist() = runTest {
        val (repository, scope) = buildRepository()

        repository.setWechatGroupWhitelist(listOf("甜品团", " 面包群 "))
        repository.setWecomServiceWhitelist(listOf("面包商家D"))
        repository.setWechatServiceNoticeWhitelist(listOf("某买菜小程序"))
        repository.setWeidianMerchantWhitelist(listOf("面包商家B"))
        repository.setWeidianPushChannelEnabled(true)
        repository.setAutoCleanWechatGroup(true)
        repository.setAutoCleanServiceNotice(true)

        val prefs = repository.observePreferences().first()
        assertThat(prefs.wechatGroupWhitelist).containsExactly("甜品团", "面包群")
        assertThat(prefs.wecomServiceWhitelist).containsExactly("面包商家D")
        assertThat(prefs.wechatServiceNoticeWhitelist).containsExactly("某买菜小程序")
        assertThat(prefs.weidianMerchantWhitelist).containsExactly("面包商家B")
        assertThat(prefs.weidianPushChannelEnabled).isTrue()
        assertThat(prefs.autoCleanWechatGroup).isTrue()
        assertThat(prefs.autoCleanServiceNotice).isTrue()
        assertThat(prefs.autoCleanWecomService).isFalse()
        assertThat(prefs.autoCleanWeidian).isFalse()

        val whitelist = prefs.toNotificationWhitelist()
        assertThat(whitelist.wechatGroupNames).containsExactly("甜品团", "面包群")
        assertThat(prefs.autoCleanFor(NotifySource.WECHAT_GROUP)).isTrue()
        assertThat(prefs.autoCleanFor(NotifySource.WEIDIAN)).isFalse()

        scope.cancel()
    }

    @Test
    fun forceCleanFoldedGroup_toggleAddsAndRemoves() = runTest {
        val (repository, scope) = buildRepository()

        repository.setForceCleanFoldedGroup("甜品团", enabled = true)
        assertThat(repository.observePreferences().first().forceCleanFoldedGroups).containsExactly("甜品团")

        repository.setForceCleanFoldedGroup("甜品团", enabled = false)
        assertThat(repository.observePreferences().first().forceCleanFoldedGroups).isEmpty()

        scope.cancel()
    }
}
