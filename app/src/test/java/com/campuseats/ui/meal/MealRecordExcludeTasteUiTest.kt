package com.campuseats.ui.meal

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealSlot
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MealRecordExcludeTasteUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L

    private fun profile(id: String, name: String): MerchantProfile = MerchantProfile(
        merchant = Merchant(
            id = id,
            name = name,
            aliases = emptyList(),
            supplyMode = SupplyMode.DELIVERY,
            stance = MerchantStance.TO_EXPLORE,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        ),
        channels = emptyList(),
        groups = emptyList(),
    )

    @Test
    fun excludeSwitch_defaultOff_toggledOn_persistsToDraft() {
        var saved: MealRecordDraft? = null
        composeRule.setContent {
            MealRecordEditorScreen(
                merchant = profile("m-1", "打卡商家"),
                existing = null,
                nowEpochMillis = now,
                zoneId = zone,
                onBack = {},
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("meal_more_options_toggle").performScrollTo().performClick()
        composeRule.onNodeWithText("不计入口味画像").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("meal_exclude_taste_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("meal_exclude_taste_switch").performClick()
        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()

        assertThat(saved).isNotNull()
        assertThat(saved!!.excludeFromTasteProfile).isTrue()
    }

    @Test
    fun excludeSwitch_echoesExistingFlagOnSave() {
        val existing = MealRecord(
            id = "r-1",
            merchantId = "m-1",
            channelEntryId = null,
            eatenAtEpochMillis = now - 3_600_000L,
            mealSlot = MealSlot.LUNCH,
            itemNames = listOf("青菜"),
            paidPriceCents = 1200,
            couponNote = null,
            sentiment = null,
            reviewNote = null,
            photoPaths = emptyList(),
            excludeFromTasteProfile = true,
            createdAtEpochMillis = now - 3_600_000L,
            updatedAtEpochMillis = now - 3_600_000L,
        )
        var saved: MealRecordDraft? = null
        composeRule.setContent {
            MealRecordEditorScreen(
                merchant = profile("m-1", "打卡商家"),
                existing = existing,
                nowEpochMillis = now,
                zoneId = zone,
                onBack = {},
                onSave = { saved = it },
                onDelete = {},
            )
        }

        composeRule.onNodeWithTag("meal_more_options_toggle").performClick()
        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()

        assertThat(saved).isNotNull()
        assertThat(saved!!.id).isEqualTo("r-1")
        assertThat(saved!!.excludeFromTasteProfile).isTrue()
    }
}
