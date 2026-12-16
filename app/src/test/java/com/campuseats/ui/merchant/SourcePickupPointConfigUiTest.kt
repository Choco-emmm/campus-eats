package com.campuseats.ui.merchant

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.PickupPointDraft
import com.campuseats.storage.PickupPointRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.WatchSource
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.scrollAndClickTag
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.waitForTag
import com.campuseats.testutil.waitForText
import com.campuseats.ui.settings.NotifyCaptureSettingsScreen
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/**
 * 商家详情的发团来源编辑：多选常用取餐点、就地新增常用点并随来源保存。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourcePickupPointConfigUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val profile = TestFixtures.merchantProfile(id = "m-1", name = "栗子面包团")

    private fun source(supported: List<String>) = WatchSource(
        id = "ws-1",
        merchantId = "m-1",
        sourceName = "午团群",
        sourceType = WatchSourceType.GROUP_CHAT,
        enabled = true,
        pickupPointIds = supported,
        createdAtEpochMillis = 1L,
    )

    private fun point(id: String, name: String) =
        PickupPoint(id = id, name = name, aliases = emptyList(), sortOrder = 0, createdAtEpochMillis = 1L, updatedAtEpochMillis = 1L)

    @Test
    fun editingSource_togglesSupportedPointsAndPersistsSelection() {
        var savedIds: List<String>? = null
        mount(
            sources = listOf(source(emptyList())),
            points = listOf(point("pp-1", "三饭"), point("pp-2", "南门")),
            onUpdate = { _, _, _, ids -> savedIds = ids },
        )

        composeRule.scrollAndClickTag("detail_source_card_0")
        composeRule.onNodeWithTag("detail_source_edit_point_pp-1").performClick()
        composeRule.onNodeWithTag("detail_source_edit_save").performClick()
        composeRule.waitForIdle()

        assertThat(savedIds).containsExactly("pp-1")
    }

    @Test
    fun editingSource_inlineAddsNewPointThenSelectsAndSavesIt() {
        var savedIds: List<String>? = null
        var addedName: String? = null
        mount(
            sources = listOf(source(emptyList())),
            points = emptyList(),
            onUpdate = { _, _, _, ids -> savedIds = ids },
            onAddPoint = { name ->
                addedName = name
                point("pp-new", name)
            },
        )

        composeRule.scrollAndClickTag("detail_source_card_0")
        composeRule.onNodeWithTag("detail_source_edit_new_point_input").performTextInput("七饭天台")
        composeRule.onNodeWithTag("detail_source_edit_new_point_confirm").performClick()
        composeRule.waitForIdle()

        assertThat(addedName).isEqualTo("七饭天台")
        composeRule.onNodeWithTag("detail_source_edit_point_pp-new").assertExists()

        composeRule.onNodeWithTag("detail_source_edit_save").performClick()
        composeRule.waitForIdle()
        assertThat(savedIds).containsExactly("pp-new")
    }

    @Test
    fun sourceEditDialog_showsInheritHintWhenOwnEmpty_overridesOnTap_andRestoresDefault() {
        val profileWithDefaults = profile.copy(
            merchant = profile.merchant.copy(defaultPickupPointIds = listOf("pp-1", "pp-2")),
        )
        var savedIds: List<String>? = null
        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profileWithDefaults,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                watchSources = listOf(source(emptyList())),
                pickupPoints = listOf(point("pp-1", "三饭"), point("pp-2", "南门"), point("pp-3", "东门")),
                onUpdateWatchSource = { _, _, _, ids -> savedIds = ids },
            )
        }

        composeRule.scrollAndClickTag("detail_source_card_0")
        composeRule.onNodeWithText("未单独指定时继承商家默认（2 个）").assertIsDisplayed()

        composeRule.onNodeWithTag("detail_source_edit_point_pp-3").performClick()
        composeRule.waitForTag("detail_source_edit_restore_default").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_source_edit_restore_default").performClick()
        composeRule.waitForText("未单独指定时继承商家默认（2 个）").assertIsDisplayed()

        composeRule.onNodeWithTag("detail_source_edit_point_pp-3").performClick()
        composeRule.onNodeWithTag("detail_source_edit_save").performClick()
        composeRule.waitForIdle()
        assertThat(savedIds).containsExactly("pp-3")
    }

    @Test
    fun notifySettings_showsInheritState_switchesToOverride_andRestoresDefault() {
        val profileWithDefaults = profile.copy(
            merchant = profile.merchant.copy(defaultPickupPointIds = listOf("pp-1", "pp-2")),
        )
        val updatedPoints = mutableListOf<List<String>>()
        val inheriting = source(emptyList())
        val overriding = source(listOf("pp-3")).copy(id = "ws-2", sourceName = "覆盖群")

        composeRule.setThemedContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = true,
                ignoredSources = emptyList(),
                watchSources = listOf(inheriting, overriding),
                merchants = listOf(profileWithDefaults),
                pickupPoints = listOf(point("pp-1", "三饭"), point("pp-2", "南门"), point("pp-3", "东门")),
                onUpdateWatchSupportedPoints = { _, ids -> updatedPoints += ids },
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onClearAuditLogs = {},
            )
        }

        composeRule.onNodeWithText("未单独指定时继承商家默认（2 个）").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("watch_points_${inheriting.id.hashCode()}").performScrollTo().performClick()
        composeRule.waitForTag("watch_points_inherit_hint").assertIsDisplayed()
        composeRule.onNodeWithTag("watch_point_edit_${"pp-3".hashCode()}").performClick()
        composeRule.onNodeWithTag("watch_points_save").performClick()
        assertThat(updatedPoints.last()).containsExactly("pp-3")

        composeRule.onNodeWithTag("watch_points_${overriding.id.hashCode()}").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_points_restore_default").performClick()
        assertThat(updatedPoints.last()).isEmpty()
    }

    @Test
    fun watchSourceBinding_restoreMerchantDefaultPoints_clearsSourceOverridesInDb() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val clock = FakeClock(1_760_000_000_000L)
            val merchants = MerchantRepository(db, clock)
            val points = PickupPointRepository(db, clock)
            val sources = WatchSourceRepository(db, clock)

            merchants.createMerchant(
                MerchantDraft(id = "m-1", name = "测试商家", supplyMode = SupplyMode.CAMPUS_GROUP_MEAL, channels = emptyList()),
            )
            points.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
            points.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
            merchants.replaceDefaultPickupPointIds("m-1", listOf("pp-1"))
            val src = sources.save(
                merchantId = "m-1",
                sourceName = "测试群",
                sourceType = WatchSourceType.GROUP_CHAT,
                pickupPointIds = listOf("pp-2"),
            )

            val done = CompletableDeferred<String>()
            val coordinator = WatchSourceBindingCoordinator(sources, this) { done.complete(it) }
            coordinator.restoreMerchantDefaultPoints(src.id)
            val message = done.await()

            assertThat(sources.listOwnPointIds(src.id)).isEmpty()
            assertThat(sources.isUsingMerchantDefaultPoints(src.id)).isTrue()
            assertThat(sources.listSupportedPoints(src.id).map { it.id }).containsExactly("pp-1")
            assertThat(message).isEqualTo("已恢复继承商家默认取餐点")
        } finally {
            db.close()
        }
    }

    private fun mount(
        sources: List<WatchSource>,
        points: List<PickupPoint>,
        onUpdate: (String, String, StoredKeywordList, List<String>) -> Unit = { _, _, _, _ -> },
        onAddPoint: suspend (String) -> PickupPoint? = { null },
    ) {
        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                watchSources = sources,
                pickupPoints = points,
                onUpdateWatchSource = onUpdate,
                onAddPickupPoint = onAddPoint,
            )
        }
    }
}
