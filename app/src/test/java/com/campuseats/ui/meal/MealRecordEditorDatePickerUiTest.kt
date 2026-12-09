package com.campuseats.ui.meal

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w320dp-h480dp")
class MealRecordEditorDatePickerUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L

    private fun profile(): MerchantProfile = MerchantProfile(
        merchant = Merchant(
            id = "m-1",
            name = "打卡商家",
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

    private fun mount(onSave: (MealRecordDraft) -> Unit) {
        composeRule.setContent {
            MealRecordEditorScreen(
                merchant = profile(),
                existing = null,
                nowEpochMillis = now,
                zoneId = zone,
                onBack = {},
                onSave = onSave,
            )
        }
    }

    @Test
    fun twoStepPicker_smallScreen_dateThenTime_reachesSaveWithoutRollingDay() {
        var saved: MealRecordDraft? = null
        mount { saved = it }

        composeRule.onNodeWithTag("meal_time_pick").performScrollTo().performClick()

        // 第一步：选日期，下一步进入时间（弹窗按钮不在页面滚动列内，直接点击）
        composeRule.onNodeWithTag("meal_date_next").performClick()
        // 第二步：选时间，小屏下弹窗内容可滚动，确定按钮仍可达
        composeRule.onNodeWithTag("meal_time_confirm").performClick()

        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()
        assertThat(saved).isNotNull()
        // 时间选择器只保留到时、分，秒数归零；本地日期时间不应回退一天。
        val expected = Instant.ofEpochMilli(now).atZone(zone)
            .truncatedTo(ChronoUnit.MINUTES).toInstant().toEpochMilli()
        assertThat(requireNotNull(saved).eatenAtEpochMillis).isEqualTo(expected)
    }

    @Test
    fun twoStepPicker_backFromTimeStep_returnsToDateStep() {
        mount {}

        composeRule.onNodeWithTag("meal_time_pick").performScrollTo().performClick()
        composeRule.onNodeWithTag("meal_date_next").performClick()
        composeRule.onNodeWithTag("meal_time_back").performClick()

        composeRule.onNodeWithTag("meal_date_next").assertIsDisplayed()
    }
}
