package com.campuseats.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import com.campuseats.storage.MealHomeSection
import com.campuseats.storage.MealPlanningPreferences
import com.campuseats.storage.MealPlanningScene
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MealPlanningSource
import com.campuseats.ui.theme.CampusEatsTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MealPlanningPreferencesScreenUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun lateNightIsTemporaryAndCannotBeSavedAsAUsualMealSlot() {
        composeRule.setContent {
            CampusEatsTheme {
                MealPlanningPreferencesScreen(
                    initial = MealPlanningPreferences(
                        enabledScenes = MealPlanningScene.entries.toSet(),
                        homeSections = MealHomeSection.entries.toSet(),
                        usualMealSlots = setOf(MealSlot.LUNCH, MealSlot.DINNER),
                        preferredSources = MealPlanningSource.entries.toSet(),
                    ),
                    onUpdate = {},
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("usual_meal_slot_lunch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("usual_meal_slot_dinner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("usual_meal_slot_late_night").assertDoesNotExist()
    }
}
