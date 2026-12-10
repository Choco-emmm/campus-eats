package com.campuseats.ui.groupbuy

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

/**
 * 取餐点候选为空时的空态引导：给出可跳转配置的文案，并把未知地名一键加入常用点。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PickupPointEmptyStateUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val selectedIds: MutableList<String?> = mutableListOf()
    private var jumped = false
    private var addedName: String? = null

    @Test
    fun singleSelector_whenUnconfigured_showsConfigurationGuideThatJumps() {
        rule.setScrollableThemedContent {
            PickupPointSelector(
                supportedPoints = emptyList(),
                selectedPointId = null,
                rememberedPointId = null,
                recognizedText = null,
                onSelect = { selectedIds.add(it) },
                onAddFavorite = { null },
                onConfigurePickupPoints = { jumped = true },
            )
        }

        rule.onNodeWithTag("pickup_point_unspecified").assertExists()
        rule.onNodeWithTag("pickup_point_configure_guide").assertExists()
        rule.onNodeWithTag("pickup_point_configure_action").performClick()

        assertThat(jumped).isTrue()
    }

    @Test
    fun singleSelector_whenUnconfiguredAndUnknownPlaceOffersAddingFavorite() {
        rule.setScrollableThemedContent {
            PickupPointSelector(
                supportedPoints = emptyList(),
                selectedPointId = null,
                rememberedPointId = null,
                recognizedText = "七饭天台自提",
                onSelect = { selectedIds.add(it) },
                onAddFavorite = { name ->
                    addedName = name
                    PickupPoint("pp-new", name, emptyList(), 0, 1, 1)
                },
            )
        }

        rule.onNodeWithTag("pickup_point_unmatched").assertExists()
        rule.onNodeWithTag("pickup_point_add_favorite").performClick()
        rule.waitForIdle()

        assertThat(addedName).isEqualTo("七饭天台自提")
        assertThat(selectedIds.last()).isEqualTo("pp-new")
    }

    @Test
    fun multiSelector_whenUnconfigured_showsConfigurationGuideThatJumps() {
        rule.setScrollableThemedContent {
            ActivityPickupPointMultiSelector(
                supportedPoints = emptyList(),
                selectedIds = emptyList(),
                recognizedText = null,
                onToggle = {},
                onAddFavorite = { null },
                onConfigurePickupPoints = { jumped = true },
                tagPrefix = "activity_pickup",
            )
        }

        rule.onNodeWithTag("activity_pickup_unspecified").assertExists()
        rule.onNodeWithTag("activity_pickup_configure_guide").assertExists()
        rule.onNodeWithTag("activity_pickup_configure_action").performClick()

        assertThat(jumped).isTrue()
    }
}
