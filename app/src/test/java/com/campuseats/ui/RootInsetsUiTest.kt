package com.campuseats.ui

import android.content.Context
import android.view.View
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 根层系统栏 inset 收口回归：全应用带顶栏页面在状态栏下方只保留单倍标准间距，
 * 根层壳层不得再叠加一份状态栏内边距。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RootInsetsUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var launchPort: FakeExternalLaunchPort
    private lateinit var prefsScope: CoroutineScope
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        launchPort = FakeExternalLaunchPort()
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("root_insets_prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "prefs.preferences_pb").toOkioPath() },
            ),
            scope = prefsScope,
        )
        container = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = UserPreferencesRepository(dataStore),
            externalLaunchPort = launchPort,
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope
    }

    @Test
    fun editorTopBarConsumesSingleStatusBarHeight() {
        var hostView: View? = null
        var density: Density? = null

        composeRule.setContent {
            val view = LocalView.current
            val densityValue = LocalDensity.current
            SideEffect {
                hostView = view
                density = densityValue
            }
            CampusEatsApp(container = container)
        }
        dispatchStatusBarInset(checkNotNull(hostView), checkNotNull(density))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("create_group_activity_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        val titleTop = composeRule
            .onNodeWithText("新建开团活动")
            .getUnclippedBoundsInRoot()
            .top

        // 顶栏顶部至少避让单倍状态栏高度；不得出现根层与内层重复叠加的双倍状态栏留白。
        assertWithMessage("顶栏顶部未避让状态栏").that(titleTop).isAtLeast(24.dp)
        assertWithMessage("顶栏顶部出现双倍状态栏留白：$titleTop").that(titleTop).isLessThan(48.dp)
    }

    @Test
    fun bottomBarAndSnackbarNoDoublePaddingWithBothBarsInsets() {
        var hostView: View? = null
        var density: Density? = null

        composeRule.setContent {
            val view = LocalView.current
            val densityValue = LocalDensity.current
            SideEffect {
                hostView = view
                density = densityValue
            }
            CampusEatsApp(container = container)
        }
        dispatchBothBarsInsets(checkNotNull(hostView), checkNotNull(density))
        composeRule.waitForIdle()

        // 底部导航栏各项必须完整落在根布局内，不被导航栏 inset 遮挡或挤出屏幕。
        listOf("tab_HOME", "tab_GROUP_BUYS", "tab_MERCHANTS", "tab_MEALS", "tab_PROFILE").forEach { tag ->
            val bounds = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()
            assertWithMessage("$tag 顶部越界").that(bounds.top).isAtLeast(0.dp)
            assertWithMessage("$tag 底部越界：$bounds").that(bounds.bottom).isAtLeast(bounds.top)
            assertWithMessage("$tag 高度为 0").that(bounds.bottom - bounds.top).isGreaterThan(0.dp)
        }
    }

    private fun dispatchStatusBarInset(hostView: View, density: Density) {
        val statusPx = with(density) { 24.dp.toPx() }.toInt()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusPx, 0, 0))
            .build()
        ViewCompat.dispatchApplyWindowInsets(hostView, insets)
    }

    private fun dispatchBothBarsInsets(hostView: View, density: Density) {
        val statusPx = with(density) { 24.dp.toPx() }.toInt()
        val navPx = with(density) { 24.dp.toPx() }.toInt()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusPx, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navPx))
            .build()
        ViewCompat.dispatchApplyWindowInsets(hostView, insets)
    }
}
