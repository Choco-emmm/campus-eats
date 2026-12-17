package com.campuseats.ui.groupbuy

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.setThemedContent
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyActivityEditorSaveReentrancyUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L

    private fun merchantProfile(): MerchantProfile {
        val merchant = Merchant(
            id = "m1",
            name = "线上吐司",
            aliases = emptyList(),
            supplyMode = SupplyMode.ONLINE_BAKERY,
            stance = MerchantStance.TO_EXPLORE,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        return MerchantProfile(merchant = merchant, channels = emptyList(), groups = emptyList())
    }

    @Test
    fun tomorrowBreakfastSavesPickupOnMealDay() {
        val saved = mutableListOf<GroupBuyActivityDraft>()
        val profile = merchantProfile()
        rule.setThemedContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(profile.copy(merchant = profile.merchant.copy(supplyMode = SupplyMode.CAMPUS_GROUP_MEAL))),
                existing = null,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = { saved += it },
            )
        }
        rule.onNodeWithTag("activity_date_1").performScrollTo().performClick()
        rule.onNodeWithTag("activity_slot_BREAKFAST").performScrollTo().performClick()
        rule.onNodeWithTag("activity_pickup_date_1").performScrollTo().performClick()
        rule.onNodeWithTag("save_activity_button").assertIsNotEnabled()
        rule.onNodeWithTag("activity_pickup_date_2").performScrollTo().performClick()
        rule.onNodeWithTag("save_activity_button").performClick()
        rule.waitForIdle()
        val breakfast = saved.single()
        val tomorrow = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1)
        assertThat(breakfast.mealSlot).isEqualTo(CampusMealSlot.BREAKFAST)
        assertThat(breakfast.mealDateEpochDay).isEqualTo(tomorrow.toEpochDay())
        assertThat(breakfast.pickupAtEpochMillis).isEqualTo(tomorrow.atTime(7, 30).atZone(zone).toInstant().toEpochMilli())
    }

    @Test
    fun saveWhileInFlight_ignoresRepeatedTapsAndSubmitsOnce() {
        val savedDrafts = mutableListOf<GroupBuyActivityDraft>()
        val latch = CompletableDeferred<Unit>()

        rule.setThemedContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchantProfile()),
                existing = null,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = { draft ->
                    savedDrafts += draft
                    latch.await()
                },
            )
        }

        rule.onNodeWithTag("save_activity_button").performClick()
        rule.waitForIdle()
        // 首次保存仍在异步进行中：重复点击不得再提交一场活动。
        rule.onNodeWithTag("save_activity_button").performClick()
        rule.waitForIdle()

        assertThat(savedDrafts).hasSize(1)
        latch.complete(Unit)
    }
}
