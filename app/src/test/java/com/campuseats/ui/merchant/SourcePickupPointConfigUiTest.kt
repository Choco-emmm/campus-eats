package com.campuseats.ui.merchant

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.WatchSource
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.scrollAndClickTag
import com.campuseats.testutil.setThemedContent
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
