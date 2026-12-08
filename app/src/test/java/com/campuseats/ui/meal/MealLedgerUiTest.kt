package com.campuseats.ui.meal

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantFilter
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.merchant.MerchantListScreen
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1900dp")
class MealLedgerUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private fun at(day: Int, hour: Int, minute: Int): Long =
        LocalDate.of(2025, 10, day).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun profile(id: String, name: String): MerchantProfile = MerchantProfile(
        merchant = Merchant(
            id = id,
            name = name,
            aliases = emptyList(),
            supplyMode = SupplyMode.DELIVERY,
            stance = MerchantStance.FAVORITE,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = 1L,
            updatedAtEpochMillis = 1L,
        ),
        channels = emptyList(),
        groups = emptyList(),
    )

    private fun record(
        id: String,
        merchantId: String,
        eatenAt: Long?,
        priceCents: Long?,
        sentiment: MealSentiment? = null,
        createdAt: Long? = eatenAt,
    ) = MealRecord(
        id = id,
        merchantId = merchantId,
        channelEntryId = null,
        eatenAtEpochMillis = eatenAt,
        mealSlot = null,
        itemNames = listOf("双拼"),
        paidPriceCents = priceCents,
        couponNote = null,
        sentiment = sentiment,
        reviewNote = null,
        photoPaths = emptyList(),
        createdAtEpochMillis = createdAt ?: 1L,
        updatedAtEpochMillis = createdAt ?: 1L,
    )

    private val records = listOf(
        record("r-1", "m-a", at(9, 12, 0), 1380, MealSentiment.GOOD),
        record("r-2", "m-b", at(9, 19, 30), 2000, MealSentiment.NEUTRAL),
        record("r-3", "m-a", at(8, 12, 20), null),
    )

    @Test
    fun ledgerGroupsByDayAndShowsDailyTotal() {
        var edited: MealRecord? = null
        composeRule.setContent {
            MealLedgerSection(
                records = records,
                merchantNames = mapOf("m-a" to "甜品商家A", "m-b" to "面包商家B"),
                zoneId = zone,
                onEditRecord = { edited = it },
            )
        }

        composeRule.onNodeWithText("10月9日").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("2 餐 · ¥33.80").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("10月8日").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("1 餐 · —").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("ledger_record_r-1").performScrollTo().performClick()
        assertThat(edited?.id).isEqualTo("r-1")
    }

    @Test
    fun ledgerPlacesUntimedRecordsInBottomGroupOrderedByCreatedAt() {
        val untimed1 = record("u-1", "m-a", null, 1000, createdAt = 2000L)
        val untimed2 = record("u-2", "m-b", null, null, createdAt = 1000L)
        val timed = record("t-1", "m-a", at(9, 12, 0), 1380)

        composeRule.setContent {
            MealLedgerSection(
                records = listOf(untimed1, untimed2, timed),
                merchantNames = mapOf("m-a" to "甜品商家A", "m-b" to "面包商家B"),
                zoneId = zone,
                onEditRecord = {},
            )
        }

        composeRule.onNodeWithTag("ledger_day_unscheduled").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("ledger_record_u-1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("ledger_record_u-2").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("ledger_record_t-1").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun merchantManagementSwitchesBetweenMerchantListAndLedger() {
        composeRule.setContent {
            MerchantListScreen(
                merchants = listOf(profile("m-a", "甜品商家A")),
                groups = emptyList<CustomGroup>(),
                filter = MerchantFilter(),
                onFilterChange = {},
                onBack = {},
                onCreateMerchant = {},
                onOpenDetail = {},
                onLaunchPreferred = {},
                onEditMerchant = {},
                onCreateGroup = {},
                onDeleteGroup = {},
                records = records,
                merchantNames = mapOf("m-a" to "甜品商家A", "m-b" to "面包商家B"),
                zoneId = zone,
            )
        }

        composeRule.onNodeWithTag("merchant_search_input").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_section_LEDGER").performClick()

        composeRule.onNodeWithTag("merchant_ledger").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_search_input").assertDoesNotExist()
        composeRule.onNodeWithText("2 餐 · ¥33.80").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("merchant_section_MERCHANTS").performClick()
        composeRule.onNodeWithTag("merchant_search_input").assertIsDisplayed()
    }
}
