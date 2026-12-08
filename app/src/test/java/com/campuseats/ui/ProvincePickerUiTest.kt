package com.campuseats.ui

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.core.ProvinceLocatorPort
import com.campuseats.delivery.DeliveryEtaEstimator
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.FakeProvinceLocatorPort
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.testutil.waitForNode
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProvincePickerUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var prefsScope: CoroutineScope
    private lateinit var preferencesRepository: UserPreferencesRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = TestFixtures.newTestDataStore(
            directory = tempFolder.newFolder("province_prefs"),
            scope = prefsScope,
        )
        preferencesRepository = UserPreferencesRepository(dataStore)
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope
    }

    private fun mountApp(locator: ProvinceLocatorPort) {
        val container = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = preferencesRepository,
            externalLaunchPort = FakeExternalLaunchPort(),
            provinceLocatorPort = locator,
        )
        composeRule.setContent {
            CampusEatsApp(container = container)
        }
        composeRule.waitForIdle()
    }

    private fun openProvinceDialog() {
        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        composeRule.onNodeWithTag("profile_province").performScrollTo().performClick()
        composeRule.waitForNode(hasText("默认收货省份"))
    }

    private fun currentDefaultProvince(): String? = runBlocking {
        preferencesRepository.observePreferences().first().defaultProvince
    }

    private fun awaitDefaultProvince(expected: String?) = runBlocking {
        repeat(30) {
            val current = preferencesRepository.observePreferences().first().defaultProvince
            if (current == expected) return@runBlocking
            delay(100)
        }
        error("Expected defaultProvince=$expected within timeout, but it was not observed")
    }

    @Test
    fun dropdownListsAllThirtyFourStandardProvinces() {
        mountApp(FakeProvinceLocatorPort(result = null))
        openProvinceDialog()

        composeRule.onNodeWithTag("province_input").performClick()
        composeRule.waitForIdle()

        DeliveryEtaEstimator.STANDARD_PROVINCES.forEach { province ->
            composeRule.onNodeWithText(province).assertExists()
        }
    }

    @Test
    fun typingKeywordFiltersProvinceOptions() {
        mountApp(FakeProvinceLocatorPort(result = null))
        openProvinceDialog()

        composeRule.onNodeWithTag("province_input").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("province_input").performTextInput("广东")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("province_input").assert(hasText("广东"))
        composeRule.onNodeWithText("新疆").assertDoesNotExist()
    }

    @Test
    fun selectingProvinceAndSavePersistsToPreferences() {
        mountApp(FakeProvinceLocatorPort(result = null))
        openProvinceDialog()

        composeRule.onNodeWithTag("province_input").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("广东").performClick()
        composeRule.onNodeWithTag("province_save").performClick()
        composeRule.waitForIdle()

        awaitDefaultProvince("广东")
    }

    @Test
    fun clearingSelectionAndSavePersistsNull() {
        runBlocking { preferencesRepository.setDefaultProvince("湖南") }
        mountApp(FakeProvinceLocatorPort(result = null))
        openProvinceDialog()

        composeRule.onNodeWithTag("province_clear").performClick()
        composeRule.onNodeWithTag("province_save").performClick()
        composeRule.waitForIdle()

        awaitDefaultProvince(null)
    }

    @Test
    fun locateSuccessBackfillsSelectionCancelKeepsPreferenceSavePersists() {
        runBlocking { preferencesRepository.setDefaultProvince("湖南") }
        val locator = FakeProvinceLocatorPort(result = "广东")
        mountApp(locator)
        grantLocationPermission()
        openProvinceDialog()

        composeRule.onNodeWithTag("province_locate").performClick()
        composeRule.waitForNode(hasText("已定位到：广东"))
        composeRule.onNodeWithTag("province_input").assert(hasText("广东"))

        // 定位只回填弹窗草稿：取消不改动已保存偏好。
        composeRule.onNodeWithText("取消").performClick()
        composeRule.waitForIdle()
        assertThat(currentDefaultProvince()).isEqualTo("湖南")
        assertThat(locator.locateCalls).isEqualTo(1)

        // 重新打开并定位后，点保存才正式落库。
        openProvinceDialog()
        composeRule.onNodeWithTag("province_locate").performClick()
        composeRule.waitForNode(hasText("已定位到：广东"))
        composeRule.onNodeWithTag("province_save").performClick()
        composeRule.waitForIdle()

        awaitDefaultProvince("广东")
        assertThat(locator.locateCalls).isEqualTo(2)
    }

    @Test
    fun locateNullShowsFailureAndKeepsExistingSelection() {
        runBlocking { preferencesRepository.setDefaultProvince("湖南") }
        val locator = FakeProvinceLocatorPort(result = null)
        mountApp(locator)
        grantLocationPermission()
        openProvinceDialog()

        composeRule.onNodeWithTag("province_locate").performClick()
        composeRule.waitForNode(hasText("定位失败，请从列表手动选择省份"))
        composeRule.onNodeWithTag("province_input").assert(hasText("湖南"))
        composeRule.waitForIdle()

        // 失败不清空既有选值，也不改动已保存偏好。
        assertThat(currentDefaultProvince()).isEqualTo("湖南")
    }

    private fun grantLocationPermission() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}
