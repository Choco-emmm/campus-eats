package com.campuseats.ui.pantry

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.campuseats.storage.InflightOrderEntry
import com.campuseats.storage.PantrySpaceSnapshot
import com.campuseats.storage.PantrySpaceStatus
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.ZoneSpaceSummary
import com.campuseats.testutil.setScrollableThemedContent
import com.campuseats.testutil.waitForTag
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1900dp")
class SpaceInflightOverviewBarUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val statusCalls = mutableListOf<Pair<PantryStorageType, PantrySpaceStatus>>()
    private val capCalls = mutableListOf<Pair<PantryStorageType, Int?>>()
    private val noteCalls = mutableListOf<Pair<PantryStorageType, String?>>()

    private fun defaultSnapshot(
        inflight: List<InflightOrderEntry> = emptyList(),
    ): PantrySpaceSnapshot = PantrySpaceSnapshot(
        zones = PantryStorageType.entries.map { zone ->
            ZoneSpaceSummary(
                storageType = zone,
                currentItemCount = 0,
                manualStatus = PantrySpaceStatus.UNSET,
                softItemCap = null,
                capacityNote = null,
                effectiveStatus = PantrySpaceStatus.UNSET,
                remainingAgainstCap = null,
            )
        },
        inflightOrders = inflight,
    )

    private var opened: String? = null

    private fun mount(snapshot: PantrySpaceSnapshot) {
        composeRule.setScrollableThemedContent {
            SpaceInflightOverviewBar(
                snapshot = snapshot,
                onOpenActivity = { opened = it },
                onSetStatus = { type, status -> statusCalls += type to status },
                onSetCap = { type, cap -> capCalls += type to cap },
                onSetNote = { type, note -> noteCalls += type to note },
            )
        }
    }

    /** 断言某温区五档状态全部存在、落在视口内且点击热区非空。 */
    private fun assertAllStatusChipsDisplayed(zone: PantryStorageType) {
        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        PantrySpaceStatus.entries.forEach { status ->
            val tag = "space_status_${zone.name}_${status.name}"
            composeRule.onNodeWithTag(tag).apply {
                assertIsDisplayed()
                val bounds = fetchSemanticsNode().boundsInRoot
                check(bounds.left >= rootBounds.left && bounds.right <= rootBounds.right) {
                    "$tag 越出视口：bounds=$bounds，root=$rootBounds"
                }
                check(!bounds.isEmpty) { "$tag 点击热区为空" }
            }
        }
    }

    @Test
    fun narrowViewport_allFiveStatusChipsVisibleClickable_selectableToFull() {
        mount(defaultSnapshot())

        composeRule.onNodeWithTag("space_overview_toggle").performClick()
        assertAllStatusChipsDisplayed(PantryStorageType.FRIDGE)

        composeRule.onNodeWithTag("space_status_FRIDGE_GETTING_FULL").performClick()
        composeRule.onNodeWithTag("space_status_FRIDGE_FULL").performClick()

        assertThat(statusCalls).containsExactly(
            PantryStorageType.FRIDGE to PantrySpaceStatus.GETTING_FULL,
            PantryStorageType.FRIDGE to PantrySpaceStatus.FULL,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "w600dp-h891dp")
    fun defaultViewport_allFiveStatusChipsVisibleClickable_selectableToFull() {
        mount(defaultSnapshot())

        composeRule.onNodeWithTag("space_overview_toggle").performClick()
        assertAllStatusChipsDisplayed(PantryStorageType.FRIDGE)

        composeRule.onNodeWithTag("space_status_FRIDGE_FULL").performClick()

        assertThat(statusCalls).containsExactly(PantryStorageType.FRIDGE to PantrySpaceStatus.FULL)
    }

    @Test
    fun collapsedByDefault_headerVisible_zoneAndInflightHidden() {
        mount(defaultSnapshot())

        composeRule.onNodeWithTag("space_overview_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("space_overview_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("space_zone_FRIDGE").assertDoesNotExist()
        composeRule.onNodeWithText("待收货线上团购（1）").assertDoesNotExist()
    }

    @Test
    fun expand_showsZonesAndInflightOrderEntries() {
        val inflight = listOf(
            InflightOrderEntry(
                orderId = "o-1",
                activityId = "a-1",
                merchantId = "m-1",
                merchantName = "线上面包房",
                itemNames = listOf("原味贝果", "碱水面包"),
                totalItemCount = 5,
                shipLabel = "预计收货 12/15–12/16 · 顺丰特快/冷链",
            ),
        )
        mount(defaultSnapshot(inflight))

        composeRule.onNodeWithTag("space_overview_toggle").performClick()

        composeRule.waitForTag("space_zone_ROOM_TEMP").assertIsDisplayed()
        composeRule.onNodeWithTag("space_zone_FRIDGE").assertIsDisplayed()
        composeRule.onNodeWithTag("space_zone_FREEZER").assertIsDisplayed()
        composeRule.onNodeWithTag("space_inflight_card_o-1").assertIsDisplayed().performClick()
        assertThat(opened).isEqualTo("a-1")
        composeRule.onNodeWithText("线上面包房").assertIsDisplayed()
        composeRule.onNodeWithText("原味贝果、碱水面包").assertIsDisplayed()
        composeRule.onNodeWithText("5 件").assertIsDisplayed()
        composeRule.onNodeWithText("预计收货 12/15–12/16 · 顺丰特快/冷链").assertIsDisplayed()
    }

    @Test
    fun statusChipClick_invokesStatusCallback() {
        mount(defaultSnapshot())

        composeRule.onNodeWithTag("space_overview_toggle").performClick()
        composeRule.onNodeWithTag("space_status_FRIDGE_PLENTY").performClick()

        assertThat(statusCalls).containsExactly(PantryStorageType.FRIDGE to PantrySpaceStatus.PLENTY)
    }

    @Test
    fun noteSave_invokesNoteCallback() {
        mount(defaultSnapshot())

        composeRule.onNodeWithTag("space_overview_toggle").performClick()
        composeRule.onNodeWithTag("space_editor_toggle_FRIDGE").performClick()
        composeRule.onNodeWithTag("space_note_input_FRIDGE").performTextInput("剩一格冷藏层")
        composeRule.onNodeWithTag("space_note_save_FRIDGE").performClick()

        assertThat(noteCalls).containsExactly(PantryStorageType.FRIDGE to "剩一格冷藏层")
    }

    @Test
    fun capSave_parsesPositiveInteger_orClearsWhenBlank() {
        mount(defaultSnapshot())

        composeRule.onNodeWithTag("space_overview_toggle").performClick()
        composeRule.onNodeWithTag("space_editor_toggle_FREEZER").performClick()

        composeRule.onNodeWithTag("space_cap_input_FREEZER").performTextInput("6")
        composeRule.onNodeWithTag("space_cap_save_FREEZER").performClick()
        assertThat(capCalls).containsExactly(PantryStorageType.FREEZER to 6)

        composeRule.onNodeWithTag("space_cap_input_FREEZER").performTextClearance()
        composeRule.onNodeWithTag("space_cap_save_FREEZER").performClick()
        assertThat(capCalls.last()).isEqualTo(PantryStorageType.FREEZER to null)
    }
}
