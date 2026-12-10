package com.campuseats.ui.groupbuy

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.campuseats.storage.PickupPoint
import com.campuseats.testutil.setScrollableThemedContent
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PickupPointSelectorUiTest {

    @get:Rule
    val rule = createComposeRule()

    private var selectedIds: MutableList<String?> = mutableListOf()
    private var addedName: String? = null

    @Test
    fun emptySupported_showsUnspecified() {
        mount(points = emptyList(), selected = null, remembered = null, recognized = null)

        rule.onNodeWithTag("pickup_point_unspecified").assertIsDisplayed()
    }

    @Test
    fun singleCandidate_autoFillsSelectedChip() {
        mount(
            points = listOf(point("pp-1", "三饭")),
            selected = null,
            remembered = null,
            recognized = null,
        )

        rule.onNodeWithTag("pickup_point_chip_pp-1").assertIsDisplayed()
        assertThat(selectedIds).containsExactly("pp-1")
    }

    @Test
    fun multipleChips_switchSelectionOnClick() {
        mount(
            points = listOf(point("pp-1", "三饭"), point("pp-2", "南门")),
            selected = null,
            remembered = null,
            recognized = null,
        )

        rule.onNodeWithTag("pickup_point_chip_pp-2").performClick()

        assertThat(selectedIds.last()).isEqualTo("pp-2")
        rule.onNodeWithTag("pickup_point_chip_pp-2").assertIsDisplayed()
    }

    @Test
    fun rememberedPoint_preselectedWhenStillInCandidates() {
        mount(
            points = listOf(point("pp-1", "三饭"), point("pp-2", "南门")),
            selected = null,
            remembered = "pp-2",
            recognized = null,
        )

        // 记忆点仍在支持集合内：预选南门，不再默认落到第一个点。
        assertThat(selectedIds).containsExactly("pp-2")
    }

    @Test
    fun recognizedUniqueMatch_autoFills() {
        mount(
            points = listOf(point("pp-1", "三饭", "三饭自提点"), point("pp-2", "南门")),
            selected = null,
            remembered = null,
            recognized = "三饭自提点取餐",
        )

        assertThat(selectedIds).containsExactly("pp-1")
    }

    @Test
    fun recognizedZeroHit_showsUnmatched_addsFavoriteThenSelects() {
        mount(
            points = listOf(point("pp-1", "三饭"), point("pp-2", "南门")),
            selected = null,
            remembered = null,
            recognized = "七饭天台",
        )

        rule.onNodeWithTag("pickup_point_unmatched").assertIsDisplayed()
        rule.onNodeWithTag("pickup_point_recognized_text").assertIsDisplayed()
        rule.onNodeWithTag("pickup_point_add_favorite").performClick()
        rule.waitForIdle()

        assertThat(addedName).isEqualTo("七饭天台")
        assertThat(selectedIds.last()).isEqualTo("pp-new")
    }

    @Test
    fun multiSelector_togglesChipsAndAccumulatesSelection() {
        val selected = mutableListOf<String>()
        mountMulti(
            points = listOf(point("pp-1", "三饭"), point("pp-2", "南门")),
            selectedIds = selected,
        )

        rule.onNodeWithTag("activity_pickup_chip_pp-1").performClick()
        rule.onNodeWithTag("activity_pickup_chip_pp-2").performClick()
        assertThat(selected).containsExactly("pp-1", "pp-2")

        // 再次点击取消勾选：宿主按 onToggle 回流移除，多选集合不重复。
        rule.onNodeWithTag("activity_pickup_chip_pp-1").performClick()
        assertThat(selected).containsExactly("pp-2")
    }

    private fun point(id: String, name: String, alias: String? = null): PickupPoint =
        PickupPoint(id = id, name = name, aliases = listOfNotNull(alias), sortOrder = 0, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)

    private fun mount(
        points: List<PickupPoint>,
        selected: String?,
        remembered: String?,
        recognized: String?,
    ) {
        selectedIds = mutableListOf()
        addedName = null
        rule.setScrollableThemedContent {
            PickupPointSelector(
                supportedPoints = points,
                selectedPointId = selected,
                rememberedPointId = remembered,
                recognizedText = recognized,
                onSelect = { selectedIds.add(it) },
                onAddFavorite = { name ->
                    addedName = name
                    point("pp-new", name)
                },
            )
        }
    }

    private fun mountMulti(points: List<PickupPoint>, selectedIds: MutableList<String>) {
        rule.setScrollableThemedContent {
            ActivityPickupPointMultiSelector(
                supportedPoints = points,
                selectedIds = selectedIds,
                recognizedText = null,
                onToggle = { id ->
                    if (id in selectedIds) selectedIds.remove(id) else selectedIds.add(id)
                },
                onAddFavorite = { name -> point("pp-new", name) },
                tagPrefix = "activity_pickup",
            )
        }
    }
}
