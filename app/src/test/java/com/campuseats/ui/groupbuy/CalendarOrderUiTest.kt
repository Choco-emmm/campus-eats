package com.campuseats.ui.groupbuy

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.*
import com.campuseats.testutil.*
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CalendarOrderUiTest {
    private val ui = createComposeRule()
    private val resources = UiResourceLifecycleRule()
    private val temp = TemporaryFolder()
    @get:Rule val rules = uiTestRuleChain(resources, ui, temp)

    private val permission = FakeCalendarPermissionPort()
    private val calendar = FakeCalendarPort()
    private val app by lazy {
        val clock = FakeClock(TestFixtures.DEFAULT_NOW_EPOCH_MILLIS)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val db = TestFixtures.newInMemoryDb(ApplicationProvider.getApplicationContext())
        resources.database = db
        resources.prefsScope = scope
        val prefs = UserPreferencesRepository(TestFixtures.newTestDataStore(temp.root, scope), clock)
        AppContainer(
            clock, db, prefs, FakeExternalLaunchPort(),
            calendarPort = calendar, calendarPermissionPort = permission,
        )
    }

    @Test fun calendarPreferenceStaysOffUntilPermissionGranted() {
        ui.setThemedContent {
            val status = remember { mutableStateOf("") }
            val coordinator = rememberCalendarCoordinator(app) { status.value = it }
            val preferences = remember { app.preferencesRepository.observePreferences() }.collectAsState(null)
            Column {
                Button(onClick = { coordinator.toggle(true) }) { Text("开启日历同步") }
                Text(status.value)
                if (preferences.value?.calendarSyncEnabled == true) Text("同步已开启")
            }
        }
        ui.onNodeWithText("开启日历同步").performClick()
        ui.waitForText("未授予日历权限或写入失败，未能同步到系统日历")
        assertThat(runBlocking { app.preferencesRepository.observePreferences().first() }.calendarSyncEnabled)
            .isFalse()
        permission.granted = true
        ui.onNodeWithText("开启日历同步").performClick()
        ui.waitForText("同步已开启")
    }

    @Test fun deniedOrderIsSavedAndRetryCanSync() {
        val merchant = runBlocking {
            app.merchantRepository.createMerchant(
                MerchantDraft(name = "吐司店", supplyMode = SupplyMode.ONLINE_BAKERY, channels = emptyList()),
            ).merchant
        }
        var draft = GroupBuyOrderDraft(
            activityId = "", items = listOf(GroupBuyOrderItem("生吐司", 2, 1800)),
            courier = CourierType.SF_EXPRESS_COLD, origin = "杭州", destinationProvince = "广东",
            shipDateEpochDay = 20000L, calendarSyncEnabled = true,
        )
        ui.setThemedContent {
            val status = remember { mutableStateOf("") }
            val coordinator = rememberCalendarCoordinator(app) { status.value = it }
            Column {
                Button(onClick = { coordinator.saveOrder(draft, merchant.name, merchant.id) }) { Text("保存") }
                Text(status.value)
            }
        }
        ui.onNodeWithText("保存").performClick()
        ui.waitForText("已保存跟团订单。未授予日历权限或写入失败，未能同步到系统日历")
        val saved = runBlocking { app.groupBuyOrderRepository.observeOrders().first().single() }
        assertThat(saved.calendarSyncEnabled).isFalse()
        assertThat(calendar.written).isEmpty()
        permission.granted = true
        draft = draft.copy(id = saved.id, activityId = saved.activityId)
        ui.onNodeWithText("保存").performClick()
        ui.waitForText("已保存跟团订单")
        assertThat(calendar.written.single().title).isEqualTo("吐司店 预计收货")
        assertThat(runBlocking { app.groupBuyOrderRepository.observeOrders().first().single() }.calendarEventId)
            .isNotNull()
    }
}
