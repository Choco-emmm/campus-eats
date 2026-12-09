package com.campuseats.ui.components

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import com.campuseats.core.ChannelLauncher
import com.campuseats.core.LaunchCopy
import com.campuseats.core.PlatformPackages
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.testutil.FakeExternalLaunchPort
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 淘宝整段分享复制后的一次性粘贴提示：首次非阻塞轻提示，后续不再重复弹提示；
 * 淘宝渠道本身不进入待确认引导弹窗。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChannelGuideCoordinatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /** 真实淘宝整段分享文本：口令符号、短链、尾码与中文文案整段保留。 */
    private val taobaoSample =
        "67💲ulUK6kUQ4Oi£ https://m.tb.cn/h.jtYJsYz  HU591 我分享给你了一个超赞的内容，快来看看吧"

    @Test
    fun taobaoPasteHint_shownFirstTimeOnly_andNeverBlocksWithGuide() = runTest {
        val port = FakeExternalLaunchPort()
        val launcher = ChannelLauncher(port)
        val prefsDir = tempFolder.newFolder("prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "prefs.preferences_pb").toOkioPath() },
            ),
            scope = TestScope(UnconfinedTestDispatcher(testScheduler)),
        )
        val messages = mutableListOf<String>()
        val coordinator = ChannelGuideCoordinator(
            launcher = launcher,
            preferences = UserPreferencesRepository(dataStore),
            scope = TestScope(UnconfinedTestDispatcher(testScheduler)),
            onMessage = { messages.add(it) },
        )
        val entry = ChannelEntry(
            id = "ch-1",
            merchantId = "m-1",
            platform = ChannelPlatform.TAOBAO_SHANGOU,
            label = ChannelPlatform.TAOBAO_SHANGOU.displayName,
            rawTarget = taobaoSample,
            isPreferred = true,
            createdAtEpochMillis = 1L,
        )

        coordinator.launchChannel(entry, merchantName = "甜品商家A", skipGuide = false)

        assertThat(messages).containsExactly(LaunchCopy.TAOBAO_PASTE_HINT)
        assertThat(coordinator.pendingGuide).isNull()
        assertThat(port.clipboardCopies.single().text).isEqualTo(taobaoSample)
        assertThat(port.launchedPackages).containsExactly(PlatformPackages.TAOBAO)

        // 第二次直达淘宝：仍复制整段并拉起，但一次性粘贴提示不再重复出现。
        coordinator.launchChannel(entry, merchantName = "甜品商家A", skipGuide = false)

        assertThat(messages).hasSize(1)
        assertThat(coordinator.pendingGuide).isNull()
        assertThat(port.clipboardCopies.last().text).isEqualTo(taobaoSample)
    }
}
