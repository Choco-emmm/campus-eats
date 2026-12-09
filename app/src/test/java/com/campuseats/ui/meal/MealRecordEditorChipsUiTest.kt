package com.campuseats.ui.meal

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealRecordDraft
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
class MealRecordEditorChipsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L

    private fun profile(id: String = "m-1", name: String = "打卡商家"): MerchantProfile =
        MerchantProfile(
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

    private fun mount(
        onSave: (MealRecordDraft) -> Unit,
        suggestions: List<String> = emptyList(),
        existing: MealRecord? = null,
    ) {
        composeRule.setContent {
            MealRecordEditorScreen(
                merchant = profile(),
                existing = existing,
                nowEpochMillis = now,
                zoneId = zone,
                suggestions = suggestions,
                onBack = {},
                onSave = onSave,
            )
        }
    }

    private fun assertChipLabel(text: String) {
        composeRule.onAllNodesWithText(text).onFirst().assertIsDisplayed()
    }

    @Test
    fun chip_committedByComma_andEnter_saveItemNames() {
        var saved: MealRecordDraft? = null
        mount({ saved = it })

        composeRule.onNodeWithTag("meal_items_input").performScrollTo().performTextInput("可乐,")
        assertChipLabel("可乐")

        composeRule.onNodeWithTag("meal_items_input").performTextInput("炸鸡")
        composeRule.onNodeWithTag("meal_items_input").performImeAction()
        assertChipLabel("炸鸡")

        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()
        assertThat(requireNotNull(saved).itemNames).containsExactly("可乐", "炸鸡").inOrder()
    }

    @Test
    fun chip_fullWidthCommaAlsoCommits_andSlashStaysInOneName() {
        var saved: MealRecordDraft? = null
        mount({ saved = it })

        composeRule.onNodeWithTag("meal_items_input").performScrollTo()
            .performTextInput("番茄/炒蛋，")
        assertChipLabel("番茄/炒蛋")

        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()
        assertThat(requireNotNull(saved).itemNames).containsExactly("番茄/炒蛋")
    }

    @Test
    fun chip_deleteButtonRemovesOnlyThatChip() {
        var saved: MealRecordDraft? = null
        mount({ saved = it })

        composeRule.onNodeWithTag("meal_items_input").performScrollTo().performTextInput("可乐,")
        composeRule.onNodeWithTag("meal_items_input").performTextInput("炸鸡,")
        composeRule.onNodeWithTag("meal_item_chip_delete_0").performClick()

        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()
        assertThat(requireNotNull(saved).itemNames).containsExactly("炸鸡")
    }

    @Test
    fun chip_tapRecallsNameIntoInput_forReEdit() {
        var saved: MealRecordDraft? = null
        mount({ saved = it })

        composeRule.onNodeWithTag("meal_items_input").performScrollTo().performTextInput("可乐,")
        composeRule.onNodeWithTag("meal_item_chip_0").performClick()

        composeRule.onNodeWithTag("meal_items_input").performTextInput("柠檬水")
        composeRule.onNodeWithTag("meal_items_input").performImeAction()

        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()
        assertThat(requireNotNull(saved).itemNames).containsExactly("柠檬水")
    }

    @Test
    fun suggestion_tapAddsChip_andSelectedDropsOutOfSuggestions() {
        var saved: MealRecordDraft? = null
        mount({ saved = it }, suggestions = listOf("可乐", "炸鸡"))

        composeRule.onNodeWithTag("meal_item_suggestion_0").performScrollTo().performClick()
        assertChipLabel("可乐")
        // 已选的「可乐」退出建议行，剩下「炸鸡」顶到索引 0
        composeRule.onNodeWithTag("meal_item_suggestion_0").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()
        assertThat(requireNotNull(saved).itemNames).containsExactly("可乐")
    }

    @Test
    fun legacyRecord_oldJoinedText_rendersEachNameAsChip() {
        val existing = MealRecord(
            id = "r-1",
            merchantId = "m-1",
            channelEntryId = null,
            eatenAtEpochMillis = now - 3_600_000L,
            mealSlot = null,
            itemNames = listOf("招牌菜A、甜品B"),
            paidPriceCents = 1800,
            couponNote = null,
            sentiment = null,
            reviewNote = null,
            photoPaths = emptyList(),
            createdAtEpochMillis = now - 3_600_000L,
            updatedAtEpochMillis = now - 3_600_000L,
        )
        var saved: MealRecordDraft? = null
        mount({ saved = it }, existing = existing)

        composeRule.onNodeWithTag("meal_item_chip_0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("meal_item_chip_1").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()
        assertThat(requireNotNull(saved).itemNames).containsExactly("招牌菜A", "甜品B").inOrder()
    }
}
