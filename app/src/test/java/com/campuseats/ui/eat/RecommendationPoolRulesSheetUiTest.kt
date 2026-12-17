package com.campuseats.ui.eat

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.campuseats.storage.RecommendationPoolPolicy
import com.campuseats.ui.theme.CampusEatsTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w320dp-h640dp")
class RecommendationPoolRulesSheetUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun tomorrowMealSwitchesStackAndRemainIndependentlyUsableOnNarrowLargeText() {
        val policy = mutableStateOf(RecommendationPoolPolicy.DEFAULT)
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.6f)) {
                CampusEatsTheme {
                    RecommendationPoolRulesSheet(
                        policy = policy.value,
                        onUpdate = { policy.value = it },
                        onDismiss = {},
                    )
                }
            }
        }

        val tags = listOf("breakfast", "lunch", "dinner").map { "pool_tomorrow_$it" }
        fun click(tag: String) = composeRule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().performClick()
        click(tags.first())
        val rows = tags.map { composeRule.onNodeWithTag("$it.row").fetchSemanticsNode() }
        rows.zipWithNext().forEach { (row, next) ->
            assertThat(row.positionInRoot.y + row.size.height).isAtMost(next.positionInRoot.y)
        }
        tags.drop(1).forEach { tag ->
            composeRule.onNodeWithTag(tag).assertIsOn()
            click(tag)
        }
        click("pool_window_today")
        composeRule.onNodeWithTag(tags.first()).assertDoesNotExist()
        click("pool_window_any")
        click("pool_window_tomorrow")
        tags.forEach { composeRule.onNodeWithTag(it).assertIsOff() }
    }
}
