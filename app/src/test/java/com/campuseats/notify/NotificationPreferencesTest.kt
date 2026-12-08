package com.campuseats.notify

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import com.campuseats.parser.GroupBuyKeywords
import com.campuseats.parser.LocalKeywordCategory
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
    fun ignoredSources_addRemoveAndPersist() = runTest {
        val (repository, scope) = buildRepository()

        repository.addIgnoredSource("  甜品团 ")
        repository.addIgnoredSource("面包客服")
        repository.addIgnoredSource("   ")

        assertThat(repository.observePreferences().first().ignoredSources)
            .containsExactly("甜品团", "面包客服")

        repository.removeIgnoredSource("甜品团")
        assertThat(repository.observePreferences().first().ignoredSources)
            .containsExactly("面包客服")

        scope.cancel()
    }

    @Test
    fun ignoredSources_feedNotificationPolicy() = runTest {
        val (repository, scope) = buildRepository()

        repository.setIgnoredSources(listOf(" 甜品团 ", "面包客服"))

        val policy = repository.observePreferences().first().toNotificationPolicy()
        assertThat(policy.ignoredSources).containsExactly("甜品团", "面包客服")

        scope.cancel()
    }

    @Test
    fun localCaptureRules_carryThreeCategoriesOfCustomization() = runTest {
        val (repository, scope) = buildRepository()

        repository.addCustomKeyword(LocalKeywordCategory.OPEN, "出炉")
        repository.addCustomKeyword(LocalKeywordCategory.STOP, "关团")
        repository.addCustomKeyword(LocalKeywordCategory.BLOCK, "广告")
        repository.disableBuiltInKeyword(LocalKeywordCategory.OPEN, "开团")
        repository.disableBuiltInKeyword(LocalKeywordCategory.STOP, "截单")
        repository.disableBuiltInKeyword(LocalKeywordCategory.BLOCK, "[转账]")
        repository.disableBuiltInKeyword(LocalKeywordCategory.BLOCK, "已收款")

        val rules = repository.observePreferences().first().toLocalCaptureRules()

        assertThat(rules.extraOpenKeywords).containsExactly("出炉")
        assertThat(rules.extraStopKeywords).containsExactly("关团")
        assertThat(rules.extraIgnoreKeywords).containsExactly("广告")
        assertThat(rules.disabledBuiltInKeywords(LocalKeywordCategory.OPEN)).containsExactly("开团")
        assertThat(rules.disabledBuiltInKeywords(LocalKeywordCategory.STOP)).containsExactly("截单")
        assertThat(rules.disabledBuiltInKeywords(LocalKeywordCategory.BLOCK))
            .containsExactly("[转账]", "已收款")

        assertThat(GroupBuyKeywords.hasOpenAction("明天 11:40 开团", rules)).isFalse()
        assertThat(GroupBuyKeywords.hasOpenAction("明天 11:40 出炉", rules)).isTrue()
        assertThat(GroupBuyKeywords.hasStopAction("现在截单", rules)).isFalse()
        assertThat(GroupBuyKeywords.isNoise("[转账] 已收款", rules)).isFalse()

        scope.cancel()
    }
}
